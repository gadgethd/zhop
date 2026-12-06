package io.github.hermesgadget.zhop.driver.moonraker

import io.github.hermesgadget.zhop.core.model.FailureKind
import io.github.hermesgadget.zhop.core.model.PrinterProfile
import io.github.hermesgadget.zhop.core.net.LanHttp
import io.github.hermesgadget.zhop.core.net.PrivateNetworkInterceptor
import io.github.hermesgadget.zhop.driver.api.DriverException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit

class MoonrakerClient(
    private val http: OkHttpClient = defaultClient(),
) {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun get(profile: PrinterProfile, apiKey: String?, path: String, query: Map<String, String?> = emptyMap()): JsonElement =
        withContext(Dispatchers.IO) {
            val url = (profile.baseUrl.trimEnd('/') + path).toHttpUrl().newBuilder().apply {
                query.forEach { (key, value) -> addQueryParameter(key, value) }
            }.build()
            execute(Request.Builder().url(url).applyAuth(apiKey).get().build())
        }

    suspend fun post(profile: PrinterProfile, apiKey: String?, path: String, query: Map<String, String?> = emptyMap()): JsonElement =
        withContext(Dispatchers.IO) {
            val url = (profile.baseUrl.trimEnd('/') + path).toHttpUrl().newBuilder().apply {
                query.forEach { (key, value) -> addQueryParameter(key, value) }
            }.build()
            execute(
                Request.Builder().url(url).applyAuth(apiKey)
                    .post("".toRequestBody("application/json".toMediaType()))
                    .build(),
            )
        }

    suspend fun postJson(profile: PrinterProfile, apiKey: String?, path: String, body: JsonObject): JsonElement =
        withContext(Dispatchers.IO) {
            val url = (profile.baseUrl.trimEnd('/') + path).toHttpUrl()
            execute(
                Request.Builder().url(url).applyAuth(apiKey)
                    .post(body.toString().toRequestBody("application/json".toMediaType()))
                    .build(),
            )
        }

    suspend fun delete(profile: PrinterProfile, apiKey: String?, path: String): JsonElement =
        withContext(Dispatchers.IO) {
            execute(Request.Builder().url(fileUrl(profile, path)).applyAuth(apiKey).delete().build())
        }

    suspend fun download(profile: PrinterProfile, apiKey: String?, path: String): ByteArray? =
        withContext(Dispatchers.IO) {
            val request = Request.Builder().url(fileUrl(profile, path)).applyAuth(apiKey).get().build()
            try {
                http.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) throw DriverException(
                        "HTTP ${response.code}",
                        if (response.code == 401 || response.code == 403) FailureKind.AUTH else FailureKind.BAD_RESPONSE,
                    )
                    response.body?.bytes()
                }
            } catch (e: DriverException) {
                throw e
            } catch (e: IOException) {
                throw DriverException(e.message ?: "Printer unreachable", FailureKind.UNREACHABLE, e)
            }
        }

    suspend fun upload(
        profile: PrinterProfile,
        apiKey: String?,
        fileName: String,
        bytes: ByteArray,
        folder: String? = null,
    ): JsonElement = withContext(Dispatchers.IO) {
        val url = (profile.baseUrl.trimEnd('/') + "/server/files/upload").toHttpUrl().newBuilder()
            .addQueryParameter("root", folder ?: "gcodes")
            .build()
        val body = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("file", fileName, bytes.toRequestBody("application/octet-stream".toMediaType()))
            .build()
        execute(Request.Builder().url(url).applyAuth(apiKey).post(body).build())
    }

    private fun fileUrl(profile: PrinterProfile, path: String) =
        profile.baseUrl.trimEnd('/').toHttpUrl().newBuilder()
            .addPathSegments(path.trimStart('/'))
            .build()

    private fun execute(request: Request): JsonElement {
        try {
            http.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val message = runCatching {
                        json.parseToJsonElement(body).jsonObject["error"]?.jsonObject
                            ?.get("message")?.jsonPrimitive?.content
                    }.getOrNull() ?: "HTTP ${response.code}"
                    throw DriverException(
                        message,
                        when (response.code) {
                            401, 403 -> FailureKind.AUTH
                            else -> FailureKind.BAD_RESPONSE
                        },
                    )
                }
                if (body.isBlank()) return JsonObject(emptyMap())
                return json.parseToJsonElement(body)
            }
        } catch (e: DriverException) {
            throw e
        } catch (e: SocketTimeoutException) {
            throw DriverException("Printer timed out", FailureKind.TIMEOUT, e)
        } catch (e: IOException) {
            throw DriverException(e.message ?: "Printer unreachable", FailureKind.UNREACHABLE, e)
        }
    }

    fun websocketUrl(profile: PrinterProfile): String {
        val base = profile.baseUrl.trimEnd('/').toHttpUrl()
        return base.newBuilder().encodedPath("/websocket").build().toString()
    }

    fun resolve(profile: PrinterProfile, path: String): String {
        if (path.startsWith("http://") || path.startsWith("https://")) return path
        return runCatching {
            profile.baseUrl.trimEnd('/').toHttpUrl().resolve(path)?.toString()
        }.getOrNull() ?: path
    }

    /**
     * Moonraker serves the API on :7125, but Mainsail/Fluidd serve the webcam
     * proxy on the web UI origin (normally :80 or :443). Webcam URLs in
     * /server/webcams/list are relative to that web UI, not to Moonraker.
     */
    fun resolveWebcam(profile: PrinterProfile, path: String): String {
        if (path.startsWith("http://") || path.startsWith("https://")) return path
        return runCatching {
            val base = profile.baseUrl.trimEnd('/').toHttpUrl()
            val webPort = when {
                base.scheme == "https" && base.port == 7125 -> 443
                base.scheme == "http" && base.port == 7125 -> 80
                else -> base.port
            }
            base.newBuilder().port(webPort).build().resolve(path)?.toString()
        }.getOrNull() ?: path
    }

    fun objectStatus(status: JsonElement): JsonObject? =
        runCatching { status.jsonObject["result"]?.jsonObject?.get("status")?.jsonObject }.getOrNull()

    fun objects(result: JsonElement): List<String> =
        runCatching {
            result.jsonObject["result"]?.jsonObject?.get("objects")?.jsonArray
                ?.mapNotNull { (it as? JsonPrimitive)?.content } ?: emptyList()
        }.getOrDefault(emptyList())

    fun webcams(result: JsonElement): JsonArray =
        runCatching {
            result.jsonObject["result"]?.jsonObject?.get("webcams")?.jsonArray ?: JsonArray(emptyList())
        }.getOrDefault(JsonArray(emptyList()))

    private fun Request.Builder.applyAuth(apiKey: String?): Request.Builder = apply {
        if (!apiKey.isNullOrBlank()) header("X-Api-Key", apiKey)
    }

    private fun JsonPrimitive.contentOrNull(): String? = content.takeIf { it.isNotBlank() && it != "null" }

    companion object {
        private fun defaultClient(): OkHttpClient = LanHttp.configure(
            OkHttpClient.Builder()
                .connectTimeout(3, TimeUnit.SECONDS)
                .readTimeout(8, TimeUnit.SECONDS)
                .writeTimeout(8, TimeUnit.SECONDS),
        ).addNetworkInterceptor(PrivateNetworkInterceptor()).build()
    }
}
