package io.github.hermesgadget.zhop.driver.bambu

import android.annotation.SuppressLint
import android.util.Log
import io.github.hermesgadget.zhop.core.model.Capability
import io.github.hermesgadget.zhop.core.model.CommandResult
import io.github.hermesgadget.zhop.core.model.ConnectionStatus
import io.github.hermesgadget.zhop.core.model.DriverType
import io.github.hermesgadget.zhop.core.model.FailureKind
import io.github.hermesgadget.zhop.core.model.FilePreview
import io.github.hermesgadget.zhop.core.model.StartOptions
import io.github.hermesgadget.zhop.core.model.PrintFile
import io.github.hermesgadget.zhop.core.model.PrinterCommand
import io.github.hermesgadget.zhop.core.model.PrinterFolder
import io.github.hermesgadget.zhop.core.model.PrinterProfile
import io.github.hermesgadget.zhop.core.model.PrinterSnapshot
import io.github.hermesgadget.zhop.core.model.PrinterState
import io.github.hermesgadget.zhop.core.model.ProbeResult
import io.github.hermesgadget.zhop.driver.api.PrinterDriver
import io.github.hermesgadget.zhop.core.net.PrivateNetworkInterceptor
import io.github.hermesgadget.zhop.driver.api.obj
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.net.URI
import java.util.Base64
import java.util.zip.ZipInputStream
import java.util.concurrent.atomic.AtomicInteger

/**
 * Direct Bambu Lab LAN-only transport.
 *
 * This is the normal printer pairing path: enter the printer IP, serial number
 * and LAN access code. The printer's MQTT broker carries telemetry and commands;
 * no Bambu cloud or Bambuddy server is involved.
 *
 * File transfer uses the printer's implicit-FTPS server; the A1/P1 chamber camera
 * is bridged through a loopback HTTP endpoint so the existing Compose camera UI
 * can render its proprietary JPEG stream. X1 RTSPS cameras are not implemented.
 */
class BambuLanDriver : PrinterDriver {
    override val type: DriverType = DriverType.BAMBU_LAN
    private val sequence = AtomicInteger(1)

    override fun capabilities(profile: PrinterProfile): Set<Capability> = BambuLanMapper.capabilities

    override suspend fun probe(profile: PrinterProfile, apiKey: String?): ProbeResult {
        val connection = context(profile, apiKey)
            ?: return ProbeResult(false, message = "Enter the printer IP, serial number and LAN access code")
        return withContext(Dispatchers.IO) {
            val client = BambuMqttClient(connection.host, connection.serial, connection.accessCode)
            try {
                client.connect()
                client.subscribe(client.reportTopic)
                client.pushAll()
                val deadline = System.currentTimeMillis() + 12_000
                while (System.currentTimeMillis() < deadline) {
                    val payload = client.readPublish(3_000) ?: continue
                    val root = runCatching { Json.parseToJsonElement(payload).jsonObject }.getOrNull() ?: continue
                    val print = root.obj("print") ?: continue
                    val snapshot = BambuLanMapper.map(profile, print)
                    return@withContext ProbeResult(
                        ok = true,
                        name = profile.name.ifBlank { "Bambu Lab printer" },
                        model = "Bambu Lab",
                        message = "Bambu LAN MQTT reachable · ${snapshot.state.name.lowercase()}",
                        capabilities = capabilities(profile),
                    )
                }
                ProbeResult(false, message = "Bambu printer accepted MQTT but sent no status report")
            } catch (e: Exception) {
                ProbeResult(false, message = e.message ?: "Bambu LAN unreachable")
            } finally {
                client.close()
            }
        }
    }

