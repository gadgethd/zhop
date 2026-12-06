package io.github.hermesgadget.zhop.core.schedule

import io.github.hermesgadget.zhop.core.maintenance.Usage
import io.github.hermesgadget.zhop.core.model.DriverType
import io.github.hermesgadget.zhop.core.model.PrinterProfile
import io.github.hermesgadget.zhop.core.net.LanHttp
import io.github.hermesgadget.zhop.driver.api.int
import io.github.hermesgadget.zhop.driver.api.str
import io.github.hermesgadget.zhop.driver.bambuddy.BambuddyClient
import io.github.hermesgadget.zhop.driver.bambuddy.printerId
import io.github.hermesgadget.zhop.driver.moonraker.MoonrakerClient
import kotlinx.serialization.json.*
import okhttp3.RequestBody
import okio.BufferedSink
import java.security.MessageDigest

internal fun PrinterProfile.scheduleTarget(): String = MessageDigest.getInstance("SHA-256")
    .digest("$driver|${baseUrl.trimEnd('/')}|${printerId()}".encodeToByteArray())
    .joinToString("") { "%02x".format(it) }

internal class ScheduledPrinterApi(
    private val moon: MoonrakerClient = MoonrakerClient(schedulingHttp),
    private val bambuddy: BambuddyClient = BambuddyClient(schedulingHttp),
) {
    suspend fun files(p: PrinterProfile, key: String?): List<ScheduleFile> = when (p.driver) {
        DriverType.MOONRAKER -> moon.get(p, key, "/server/files/list", mapOf("root" to "gcodes"))
            .jsonObject.getValue("result").jsonArray.mapNotNull { entry ->
                val item = entry.jsonObject
                val path = item.str("path")?.takeIf { it.endsWith(".gcode", ignoreCase = true) }
                    ?: return@mapNotNull null
                val modified = item.str("modified") ?: return@mapNotNull null
                val size = item.str("size") ?: return@mapNotNull null
                ScheduleFile(path, path, path, "$modified:$size")
            }
        DriverType.BAMBUDDY -> bambuddy.array(
            bambuddy.get(p, key, "/api/v1/library/files/", mapOf("include_root" to "false")),
        ).mapNotNull { bambuddyFile(it.jsonObject) }
        DriverType.BAMBU_LAN -> emptyList()
    }

    suspend fun prepare(p: PrinterProfile, key: String?, job: ScheduledJob): (suspend () -> Unit)? {
        if (!p.driver.supportsSchedule() || p.id != job.schedule.printerId || p.scheduleTarget() != job.target) return null
        return when (p.driver) {
            DriverType.MOONRAKER -> prepareMoon(p, key, job.file)
            DriverType.BAMBUDDY -> prepareBambuddy(p, key, job.file)
            DriverType.BAMBU_LAN -> null
        }
    }

    private suspend fun prepareMoon(p: PrinterProfile, key: String?, file: ScheduleFile): (suspend () -> Unit)? {
        if (file !in files(p, key) || !moonIdle(p, key)) return null
        val path = file.path ?: return null
        val queueState = moon.get(p, key, "/server/job_queue/status").result()
        if (queueState.str("queue_state") !in setOf("ready", "paused") || queueState.jobs().isNotEmpty()) return null
        return {
            val added = moon.postJson(p, key, "/server/job_queue/job", buildJsonObject {
                putJsonArray("filenames") { add(path) }
            }).result().jobs().single().jsonObject
            check(added.str("filename") == path)
            val id = checkNotNull(added.str("job_id"))
            // Moonraker only starts the whole queue. Refuse to start if the sole item changed.
            check(moonIdle(p, key))
            val queue = moon.get(p, key, "/server/job_queue/status").result()
            check(queue.str("queue_state") in setOf("ready", "paused"))
            check(queue.jobs().single().jsonObject.let { it.str("job_id") == id && it.str("filename") == path })
            val state = moon.post(p, key, "/server/job_queue/start").result().str("queue_state")
            check(state in setOf("loading", "starting"))
        }
    }

    private suspend fun moonIdle(p: PrinterProfile, key: String?): Boolean {
        val status = moon.get(p, key, "/printer/objects/query",
            mapOf("print_stats" to "state", "webhooks" to "state", "idle_timeout" to "state"),
        ).result().getValue("status").jsonObject
        fun state(name: String) = (status[name] as? JsonObject)?.str("state")
        return state("webhooks") == "ready" && state("idle_timeout") in setOf("Idle", "Ready") &&
            state("print_stats") in setOf("standby", "complete", "cancelled")
    }

    private suspend fun prepareBambuddy(p: PrinterProfile, key: String?, file: ScheduleFile): (suspend () -> Unit)? {
        val printer = p.printerId()?.takeIf { it > 0 } ?: return null
        val fileId = file.id.toIntOrNull()?.takeIf { it > 0 } ?: return null
        if (bambuddyFile(bambuddy.get(p, key, "/api/v1/library/files/$fileId").jsonObject) != file) return null
        val status = bambuddy.get(p, key, "/api/v1/printers/$printer/status").jsonObject
        if (status.flag("connected") != true || status.str("state") != "IDLE" ||
            status.flag("awaiting_plate_clear") == true) return null
        return {
            val item = bambuddy.post(p, key, "/api/v1/queue/", body = buildJsonObject {
                put("printer_id", printer)
                put("library_file_id", fileId)
                put("manual_start", true)
                put("quantity", 1)
                put("skip_filament_check", false)
            }).jsonObject
            val itemId = checkNotNull(item.int("id")?.takeIf { it > 0 })
            check(item.flag("manual_start") == true && item.str("status") == "pending")
            check(item.int("printer_id") == printer && item.int("library_file_id") == fileId)
            val started = bambuddy.post(p, key, "/api/v1/queue/$itemId/start").jsonObject
            check(started.int("id") == itemId && started.flag("manual_start") == false)
        }
    }

    /** The retained Moonraker history is the source of completed jobs, not resettable all-job totals. */
    suspend fun usage(p: PrinterProfile, key: String?, before: Long): Usage {
        require(p.driver == DriverType.MOONRAKER)
        val seen = mutableSetOf<String>()
        var completed = 0L
        var seconds = 0.0
        val pageSize = 200
        repeat(100) { page ->
            val jobs = moon.get(p, key, "/server/history/list", mapOf(
                "limit" to "$pageSize", "start" to "${page * pageSize}", "order" to "desc", "before" to "${before / 1000.0}",
            )).result().getValue("jobs").jsonArray
            for (row in jobs) {
                val job = row.jsonObject
                check(seen.add(checkNotNull(job.str("job_id")))) { "History changed during refresh" }
                if (job.str("status") == "completed") {
                    val duration = checkNotNull(job.str("print_duration")?.toDoubleOrNull())
                    check(duration.isFinite() && duration >= 0)
                    completed++
                    seconds += duration
                }
            }
            if (jobs.size < pageSize) return Usage(completed, seconds.toLong())
        }
        error("History exceeds the local refresh limit")
    }

    private fun bambuddyFile(item: JsonObject): ScheduleFile? {
        val id = item.int("id")?.takeIf { it > 0 } ?: return null
        val file = item.str("filename")?.takeIf { it.endsWith(".3mf", ignoreCase = true) } ?: return null
        val size = item.str("file_size") ?: return null
        val created = item.str("created_at") ?: return null
        return ScheduleFile(id.toString(), file, null, "$created:$size")
    }

    private fun JsonElement.result() = jsonObject.getValue("result").jsonObject
    private fun JsonObject.jobs() = getValue("queued_jobs").jsonArray
    private fun JsonObject.flag(name: String) = (get(name) as? JsonPrimitive)?.booleanOrNull
}

// Opt out of both connection replay and response-triggered POST follow-ups.
private val schedulingHttp = LanHttp.client().newBuilder().retryOnConnectionFailure(false)
    .addInterceptor { chain ->
        val request = chain.request()
        val original = request.body
        if (original == null) chain.proceed(request) else chain.proceed(request.newBuilder().method(request.method,
            object : RequestBody() {
                override fun contentType() = original.contentType()
                override fun contentLength() = original.contentLength()
                override fun isOneShot() = true
                override fun writeTo(sink: BufferedSink) = original.writeTo(sink)
            },
        ).build())
    }.build()
