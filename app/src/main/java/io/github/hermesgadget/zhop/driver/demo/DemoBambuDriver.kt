package io.github.hermesgadget.zhop.driver.demo

import android.content.Context
import android.util.Base64
import io.github.hermesgadget.zhop.R
import io.github.hermesgadget.zhop.core.model.AmsTray
import io.github.hermesgadget.zhop.core.model.AmsUnit
import io.github.hermesgadget.zhop.core.model.BedMesh
import io.github.hermesgadget.zhop.core.model.Capability
import io.github.hermesgadget.zhop.core.model.CommandResult
import io.github.hermesgadget.zhop.core.model.ConnectionStatus
import io.github.hermesgadget.zhop.core.model.DriverType
import io.github.hermesgadget.zhop.core.model.FilePreview
import io.github.hermesgadget.zhop.core.model.HistoryEntry
import io.github.hermesgadget.zhop.core.model.Macro
import io.github.hermesgadget.zhop.core.model.MacroParameter
import io.github.hermesgadget.zhop.core.model.MaintenanceItem
import io.github.hermesgadget.zhop.core.model.OutputPin
import io.github.hermesgadget.zhop.core.model.PowerDevice
import io.github.hermesgadget.zhop.core.model.PrintFile
import io.github.hermesgadget.zhop.core.model.PrintJob
import io.github.hermesgadget.zhop.core.model.PrinterCommand
import io.github.hermesgadget.zhop.core.model.PrinterFolder
import io.github.hermesgadget.zhop.core.model.PrinterMessage
import io.github.hermesgadget.zhop.core.model.PrinterProfile
import io.github.hermesgadget.zhop.core.model.PrinterSnapshot
import io.github.hermesgadget.zhop.core.model.PrinterState
import io.github.hermesgadget.zhop.core.model.QueueItem
import io.github.hermesgadget.zhop.core.model.Spool
import io.github.hermesgadget.zhop.core.model.SpoolmanStatus
import io.github.hermesgadget.zhop.core.model.Temperature
import io.github.hermesgadget.zhop.core.model.Timelapse
import io.github.hermesgadget.zhop.core.model.UpdateInfo
import io.github.hermesgadget.zhop.driver.api.PrinterDriver
import io.github.hermesgadget.zhop.driver.api.PrinterSession
import io.github.hermesgadget.zhop.driver.bambu.BambuLanDriver
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonPrimitive

/**
 * Debug-only decorator for the demo profile used by the screenshot gallery.
 * It deliberately never touches the network and delegates every real profile
 * back to the production Bambu LAN driver.
 */
class DemoBambuDriver(
    private val context: Context,
    private val fallback: BambuLanDriver = BambuLanDriver(),
) : PrinterDriver by fallback {
    override fun bind(profile: PrinterProfile, apiKey: String?): PrinterSession =
        if (isDemo(profile)) DemoSession(context, profile) else fallback.bind(profile, apiKey)

    override fun capabilities(profile: PrinterProfile): Set<Capability> =
        if (isDemo(profile)) DemoSession.CAPABILITIES else fallback.capabilities(profile)

    private fun isDemo(profile: PrinterProfile): Boolean =
        profile.driverOptions["demo"]?.jsonPrimitive?.booleanOrNull == true
}