    override fun observe(profile: PrinterProfile, apiKey: String?): Flow<PrinterSnapshot> = flow {
        val connection = context(profile, apiKey)
        if (connection == null) {
            emit(offline(profile, "Enter the printer IP, serial number and LAN access code"))
            return@flow
        }
        var attempt = 0
        // The camera is independent of the MQTT status transport. Keep its
        // loopback bridge alive across MQTT reconnects so the existing camera
        // URL does not disappear while the printer reconnects.
        var camera: BambuCameraHub? = null
        try {
            while (currentCoroutineContext().isActive) {
                if (camera == null) {
                    camera = runCatching {
                        BambuCameraHub(connection.host, connection.accessCode).also { it.start() }
                    }.getOrNull()
                }
                val client = BambuMqttClient(connection.host, connection.serial, connection.accessCode)
                try {
                    emit(offline(profile, "Connecting to Bambu LAN", ConnectionStatus.CONNECTING))
                    client.connect()
                    client.subscribe(client.reportTopic)
                    client.pushAll()
                    attempt = 0
                    var state = JsonObject(emptyMap())
                    while (currentCoroutineContext().isActive) {
                        val payload = client.readPublish(45_000)
                        if (payload == null) {
                            client.ping()
                            continue
                        }
                        val root = runCatching { Json.parseToJsonElement(payload).jsonObject }.getOrNull()
                            ?: continue
                        val update = root.obj("print") ?: continue
                        state = BambuLanMapper.merge(state, update)
                        emit(
                            BambuLanMapper.map(
                                profile,
                                state,
                                cameraUrl = camera?.takeIf { it.hasFrame() }?.snapshotUrl(),
                                cameraStreamUrl = camera?.takeIf { it.hasFrame() }?.streamUrl(),
                            ),
                        )
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    emit(offline(profile, e.message ?: "Bambu LAN unreachable"))
                    attempt += 1
                    delay(backoffMillis(attempt))
                } finally {
                    client.close()
                }
            }
        } finally {
            camera?.close()
        }
    }.flowOn(Dispatchers.IO)

    override suspend fun execute(
        profile: PrinterProfile,
        apiKey: String?,
        command: PrinterCommand,
    ): CommandResult {
        val connection = context(profile, apiKey)
            ?: return CommandResult.Failure("Enter the printer IP, serial number and LAN access code", FailureKind.AUTH)
        val payload = commandPayload(command)
            ?: return CommandResult.Failure("Not supported over Bambu LAN yet", FailureKind.UNSUPPORTED)
        return withContext(Dispatchers.IO) {
            val client = BambuMqttClient(connection.host, connection.serial, connection.accessCode)
            try {
                client.connect()
                client.publish(client.requestTopic, payload, qos = 1)
                CommandResult.Success("Command sent over Bambu LAN")
            } catch (e: Exception) {
                CommandResult.Failure(e.message ?: "Bambu LAN command failed", FailureKind.UNREACHABLE)
            } finally {
                client.close()
            }
        }
    }

    override suspend fun listFiles(profile: PrinterProfile, apiKey: String?): List<PrintFile> =
        listFiles(profile, apiKey, null)

    override suspend fun listFiles(
        profile: PrinterProfile,
        apiKey: String?,
        folder: PrinterFolder?,
    ): List<PrintFile> = withContext(Dispatchers.IO) {
        val store = fileStore(profile, apiKey) ?: return@withContext emptyList()
        store.listFiles(folder)
    }

    override suspend fun folders(
        profile: PrinterProfile,
        apiKey: String?,
        parent: PrinterFolder?,
    ): List<PrinterFolder> = withContext(Dispatchers.IO) {
        val store = fileStore(profile, apiKey) ?: return@withContext emptyList()
        store.folders(parent)
    }

    override suspend fun createFolder(
        profile: PrinterProfile,
        apiKey: String?,
        parent: PrinterFolder?,
        name: String,
    ): CommandResult = withContext(Dispatchers.IO) {
        val store = fileStore(profile, apiKey)
            ?: return@withContext CommandResult.Failure("Enter the printer IP, serial number and LAN access code", FailureKind.AUTH)
        store.createFolder(parent, name)
    }

    override suspend fun deleteFile(
        profile: PrinterProfile,
        apiKey: String?,
        file: PrintFile,
    ): CommandResult = withContext(Dispatchers.IO) {
        val store = fileStore(profile, apiKey)
            ?: return@withContext CommandResult.Failure("Enter the printer IP, serial number and LAN access code", FailureKind.AUTH)
        store.deleteFile(file)
    }

    override suspend fun downloadFile(
        profile: PrinterProfile,
        apiKey: String?,
        file: PrintFile,
    ): ByteArray? = withContext(Dispatchers.IO) {
        fileStore(profile, apiKey)?.downloadFile(file)
    }

    override suspend fun uploadFile(
        profile: PrinterProfile,
        apiKey: String?,
        fileName: String,
        bytes: ByteArray,
        folder: String?,
    ): CommandResult = withContext(Dispatchers.IO) {
        val store = fileStore(profile, apiKey)
            ?: return@withContext CommandResult.Failure("Enter the printer IP, serial number and LAN access code", FailureKind.AUTH)
        store.uploadFile(fileName, bytes, folder)
    }

    override suspend fun stageFileForPrint(
        profile: PrinterProfile,
        apiKey: String?,
        file: PrintFile,
        bytes: ByteArray,
    ): PrintFile? = withContext(Dispatchers.IO) {
        fileStore(profile, apiKey)?.stageFileForPrint(file, bytes)
    }

    override suspend fun renameFile(
        profile: PrinterProfile,
        apiKey: String?,
        file: PrintFile,
        newName: String,
    ): CommandResult = withContext(Dispatchers.IO) {
        val store = fileStore(profile, apiKey)
            ?: return@withContext CommandResult.Failure("Enter the printer IP, serial number and LAN access code", FailureKind.AUTH)
        store.renameFile(file, newName)
    }

    override suspend fun moveFile(
        profile: PrinterProfile,
        apiKey: String?,
        file: PrintFile,
        destination: PrinterFolder?,
    ): CommandResult = withContext(Dispatchers.IO) {
        val store = fileStore(profile, apiKey)
            ?: return@withContext CommandResult.Failure("Enter the printer IP, serial number and LAN access code", FailureKind.AUTH)
        store.moveFile(file, destination)
    }

    override suspend fun filePreviews(
        profile: PrinterProfile,
        apiKey: String?,
        file: PrintFile,
    ): List<FilePreview> = withContext(Dispatchers.IO) {
        fileStore(profile, apiKey)?.filePreviews(file).orEmpty()
    }

    private fun fileStore(profile: PrinterProfile, apiKey: String?): BambuFileStore? {
        val connection = context(profile, apiKey) ?: return null
        return BambuFileStore(connection.host, connection.accessCode)
    }

    @SuppressLint("SdCardPath")
    private fun startFilePayload(
        seq: String,
        file: PrintFile,
        options: StartOptions,
    ): String {
        val path = (file.path ?: file.name).removePrefix("/")
        if (file.name.endsWith(".gcode", true) && !file.name.endsWith(".3mf", true)) {
            return buildJsonObject {
                put("print", buildJsonObject {
                    put("sequence_id", seq)
                    put("command", "gcode_file")
                    put("param", "/sdcard/$path")
                })
            }.toString()
        }
        return buildJsonObject {
            put("print", buildJsonObject {
                put("sequence_id", seq)
                put("command", "project_file")
                put("param", "Metadata/plate_1.gcode")
                put("project_id", "0")
                put("profile_id", "0")
                put("task_id", "0")
                put("subtask_id", "0")
                put("subtask_name", file.name.removeSuffix(".3mf").removeSuffix(".gcode"))
                put("url", "file:///sdcard/$path")
                put("file", path)
                put("md5", "")
                put("timelapse", false)
                put("bed_type", "auto")
                put("bed_levelling", options.bedLevelling)
                put("flow_cali", options.flowCalibration)
                put("vibration_cali", options.vibrationCalibration)
                put("layer_inspect", false)
                put("use_ams", options.useAms)
                put("ams_mapping", kotlinx.serialization.json.JsonArray(emptyList()))
            })
        }.toString()
    }

    private fun commandPayload(command: PrinterCommand): String? {
        val seq = sequence.getAndIncrement().toString()
        return when (command) {
            PrinterCommand.Pause -> printCommand(seq, "pause")
            PrinterCommand.Resume -> printCommand(seq, "resume")
            PrinterCommand.Cancel -> printCommand(seq, "stop")
            is PrinterCommand.SetNozzleTarget -> gcode(seq, "M104 S${command.celsius}")
            is PrinterCommand.SetBedTarget -> gcode(seq, "M140 S${command.celsius}")
            is PrinterCommand.SetFanPercent -> gcode(seq, "M106 S${command.percent.coerceIn(0, 100) * 255 / 100}")
            is PrinterCommand.SetSpeedPercent -> printSpeed(seq, command.percent)
            PrinterCommand.Home -> gcode(seq, "G28")
            PrinterCommand.MotorsOff -> gcode(seq, "M84")
            is PrinterCommand.StartFile -> startFilePayload(seq, command.file, command.options)
            is PrinterCommand.LoadAmsTray -> buildJsonObject {
                put("print", buildJsonObject {
                    put("sequence_id", seq)
                    put("command", "ams_change_filament")
                    put("target", command.trayId)
                    put("curr_temp", 0)
                    put("tar_temp", 0)
                })
            }.toString()
            is PrinterCommand.SetLight -> buildJsonObject {
                put("system", buildJsonObject {
                    put("sequence_id", seq)
                    put("command", "ledctrl")
                    put("led_node", "chamber_light")
                    put("led_mode", if (command.on) "on" else "off")
                    put("led_on_time", 500)
                    put("led_off_time", 500)
                    put("loop_times", 1)
                    put("interval_time", 1000)
                })
            }.toString()
            else -> null
        }
    }

    private fun printCommand(seq: String, command: String): String = buildJsonObject {
        put("print", buildJsonObject {
            put("sequence_id", seq)
            put("command", command)
            put("param", "")
        })
    }.toString()

    private fun printSpeed(seq: String, percent: Int): String {
        val level = when {
            percent <= 50 -> 1
            percent <= 100 -> 2
            percent <= 124 -> 3
            else -> 4
        }
        return buildJsonObject {
            put("print", buildJsonObject {
                put("sequence_id", seq)
                put("command", "print_speed")
                put("param", level.toString())
            })
        }.toString()
    }

    private fun gcode(seq: String, script: String): String = buildJsonObject {
        put("print", buildJsonObject {
            put("sequence_id", seq)
            put("command", "gcode_line")
            put("param", script)
        })
    }.toString()

    private fun context(profile: PrinterProfile, apiKey: String?): Connection? {
        val host = runCatching { URI(profile.baseUrl).host }.getOrNull()
            ?.takeIf { it.isNotBlank() }
            ?: profile.baseUrl.substringAfter("://").substringBefore('/').substringBefore(':')
                .takeIf { it.isNotBlank() }
            ?: return null
        if (!PrivateNetworkInterceptor.isPrivateHost(host)) return null
        val serial = profile.driverOptions["serial"]?.jsonPrimitive?.contentOrNull?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: return null
        val accessCode = apiKey?.trim()?.takeIf { it.isNotBlank() } ?: return null
        return Connection(host, serial, accessCode)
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

    private data class Connection(
        val host: String,
        val serial: String,
        val accessCode: String,
    )
}
