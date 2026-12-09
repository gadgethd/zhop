package io.github.hermesgadget.zhop.driver.moonraker

import io.github.hermesgadget.zhop.core.model.Capability
import io.github.hermesgadget.zhop.core.model.CommandResult
import io.github.hermesgadget.zhop.core.model.ConnectionStatus
import io.github.hermesgadget.zhop.core.model.DriverType
import io.github.hermesgadget.zhop.core.model.FailureKind
import io.github.hermesgadget.zhop.core.model.HistoryEntry
import io.github.hermesgadget.zhop.core.model.Timelapse
import io.github.hermesgadget.zhop.core.model.PrintFile
import io.github.hermesgadget.zhop.core.model.PrinterCommand
import io.github.hermesgadget.zhop.core.model.PrinterFolder
import io.github.hermesgadget.zhop.core.model.PrinterProfile
import io.github.hermesgadget.zhop.core.model.PrinterSnapshot
import io.github.hermesgadget.zhop.core.model.PrinterState
import io.github.hermesgadget.zhop.core.model.ProbeResult
import io.github.hermesgadget.zhop.core.model.QueueItem
import io.github.hermesgadget.zhop.core.model.WebcamConfig
import io.github.hermesgadget.zhop.driver.api.DriverException
import io.github.hermesgadget.zhop.core.net.LanHttp
import io.github.hermesgadget.zhop.driver.api.PrinterDriver
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.concurrent.TimeUnit

