package io.github.hermesgadget.zhop.core.data

import io.github.hermesgadget.zhop.core.model.Capability
import io.github.hermesgadget.zhop.core.model.CommandResult
import io.github.hermesgadget.zhop.core.model.ConnectionStatus
import io.github.hermesgadget.zhop.core.model.DriverType
import io.github.hermesgadget.zhop.core.model.PrintFile
import io.github.hermesgadget.zhop.core.model.PrinterCommand
import io.github.hermesgadget.zhop.core.model.PrinterProfile
import io.github.hermesgadget.zhop.core.model.PrinterSnapshot
import io.github.hermesgadget.zhop.core.model.ProbeResult
import io.github.hermesgadget.zhop.driver.api.PrinterDriver
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class CameraRetentionSessionTest {
    private val profile = PrinterProfile(
        id = "printer",
        name = "Printer",
        driver = DriverType.MOONRAKER,
        baseUrl = "http://printer.invalid",
    )

    private class FakeDriver(private val snapshots: Channel<PrinterSnapshot>) : PrinterDriver {
        override val type: DriverType = DriverType.MOONRAKER
        override fun capabilities(profile: PrinterProfile) = emptySet<Capability>()
        override suspend fun probe(profile: PrinterProfile, apiKey: String?) = ProbeResult(true)
        override fun observe(profile: PrinterProfile, apiKey: String?): Flow<PrinterSnapshot> =
            snapshots.receiveAsFlow()
        override suspend fun execute(profile: PrinterProfile, apiKey: String?, command: PrinterCommand) =
            CommandResult.Success()
        override suspend fun listFiles(profile: PrinterProfile, apiKey: String?) = emptyList<PrintFile>()
    }

    @Test
    fun aSnapshotWithoutCameraMetadataDoesNotRemoveTheCameraFromTheFleetState() = runTest {
        val updates = Channel<PrinterSnapshot>(Channel.UNLIMITED)
        val sessions = FleetSessions(listOf(FakeDriver(updates)), backgroundScope)
        sessions.reconcile(mapOf(profile.id to FleetEntry(profile, CredentialRead.Missing)))
        runCurrent()

        val now = System.currentTimeMillis()
        updates.send(
            PrinterSnapshot(
                printerId = profile.id,
                connection = ConnectionStatus.ONLINE,
                cameraUrl = "http://camera/snapshot",
                cameraStreamUrl = "http://camera/stream",
                updatedAt = now,
            ),
        )
        runCurrent()
        assertEquals("http://camera/stream", sessions.snapshots.value.getValue(profile.id).cameraStreamUrl)

        updates.send(
            PrinterSnapshot(
                printerId = profile.id,
                connection = ConnectionStatus.ONLINE,
                updatedAt = now + 1,
            ),
        )
        runCurrent()

        assertEquals("http://camera/snapshot", sessions.snapshots.value.getValue(profile.id).cameraUrl)
        assertEquals("http://camera/stream", sessions.snapshots.value.getValue(profile.id).cameraStreamUrl)
    }
}