private class DemoSession(
    private val context: Context,
    override val profile: PrinterProfile,
) : PrinterSession {
    override val capabilities: Set<Capability> = CAPABILITIES

    private val startedAt = System.currentTimeMillis()
    private val camera by lazy {
        val bytes = context.resources.openRawResource(R.raw.demo_camera).use { it.readBytes() }
        "data:image/jpeg;base64," + Base64.encodeToString(bytes, Base64.NO_WRAP)
    }

    override fun observe(): Flow<PrinterSnapshot> = flow {
        while (true) {
            emit(snapshot())
            delay(1_000)
        }
    }

    private fun snapshot(): PrinterSnapshot {
        val elapsed = 4_310L + ((System.currentTimeMillis() - startedAt) / 1_000L) % 600L
        val layer = 84 + ((System.currentTimeMillis() - startedAt) / 2_000L).toInt() % 8
        return PrinterSnapshot(
            printerId = profile.id,
            connection = ConnectionStatus.ONLINE,
            state = PrinterState.PRINTING,
            rawState = "RUNNING",
            job = PrintJob(
                filename = "Vase_mode_demo.gcode.3mf",
                displayName = "Vase mode demo",
                progress = 0.42f + layer / 1000f,
                layer = layer,
                totalLayers = 200,
                elapsedSeconds = elapsed,
                remainingSeconds = 5_720L - ((elapsed - 4_310L) % 600L),
                filamentUsedMm = 12_840f,
                filamentUsedGrams = 38.4f,
            ),
            temperatures = listOf(
                Temperature("Nozzle", 220f, 220f),
                Temperature("Bed", 60f, 60f),
                Temperature("Chamber", 28f, 0f),
            ),
            ams = listOf(
                AmsUnit(
                    id = 1,
                    humidity = 34,
                    temperature = 26f,
                    trays = listOf(
                        AmsTray(0, 0xFF202124, "PLA Matte Charcoal", 82),
                        AmsTray(1, 0xFF0E7490, "PLA Basic Teal", 61),
                        AmsTray(2, 0xFFF97316, "PETG HF Orange", 44),
                        AmsTray(3, 0xFFD4AF37, "PLA Silk Gold", 73),
                    ),
                ),
            ),
            messages = listOf(
                PrinterMessage("Demo profile", "Synthetic data — no printer is connected.", PrinterMessage.Severity.INFO),
            ),
            cameraUrl = camera,
            webcams = listOf(
                io.github.hermesgadget.zhop.core.model.WebcamConfig(
                    id = "demo-camera",
                    name = "Chamber camera",
                    snapshotUrl = camera,
                ),
            ),
            capabilities = capabilities,
            speedPercent = 100,
            fanPercent = 70,
            lightOn = true,
            objects = listOf(
                io.github.hermesgadget.zhop.core.model.PrintObject("Vase"),
                io.github.hermesgadget.zhop.core.model.PrintObject("Brim", excluded = true),
            ),
            updatedAt = System.currentTimeMillis(),
            lastSeenAt = System.currentTimeMillis(),
        )
    }

    override suspend fun execute(command: PrinterCommand): CommandResult = CommandResult.Success("Demo command sent")

    override suspend fun listFiles(folder: PrinterFolder?): List<PrintFile> = files

    override suspend fun createFolder(parent: PrinterFolder?, name: String): CommandResult =
        CommandResult.Success("Demo folder created")

    override suspend fun folders(parent: PrinterFolder?): List<PrinterFolder> = folders

    override suspend fun filePreviews(file: PrintFile): List<FilePreview> = listOf(
        FilePreview(camera, "Plate preview", 720, 405),
    )

    override suspend fun deleteFile(file: PrintFile): CommandResult = CommandResult.Success("Demo file deleted")

    override suspend fun downloadFile(file: PrintFile): ByteArray? = null

    override suspend fun uploadFile(fileName: String, bytes: ByteArray, folder: String?): CommandResult =
        CommandResult.Success("Demo file uploaded")

    override suspend fun renameFile(file: PrintFile, newName: String): CommandResult =
        CommandResult.Success("Demo file renamed")

    override suspend fun moveFile(file: PrintFile, destination: PrinterFolder?): CommandResult =
        CommandResult.Success("Demo file moved")

    override suspend fun stageFileForPrint(file: PrintFile, bytes: ByteArray): PrintFile = file

    override suspend fun macros(): List<Macro> = listOf(
        Macro("Preheat PLA", "Nozzle 210 / bed 60", "Preparation", listOf(MacroParameter("minutes", "2"))),
        Macro("Preheat PETG", "Nozzle 240 / bed 80", "Preparation"),
        Macro("Clean nozzle", "Heat and wipe the nozzle", "Maintenance"),
        Macro("Bed mesh", "Run a full bed mesh", "Calibration"),
    )

    override suspend fun pins(): List<OutputPin> = listOf(
        OutputPin("chamber-light", "Chamber light", 1f, 0f, 1f),
        OutputPin("nevermore", "Nevermore filter", 0.65f, 0f, 1f, pwm = true),
    )

    override suspend fun history(limit: Int): List<HistoryEntry> = listOf(
        HistoryEntry("h1", "Vase_mode_demo.gcode.3mf", "Completed", durationSeconds = 8_920, filamentGrams = 42.1f),
        HistoryEntry("h2", "Benchy_demo.gcode.3mf", "Completed", durationSeconds = 1_240, filamentGrams = 9.3f),
        HistoryEntry("h3", "Cable_clip_demo.gcode.3mf", "Completed", durationSeconds = 680, filamentGrams = 3.8f),
        HistoryEntry("h4", "Overhang_test_demo.gcode.3mf", "Failed", durationSeconds = 410, filamentGrams = 1.2f),
    ).take(limit)

    override suspend fun reprintHistory(entry: HistoryEntry): CommandResult = CommandResult.Success("Demo reprint queued")

    override suspend fun queue(): List<QueueItem> = listOf(
        QueueItem("q1", "Benchy_demo.gcode.3mf", "Queued", 0),
        QueueItem("q2", "Cable_clip_demo.gcode.3mf", "Queued", 1),
    )

    override suspend fun cancelQueueItem(item: QueueItem): CommandResult = CommandResult.Success("Demo queue item removed")

    override suspend fun queueStart(): CommandResult = CommandResult.Success("Demo queue started")

    override suspend fun queuePause(): CommandResult = CommandResult.Success("Demo queue paused")

    override suspend fun moveQueueItem(item: QueueItem, newPosition: Int, items: List<QueueItem>): CommandResult =
        CommandResult.Success("Demo queue reordered")

    override suspend fun powerDevices(): List<PowerDevice> = listOf(
        PowerDevice("plug-1", "Workshop plug", true, true, "Tasmota"),
    )

    override suspend fun setPower(deviceId: String, on: Boolean): CommandResult = CommandResult.Success("Demo plug toggled")

    override suspend fun maintenance(): List<MaintenanceItem> = listOf(
        MaintenanceItem("m1", "Lubricate Z rods", "Last done 42 days ago", due = false),
        MaintenanceItem("m2", "Replace nozzle", "0.4 mm brass · 280 h", warning = true),
    )

    override suspend fun spoolman(): SpoolmanStatus = SpoolmanStatus(
        enabled = true,
        connected = true,
        spools = listOf(
            Spool("s1", "Charcoal PLA", "PLA", "#202124", 612f, "AMS 1 · A"),
            Spool("s2", "Teal PLA", "PLA", "#0E7490", 488f, "AMS 1 · B"),
            Spool("s3", "Orange PETG", "PETG", "#F97316", 304f, "Shelf"),
        ),
    )

    override suspend fun configuration(): String = """
        [printer]
        kinematics = corexy
        max_velocity = 300
        max_accel = 5000

        [extruder]
        nozzle_diameter = 0.4
        max_temp = 300

        [bed_mesh]
        mesh_min = 20, 20
        mesh_max = 180, 180
    """.trimIndent()

    override suspend fun bedMesh(): BedMesh = BedMesh(
        profileName = "Default",
        profiles = listOf("Default", "Textured PEI"),
        meshMatrix = listOf(
            listOf(0.08f, 0.05f, 0.02f, 0.01f, 0.03f),
            listOf(0.04f, 0.01f, -0.02f, -0.03f, 0.00f),
            listOf(0.01f, -0.01f, -0.04f, -0.03f, 0.02f),
            listOf(0.03f, 0.00f, -0.02f, -0.01f, 0.04f),
            listOf(0.06f, 0.04f, 0.01f, 0.02f, 0.07f),
        ),
    )

    override suspend fun timelapses(): List<Timelapse> = listOf(Timelapse("t1", "Vase_mode_demo.mp4"))

    override suspend fun timelapseBytes(item: Timelapse): ByteArray? = null

    override suspend fun performMaintenance(itemId: String): CommandResult =
        CommandResult.Success("Demo maintenance marked done")

    override suspend fun updates(): List<UpdateInfo> = listOf(
        UpdateInfo("Firmware", "01.07.00.00", "01.07.00.00", updateAvailable = false),
        UpdateInfo("Studio", "02.04.00", "02.04.00", updateAvailable = false),
    )

    companion object {
        val CAPABILITIES = setOf(
            Capability.PAUSE_RESUME,
            Capability.CANCEL,
            Capability.TEMPERATURES,
            Capability.AMS,
            Capability.SPEED,
            Capability.JOG,
            Capability.EXTRUDE,
            Capability.FANS,
            Capability.HOME,
            Capability.MOTORS_OFF,
            Capability.MACROS,
            Capability.CONSOLE,
            Capability.EMERGENCY_STOP,
            Capability.BED_MESH,
            Capability.QUEUE_PAUSE,
            Capability.CONFIG,
            Capability.MAINTENANCE_ACTION,
            Capability.HISTORY,
        )

        private val folders = listOf(
            PrinterFolder("demo-folder", "Demo models", path = "Demo models"),
            PrinterFolder("functional-folder", "Functional parts", path = "Functional parts"),
        )

        private val files = listOf(
            PrintFile(
                "demo-vase",
                "Vase_mode_demo.gcode.3mf",
                path = "Demo models/Vase_mode_demo.gcode.3mf",
                sizeBytes = 2_480_000,
                printTimeSeconds = 8_920,
                filamentGrams = 42.1f,
            ),
            PrintFile(
                "demo-benchy",
                "Benchy_demo.gcode.3mf",
                path = "Demo models/Benchy_demo.gcode.3mf",
                sizeBytes = 1_240_000,
                printTimeSeconds = 1_240,
                filamentGrams = 9.3f,
            ),
            PrintFile(
                "demo-clip",
                "Cable_clip_demo.stl",
                path = "Functional parts/Cable_clip_demo.stl",
                sizeBytes = 184_000,
            ),
            PrintFile(
                "demo-plate",
                "Build_plate_layout.3mf",
                path = "Demo models/Build_plate_layout.3mf",
                sizeBytes = 620_000,
            ),
        )
    }
}