class MoonrakerDriver(
    private val client: MoonrakerClient = MoonrakerClient(),
    private val wsClient: OkHttpClient = LanHttp.configure(
        OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            // Klipper/Moonraker can drop an idle WebSocket during long prints
            // or a quiet period. Ping frames keep NAT and proxy state alive
            // and give OkHttp a failure signal before the next status update.
            .pingInterval(20, TimeUnit.SECONDS),
    ).addNetworkInterceptor(io.github.hermesgadget.zhop.core.net.PrivateNetworkInterceptor()).build(),
) : PrinterDriver {
    override val type: DriverType = DriverType.MOONRAKER
    private val json = Json { ignoreUnknownKeys = true }

    override fun capabilities(profile: PrinterProfile): Set<Capability> = MoonrakerMapper.capabilities
    override suspend fun probe(profile: PrinterProfile, apiKey: String?): ProbeResult {
        return try {
            val info = client.get(profile, apiKey, "/printer/info").jsonObject["result"]?.jsonObject
            val server = client.get(profile, apiKey, "/server/info").jsonObject["result"]?.jsonObject
            val klippyState = server?.get("klippy_state")?.jsonPrimitive?.contentOrNull
            val state = info?.get("state")?.jsonPrimitive?.contentOrNull
            val message = info?.get("state_message")?.jsonPrimitive?.contentOrNull
            val ok = klippyState in setOf("ready", "startup") && state in setOf("ready", "startup")
            ProbeResult(
                ok = ok,
                name = info?.get("hostname")?.jsonPrimitive?.contentOrNull ?: profile.name,
                model = "Klipper",
                firmware = info?.get("software_version")?.jsonPrimitive?.contentOrNull,
                message = message ?: if (ok) "Moonraker reachable" else "Klipper is $state",
                capabilities = capabilities(profile),
            )
        } catch (e: Exception) {
            ProbeResult(false, message = e.message ?: "Moonraker unreachable")
        }
    }

    override fun observe(profile: PrinterProfile, apiKey: String?): Flow<PrinterSnapshot> = flow {
        var attempt = 0
        while (currentCoroutineContext().isActive) {
            try {
                emit(offline(profile, ConnectionStatus.CONNECTING, "Connecting to Moonraker"))
                val objectList = try {
                    client.objects(client.get(profile, apiKey, "/printer/objects/list"))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: DriverException) {
                    if (e.kind == FailureKind.AUTH) throw e
                    emptyList()
                }
                val objects = (BASE_OBJECTS + objectList.filter {
                    it.startsWith("temperature_sensor ") || it.startsWith("filament_switch_sensor ")
                }).distinct()
                val webcams = try {
                    webcamInfos(profile, apiKey)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    emptyList()
                }
                webSocketUpdates(profile, apiKey, objects, webcams).collect {
                    attempt = 0 // The listener emits only after a valid subscription baseline.
                    emit(it)
                }
                emit(offline(profile, ConnectionStatus.OFFLINE, "Moonraker connection closed"))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val connection = if ((e as? DriverException)?.kind == FailureKind.AUTH) {
                    ConnectionStatus.AUTH_ERROR
                } else {
                    ConnectionStatus.OFFLINE
                }
                emit(offline(profile, connection, e.message ?: "Printer unreachable"))
            }
            attempt += 1
            delay(backoffMillis(attempt))
        }
    }.flowOn(Dispatchers.IO)

    private fun webSocketUpdates(
        profile: PrinterProfile,
        apiKey: String?,
        objects: List<String>,
        webcams: List<WebcamInfo>,
    ): Flow<PrinterSnapshot> = callbackFlow {
        var status: JsonObject? = null // Owned by the WebSocket listener thread.
        val ready = CompletableDeferred<Unit>()
        val webcam = webcams.firstOrNull()
        val webcamConfigs = webcams.map { it.toConfig() }
        val base = profile.baseUrl.toHttpUrl()
        val url = base.newBuilder()
            .encodedPath(base.encodedPath.trimEnd('/') + "/websocket")
            .query(null).fragment(null).build()
        val request = Request.Builder().url(url).apply {
            if (!apiKey.isNullOrBlank()) header("X-Api-Key", apiKey)
        }.build()

        fun publish(next: JsonObject): Boolean {
            val snapshot = try {
                MoonrakerMapper.map(
                    profile, next, webcam?.snapshotUrl, webcam?.streamUrl, webcam?.rotation ?: 0,
                    webcams = webcamConfigs,
                )
            } catch (_: IllegalArgumentException) {
                return false
            }
            status = next
            trySend(snapshot)
            return true
        }

        val listener = object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (!webSocket.send(subscribeMessage(objects))) {
                    close(DriverException("Could not send Moonraker subscription", FailureKind.UNREACHABLE))
                }
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                val root = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return
                if (status == null && root["id"] == JsonPrimitive(SUBSCRIPTION_ID)) {
                    if ("error" in root) {
                        val error = root["error"] as? JsonObject
                        val code = (error?.get("code") as? JsonPrimitive)?.intOrNull
                        val message = (error?.get("message") as? JsonPrimitive)?.contentOrNull
                        val authError = code in setOf(401, 403, -32001) ||
                            message.equals("Unauthorized", ignoreCase = true)
                        close(if (authError) {
                            DriverException("Moonraker subscription authorization failed", FailureKind.AUTH)
                        } else {
                            DriverException("Moonraker rejected the subscription", FailureKind.BAD_RESPONSE)
                        })
                        return
                    }
                    val baseline = (root["result"] as? JsonObject)?.get("status") as? JsonObject
                    if (baseline.isNullOrEmpty() || baseline.values.any { it !is JsonObject } || !publish(baseline)) {
                        close(DriverException("Moonraker did not return a valid subscription baseline", FailureKind.BAD_RESPONSE))
                    } else {
                        ready.complete(Unit)
                    }
                    return
                }
                when ((root["method"] as? JsonPrimitive)?.contentOrNull) {
                    "notify_status_update" -> {
                        val current = status ?: return
                        val update = (root["params"] as? JsonArray)?.firstOrNull() as? JsonObject ?: return
                        publish(MoonrakerMapper.merge(current, update))
                    }
                    "notify_klippy_disconnected" -> {
                        close(DriverException("Klipper disconnected", FailureKind.UNREACHABLE))
                    }
                    "notify_klippy_shutdown" -> {
                        close(DriverException("Klipper shut down", FailureKind.PRINTER_REJECTED))
                    }
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                close(if (response?.code in setOf(401, 403)) {
                    DriverException("Moonraker WebSocket authorization failed", FailureKind.AUTH, t)
                } else {
                    DriverException("Moonraker WebSocket failed", FailureKind.UNREACHABLE, t)
                })
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                close()
            }
        }
        val socket = wsClient.newWebSocket(request, listener)
        val deadline = launch {
            if (withTimeoutOrNull(SUBSCRIPTION_TIMEOUT_MS) { ready.await() } == null) {
                close(DriverException("Moonraker subscription timed out", FailureKind.TIMEOUT))
            }
        }
        awaitClose {
            deadline.cancel()
            socket.cancel()
        }
    }
    override suspend fun execute(
        profile: PrinterProfile,
        apiKey: String?,
        command: PrinterCommand,
    ): CommandResult {
        return try {
            when (command) {
                PrinterCommand.Pause -> post(profile, apiKey, "/printer/print/pause")
                PrinterCommand.Resume -> post(profile, apiKey, "/printer/print/resume")
                PrinterCommand.Cancel -> post(profile, apiKey, "/printer/print/cancel")
                PrinterCommand.Home -> script(profile, apiKey, "G28")
                PrinterCommand.MotorsOff -> script(profile, apiKey, "M84")
                PrinterCommand.EmergencyStop -> post(profile, apiKey, "/printer/emergency_stop")
                is PrinterCommand.SetNozzleTarget -> script(profile, apiKey, "M104 S${command.celsius}")
                is PrinterCommand.SetBedTarget -> script(profile, apiKey, "M140 S${command.celsius}")
                is PrinterCommand.SetFanPercent -> script(
                    profile, apiKey,
                    "M106 S${(command.percent.coerceIn(0, 100) * 255 / 100)}",
                )
                is PrinterCommand.SetSpeedPercent -> script(profile, apiKey, "M220 S${command.percent.coerceIn(1, 300)}")
                is PrinterCommand.Jog -> script(
                    profile, apiKey,
                    "G91\nG1 ${command.axis}${command.millimeters} F${command.feedrate}\nG90",
                )
                is PrinterCommand.Extrude -> script(
                    profile, apiKey,
                    "M83\nG1 E${command.millimeters} F${command.feedrate}\nM82",
                )
                is PrinterCommand.RunMacro -> {
                    val params = command.parameters.entries.joinToString(" ") { (key, value) ->
                        "$key=${if (value.any { it.isWhitespace() }) "\"$value\"" else value}"
                    }
                    script(profile, apiKey, listOf(command.name, params).filter { it.isNotBlank() }.joinToString(" "))
                }
                is PrinterCommand.SetPin -> script(
                    profile, apiKey,
                    "SET_PIN PIN=${command.id} VALUE=${command.value}",
                )
                is PrinterCommand.RunGcode -> script(profile, apiKey, command.script)
                is PrinterCommand.StartFile -> client.post(
                    profile, apiKey, "/printer/print/start",
                    mapOf("filename" to (command.file.path ?: command.file.name)),
                )
                is PrinterCommand.SetLight,
                is PrinterCommand.LoadAmsTray,
                -> return CommandResult.Failure("Not supported by Moonraker", FailureKind.UNSUPPORTED)
            }
            CommandResult.Success()
        } catch (e: DriverException) {
            CommandResult.Failure(e.message ?: "Command failed", e.kind)
        } catch (e: Exception) {
            CommandResult.Failure(e.message ?: "Command failed", FailureKind.UNKNOWN)
        }
    }

    private suspend fun post(profile: PrinterProfile, apiKey: String?, path: String) {
        client.post(profile, apiKey, path)
    }

    private suspend fun script(profile: PrinterProfile, apiKey: String?, script: String) {
        client.post(profile, apiKey, "/printer/gcode/script", mapOf("script" to script))
    }

    private data class WebcamInfo(
        val id: String,
        val name: String,
        val snapshotUrl: String?,
        val streamUrl: String?,
        val rotation: Int,
        val flipH: Boolean,
        val flipV: Boolean,
    ) {
        fun toConfig() = WebcamConfig(
            id = id,
            name = name,
            streamUrl = streamUrl,
            snapshotUrl = snapshotUrl,
            rotation = rotation,
            flipH = flipH,
            flipV = flipV,
        )
    }

    private suspend fun webcamInfos(profile: PrinterProfile, apiKey: String?): List<WebcamInfo> {
        val webcams = client.webcams(client.get(profile, apiKey, "/server/webcams/list"))
        return webcams.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val enabled = obj["enabled"]?.jsonPrimitive?.contentOrNull
            if (enabled == "false") return@mapNotNull null
            val snapshot = obj["snapshot_url"]?.jsonPrimitive?.contentOrNull
            val stream = obj["stream_url"]?.jsonPrimitive?.contentOrNull
            if (snapshot == null && stream == null) return@mapNotNull null
            val name = obj["name"]?.jsonPrimitive?.contentOrNull
                ?: obj["id"]?.jsonPrimitive?.contentOrNull
                ?: "Camera"
            val id = obj["id"]?.jsonPrimitive?.contentOrNull ?: name
            val baseRotation = obj["rotation"]?.jsonPrimitive?.intOrNull ?: 0
            val flipH = obj["flip_horizontal"]?.jsonPrimitive?.booleanOrNull == true
            val flipV = obj["flip_vertical"]?.jsonPrimitive?.booleanOrNull == true
            WebcamInfo(
                id = id,
                name = name,
                snapshotUrl = snapshot?.let { client.resolveWebcam(profile, it) },
                streamUrl = stream?.let { client.resolveWebcam(profile, it) },
                rotation = (baseRotation + if (flipH && flipV) 180 else 0) % 360,
                flipH = flipH && !flipV,
                flipV = flipV && !flipH,
            )
        }
    }

    private fun subscribeMessage(objects: List<String>): String = buildJsonObject {
        put("jsonrpc", "2.0")
        put("method", "printer.objects.subscribe")
        put("id", SUBSCRIPTION_ID)
        put("params", buildJsonObject {
            put("objects", MoonrakerMapper.subscribeObjects(objects))
        })
    }.toString()

    private fun offline(profile: PrinterProfile, connection: ConnectionStatus, message: String): PrinterSnapshot =
        PrinterSnapshot(
            printerId = profile.id,
            connection = connection,
            state = PrinterState.OFFLINE,
            stateMessage = message,
            capabilities = capabilities(profile),
            updatedAt = System.currentTimeMillis(),
        )

    private fun backoffMillis(attempt: Int): Long {
        val base = when (attempt) {
            0, 1 -> 1_000L
            2 -> 2_000L
            3 -> 4_000L
            4 -> 8_000L
            5 -> 15_000L
            else -> 30_000L
        }
        return base + (0..500).random()
    }

    companion object {
        private const val SUBSCRIPTION_ID = 1
        private const val SUBSCRIPTION_TIMEOUT_MS = 8_000L
        private val BASE_OBJECTS = listOf(
            "webhooks", "print_stats", "virtual_sdcard",
            "extruder", "heater_bed", "gcode_move", "fan", "display_status", "exclude_object",
        )
    }
    private val files = MoonrakerFilesApi(client)
    private val machine = MoonrakerMachineApi(client)
    override suspend fun listFiles(profile: PrinterProfile, apiKey: String?) =
        files.listFiles(profile, apiKey)
    override suspend fun listFiles(profile: PrinterProfile, apiKey: String?, folder: PrinterFolder?) =
        files.listFiles(profile, apiKey, folder)
    override suspend fun folders(profile: PrinterProfile, apiKey: String?, parent: PrinterFolder?) =
        files.folders(profile, apiKey, parent)
    override suspend fun createFolder(profile: PrinterProfile, apiKey: String?, parent: PrinterFolder?, name: String) =
        files.createFolder(profile, apiKey, parent, name)
    override suspend fun deleteFile(profile: PrinterProfile, apiKey: String?, file: PrintFile) =
        files.deleteFile(profile, apiKey, file)
    override suspend fun renameFile(profile: PrinterProfile, apiKey: String?, file: PrintFile, newName: String) =
        files.renameFile(profile, apiKey, file, newName)
    override suspend fun moveFile(profile: PrinterProfile, apiKey: String?, file: PrintFile, destination: PrinterFolder?) =
        files.moveFile(profile, apiKey, file, destination)
    override suspend fun downloadFile(profile: PrinterProfile, apiKey: String?, file: PrintFile) =
        files.downloadFile(profile, apiKey, file)
    override suspend fun uploadFile(profile: PrinterProfile, apiKey: String?, fileName: String, bytes: ByteArray, folder: String?) =
        files.uploadFile(profile, apiKey, fileName, bytes, folder)

    override suspend fun stageFileForPrint(
        profile: PrinterProfile,
        apiKey: String?,
        file: PrintFile,
        bytes: ByteArray,
    ): PrintFile? {
        val result = files.uploadFile(profile, apiKey, file.name, bytes, "gcodes")
        if (result is CommandResult.Failure) return null
        return file.copy(id = file.name, path = file.name)
    }
    override suspend fun timelapses(profile: PrinterProfile, apiKey: String?) =
        files.timelapses(profile, apiKey)
    override suspend fun timelapseBytes(profile: PrinterProfile, apiKey: String?, item: Timelapse) =
        files.timelapseBytes(profile, apiKey, item)
    override suspend fun filePreviews(profile: PrinterProfile, apiKey: String?, file: PrintFile) =
        files.filePreviews(profile, apiKey, file)
    override suspend fun powerDevices(profile: PrinterProfile, apiKey: String?) =
        machine.powerDevices(profile, apiKey)
    override suspend fun setPower(profile: PrinterProfile, apiKey: String?, deviceId: String, on: Boolean) =
        machine.setPower(profile, apiKey, deviceId, on)
    override suspend fun updates(profile: PrinterProfile, apiKey: String?) =
        machine.updates(profile, apiKey)
    override suspend fun history(profile: PrinterProfile, apiKey: String?, limit: Int) =
        machine.history(profile, apiKey, limit)
    override suspend fun reprintHistory(profile: PrinterProfile, apiKey: String?, entry: HistoryEntry) =
        machine.reprintHistory(profile, apiKey, entry)
    override suspend fun queue(profile: PrinterProfile, apiKey: String?) =
        machine.queue(profile, apiKey)
    override suspend fun queueStart(profile: PrinterProfile, apiKey: String?) =
        machine.queueStart(profile, apiKey)
    override suspend fun queuePause(profile: PrinterProfile, apiKey: String?) =
        machine.queuePause(profile, apiKey)
    override suspend fun moveQueueItem(profile: PrinterProfile, apiKey: String?, item: QueueItem, newPosition: Int, items: List<QueueItem>) =
        machine.moveQueueItem(profile, apiKey, item, newPosition, items)
    override suspend fun cancelQueueItem(profile: PrinterProfile, apiKey: String?, item: QueueItem) =
        machine.cancelQueueItem(profile, apiKey, item)
    override suspend fun macros(profile: PrinterProfile, apiKey: String?) =
        machine.macros(profile, apiKey)
    override suspend fun configuration(profile: PrinterProfile, apiKey: String?) =
        machine.configuration(profile, apiKey)
    override suspend fun bedMesh(profile: PrinterProfile, apiKey: String?) =
        machine.bedMesh(profile, apiKey)
    override suspend fun spoolman(profile: PrinterProfile, apiKey: String?) =
        machine.spoolman(profile, apiKey)
    override suspend fun pins(profile: PrinterProfile, apiKey: String?) =
        machine.pins(profile, apiKey)

}
