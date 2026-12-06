package io.github.hermesgadget.zhop.driver.bambuddy

import io.github.hermesgadget.zhop.core.model.Capability
import io.github.hermesgadget.zhop.core.model.CommandResult
import io.github.hermesgadget.zhop.core.model.ConnectionStatus
import io.github.hermesgadget.zhop.core.model.DiscoveredPrinter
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
import io.github.hermesgadget.zhop.driver.api.DriverException
import io.github.hermesgadget.zhop.driver.api.int
import io.github.hermesgadget.zhop.driver.api.str
import io.github.hermesgadget.zhop.driver.api.PrinterDriver
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

class BambuddyDriver(
    private val client: BambuddyClient = BambuddyClient(),
) : PrinterDriver {
    override val type: DriverType = DriverType.BAMBUDDY

    override fun capabilities(profile: PrinterProfile): Set<Capability> = BambuddyMapper.capabilities

    override suspend fun probe(profile: PrinterProfile, apiKey: String?): ProbeResult {
        return try {
            val printerId = profile.printerId()
            if (printerId == null) {
                val printers = client.array(client.get(profile, apiKey, "/api/v1/printers/"))
                val discovered = printers.mapNotNull { element ->
                    val obj = element as? JsonObject ?: return@mapNotNull null
                    val id = obj.int("id") ?: return@mapNotNull null
                    DiscoveredPrinter(
                        externalId = id.toString(),
                        name = obj.str("name") ?: "Bambu printer $id",
                        model = obj.str("model"),
                        driverOptions = buildJsonObject {
                            put("printerId", id)
                        },
                    )
                }
                ProbeResult(
                    ok = true,
                    name = "Bambuddy",
                    model = "Bambu Lab",
                    message = "${discovered.size} printer(s) found",
                    capabilities = capabilities(profile),
                    discoveredPrinters = discovered,
                )
            } else {
                val status = client.get(profile, apiKey, "/api/v1/printers/$printerId/status").jsonObject
                ProbeResult(
                    ok = true,
                    name = status.str("name") ?: profile.name,
                    model = "Bambu Lab",
                    message = "Bambuddy reachable",
                    capabilities = capabilities(profile),
                )
            }
        } catch (e: Exception) {
            ProbeResult(false, message = e.message ?: "Bambuddy unreachable")
        }
    }

    override fun observe(profile: PrinterProfile, apiKey: String?): Flow<PrinterSnapshot> = flow {
        val printerId = profile.printerId()
        if (printerId == null) {
            emit(offline(profile, "No Bambuddy printer selected"))
            return@flow
        }
        var attempt = 0
        var connected = false
        while (currentCoroutineContext().isActive) {
            try {
                // Only announce the initial connection. Emitting CONNECTING
                // before every 3-second poll made healthy Bambu printers flap
                // through OFFLINE/CONNECTING on the dashboard and widgets.
                if (!connected) {
                    emit(offline(profile, "Connecting to Bambuddy", ConnectionStatus.CONNECTING))
                }
                val status = client.get(profile, apiKey, "/api/v1/printers/$printerId/status").jsonObject
                // A camera endpoint can be unavailable while the printer is
                // perfectly healthy. Do not turn that into a whole-printer
                // offline event; the status snapshot is the source of truth.
                val camera = runCatching { cameraUrl(profile, apiKey) }.getOrNull()
                val stream = runCatching { cameraStreamUrl(profile, apiKey) }.getOrNull()
                emit(BambuddyMapper.map(profile, status, camera, stream))
                connected = true
                attempt = 0
                delay(3_000)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                connected = false
                emit(offline(profile, e.message ?: "Bambuddy unreachable"))
                attempt += 1
                delay(backoffMillis(attempt))
            }
        }
    }.flowOn(Dispatchers.IO)

    override suspend fun execute(
        profile: PrinterProfile,
        apiKey: String?,
        command: PrinterCommand,
    ): CommandResult {
        val id = profile.printerId()
            ?: return CommandResult.Failure("No Bambuddy printer selected", FailureKind.UNSUPPORTED)
        val base = "/api/v1/printers/$id"
        return try {
            when (command) {
                PrinterCommand.Pause -> client.post(profile, apiKey, "$base/print/pause")
                PrinterCommand.Resume -> client.post(profile, apiKey, "$base/print/resume")
                PrinterCommand.Cancel -> client.post(profile, apiKey, "$base/print/stop")
                is PrinterCommand.SetNozzleTarget -> client.post(
                    profile, apiKey, "$base/temperature/nozzle",
                    mapOf("target" to command.celsius.toString(), "nozzle" to "0"),
                )
                is PrinterCommand.SetBedTarget -> client.post(
                    profile, apiKey, "$base/temperature/bed",
                    mapOf("target" to command.celsius.toString()),
                )
                is PrinterCommand.SetSpeedPercent -> client.post(
                    profile, apiKey, "$base/print-speed",
                    mapOf("mode" to BambuddySpeed.modeFor(command.percent).toString()),
                )
                is PrinterCommand.SetLight -> client.post(
                    profile, apiKey, "$base/chamber-light",
                    mapOf("on" to command.on.toString()),
                )
                PrinterCommand.Home -> client.post(profile, apiKey, "$base/home-axes", mapOf("axes" to "all"))
                is PrinterCommand.Jog -> when (command.axis.uppercase()) {
                    "X" -> client.post(profile, apiKey, "$base/xy-jog", mapOf("x" to command.millimeters.toString()))
                    "Y" -> client.post(profile, apiKey, "$base/xy-jog", mapOf("y" to command.millimeters.toString()))
                    "Z" -> client.post(profile, apiKey, "$base/bed-jog", mapOf("distance" to command.millimeters.toString()))
                    "E" -> client.post(profile, apiKey, "$base/extruder-jog", mapOf("distance" to command.millimeters.toString()))
                    else -> return CommandResult.Failure("Unsupported axis", FailureKind.UNSUPPORTED)
                }
                is PrinterCommand.LoadAmsTray -> client.post(
                    profile, apiKey, "$base/ams/load", mapOf("tray_id" to command.trayId.toString()),
                )
                is PrinterCommand.StartFile -> startFile(profile, apiKey, command)
                is PrinterCommand.SetFanPercent -> client.post(
                    profile, apiKey, "$base/fan-speed",
                    mapOf("fan" to "part", "speed" to command.percent.coerceIn(0, 100).toString()),
                )
                is PrinterCommand.Extrude,
                is PrinterCommand.SetPin,
                is PrinterCommand.RunMacro,
                is PrinterCommand.RunGcode,
                PrinterCommand.EmergencyStop,
                -> return CommandResult.Failure("Not supported by Bambuddy", FailureKind.UNSUPPORTED)
            }
            CommandResult.Success()
        } catch (e: DriverException) {
            CommandResult.Failure(e.message ?: "Command failed", e.kind)
        } catch (e: Exception) {
            CommandResult.Failure(e.message ?: "Command failed", FailureKind.UNKNOWN)
        }
    }

    private suspend fun startFile(
        profile: PrinterProfile,
        apiKey: String?,
        command: PrinterCommand.StartFile,
    ): JsonObject {
        val id = profile.printerId() ?: throw DriverException("No Bambuddy printer selected")
        val fileId = command.file.id.toIntOrNull()
            ?: throw DriverException("This Bambuddy file has no numeric id")
        val body = buildJsonObject {
            put("printer_id", id)
            put("library_file_id", fileId)
            put("use_ams", command.options.useAms)
            put("bed_levelling", if (command.options.bedLevelling) "on" else "off")
            put("flow_cali", if (command.options.flowCalibration) "on" else "off")
            put("vibration_cali", command.options.vibrationCalibration)
            put("quantity", 1)
            put("skip_filament_check", true)
        }
        val created = client.post(profile, apiKey, "/api/v1/queue/", body = body).jsonObject
        val itemId = created.int("id")
            ?: throw DriverException("Bambuddy did not return a queue item id")
        client.post(
            profile, apiKey, "/api/v1/queue/$itemId/start",
            mapOf("skip_filament_check" to "true"),
        )
        return created
    }

    private suspend fun cameraUrl(profile: PrinterProfile, apiKey: String?): String? {
        val id = profile.printerId() ?: return null
        return client.resolve(profile, "/api/v1/printers/$id/camera/snapshot")
    }

    private data class CachedStream(val url: String, val at: Long)
    private val streamCache = java.util.concurrent.ConcurrentHashMap<Int, CachedStream>()

    private suspend fun cameraStreamUrl(profile: PrinterProfile, apiKey: String?): String? {
        val id = profile.printerId() ?: return null
        val now = System.currentTimeMillis()
        streamCache[id]?.let { if (now - it.at < 30 * 60_000L) return it.url }
        val token = runCatching {
            client.post(profile, apiKey, "/api/v1/printers/camera/stream-token")
                .jsonObject["token"]?.jsonPrimitive?.contentOrNull
        }.getOrNull()
        val base = client.resolve(profile, "/api/v1/printers/$id/camera/stream")
        val url = if (token.isNullOrBlank()) "$base?fps=4" else "$base?fps=4&token=$token"
        streamCache[id] = CachedStream(url, now)
        return url
    }

    private fun offline(
        profile: PrinterProfile,
        message: String,
        connection: ConnectionStatus = ConnectionStatus.OFFLINE,
    ): PrinterSnapshot = PrinterSnapshot(
        printerId = profile.id,
        connection = connection,
        state = PrinterState.OFFLINE,
        stateMessage = message,
        capabilities = capabilities(profile),
        updatedAt = System.currentTimeMillis(),
    )

    private fun backoffMillis(attempt: Int): Long = when (attempt) {
        0, 1 -> 2_000L
        2 -> 4_000L
        3 -> 8_000L
        else -> 15_000L
    }


    private val library = BambuddyLibraryApi(client)
    private val machine = BambuddyMachineApi(client)

    override suspend fun listFiles(profile: PrinterProfile, apiKey: String?) =
        library.listFiles(profile, apiKey)

    override suspend fun listFiles(profile: PrinterProfile, apiKey: String?, folder: PrinterFolder?) =
        library.listFiles(profile, apiKey, folder)

    override suspend fun folders(profile: PrinterProfile, apiKey: String?, parent: PrinterFolder?) =
        library.folders(profile, apiKey, parent)

    override suspend fun createFolder(profile: PrinterProfile, apiKey: String?, parent: PrinterFolder?, name: String) =
        library.createFolder(profile, apiKey, parent, name)

    override suspend fun filePreviews(profile: PrinterProfile, apiKey: String?, file: PrintFile) =
        library.filePreviews(profile, apiKey, file)

    override suspend fun timelapses(profile: PrinterProfile, apiKey: String?) =
        library.timelapses(profile, apiKey)

    override suspend fun timelapseBytes(profile: PrinterProfile, apiKey: String?, item: Timelapse) =
        library.timelapseBytes(profile, apiKey, item)

    override suspend fun deleteFile(profile: PrinterProfile, apiKey: String?, file: PrintFile) =
        library.deleteFile(profile, apiKey, file)

    override suspend fun renameFile(profile: PrinterProfile, apiKey: String?, file: PrintFile, newName: String) =
        library.renameFile(profile, apiKey, file, newName)

    override suspend fun moveFile(profile: PrinterProfile, apiKey: String?, file: PrintFile, destination: PrinterFolder?) =
        library.moveFile(profile, apiKey, file, destination)

    override suspend fun downloadFile(profile: PrinterProfile, apiKey: String?, file: PrintFile) =
        library.downloadFile(profile, apiKey, file)

    override suspend fun uploadFile(profile: PrinterProfile, apiKey: String?, fileName: String, bytes: ByteArray, folder: String?) =
        library.uploadFile(profile, apiKey, fileName, bytes, folder)

    override suspend fun powerDevices(profile: PrinterProfile, apiKey: String?) =
        machine.powerDevices(profile, apiKey)

    override suspend fun setPower(profile: PrinterProfile, apiKey: String?, deviceId: String, on: Boolean) =
        machine.setPower(profile, apiKey, deviceId, on)

    override suspend fun maintenance(profile: PrinterProfile, apiKey: String?) =
        machine.maintenance(profile, apiKey)

    override suspend fun spoolman(profile: PrinterProfile, apiKey: String?) =
        machine.spoolman(profile, apiKey)

    override suspend fun performMaintenance(profile: PrinterProfile, apiKey: String?, itemId: String) =
        machine.performMaintenance(profile, apiKey, itemId)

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

    override suspend fun moveQueueItem(profile: PrinterProfile, apiKey: String?, item: QueueItem, newPosition: Int, items: List<QueueItem>) =
        machine.moveQueueItem(profile, apiKey, item, newPosition, items)

    override suspend fun cancelQueueItem(profile: PrinterProfile, apiKey: String?, item: QueueItem) =
        machine.cancelQueueItem(profile, apiKey, item)

}
