package io.github.hermesgadget.zhop.core.notifications

import io.github.hermesgadget.zhop.core.data.AppSettings
import io.github.hermesgadget.zhop.core.model.AmsTray
import io.github.hermesgadget.zhop.core.model.AmsUnit
import io.github.hermesgadget.zhop.core.model.ConnectionStatus
import io.github.hermesgadget.zhop.core.model.LocalTimeWindow
import io.github.hermesgadget.zhop.core.model.PrinterNotificationOverrides
import io.github.hermesgadget.zhop.core.model.PrinterSnapshot
import io.github.hermesgadget.zhop.core.model.PrinterState
import io.github.hermesgadget.zhop.core.model.Spool
import io.github.hermesgadget.zhop.core.model.SpoolmanStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationPolicyTest {
    private val policy = NotificationPolicy()
    private val available = NotificationAvailability(permissionGranted = true, notificationsEnabled = true)

    private fun snapshotWith(percent: Int?, trayId: Int = 0, unitId: Int = 0): PrinterSnapshot =
        PrinterSnapshot(
            printerId = "p1",
            ams = listOf(
                AmsUnit(
                    id = unitId,
                    trays = listOf(
                        AmsTray(
                            id = trayId,
                            colorArgb = null,
                            material = "PLA",
                            remainingPercent = percent,
                        ),
                    ),
                ),
            ),
        )

    private fun resolved(
        global: AppSettings = AppSettings(),
        overrides: PrinterNotificationOverrides? = null,
    ): ResolvedNotificationSettings = policy.resolve(global, overrides)

    @Test fun globalSettingsApplyWithoutOverrides() {
        val settings = AppSettings(
            notifyPrintStarted = true,
            notifyPrintFinished = false,
            notifyErrors = false,
            lowSpoolThresholdPercent = 20,
        )
        val value = policy.resolve(settings, null)
        assertTrue(value.printStarted)
        assertFalse(value.printFinished)
        assertFalse(value.errors)
        assertEquals(20, value.lowSpoolThresholdPercent)
        assertTrue(value.allows(NotificationEvent.STARTED))
        assertFalse(value.allows(NotificationEvent.FINISHED))
    }

    @Test fun explicitOverrideBeatsGlobalInBothDirections() {
        val overrides = PrinterNotificationOverrides(
            notifyPrintStarted = false,
            notifyPrintFinished = true,
            notifyErrors = false,
        )
        val value = policy.resolve(
            AppSettings(notifyPrintStarted = true, notifyPrintFinished = false, notifyErrors = true),
            overrides,
        )
        assertFalse(value.printStarted)
        assertTrue(value.printFinished)
        assertFalse(value.errors)
    }

    @Test fun nullOverrideInheritsGlobal() {
        val value = policy.resolve(
            AppSettings(notifyStatusMessages = true, notifyProgress = false),
            PrinterNotificationOverrides(muted = false),
        )
        assertTrue(value.statusMessages)
        assertFalse(value.progress)
    }

    @Test fun mutedWinsOverEveryExplicitOnAndGlobalValue() {
        val value = policy.resolve(
            AppSettings(
                notifyPrintStarted = true,
                notifyPrintFinished = true,
                notifyPrintPaused = true,
                notifyErrors = true,
                notifyStatusMessages = true,
                notifyProgress = true,
                notifyCameraImage = true,
                lowSpoolThresholdPercent = 20,
            ),
            PrinterNotificationOverrides(
                muted = true,
                notifyErrors = true,
                notifyLowSpool = true,
            ),
        )
        assertTrue(value.muted)
        NotificationEvent.entries.forEach { event ->
            assertFalse("$event must be muted", value.allows(event))
        }
        assertEquals(
            LowSpoolOutcome.DISABLED,
            policy.evaluateLowSpool("p1", policy.readings(snapshotWith(1)), value).outcome,
        )
    }

    @Test fun progressStepOverrideIsClampedToSupportedRange() {
        assertEquals(5, policy.resolve(AppSettings(progressNotifyStep = 1), null).progressStep)
        assertEquals(50, policy.resolve(AppSettings(progressNotifyStep = 99), null).progressStep)
        assertEquals(
            10,
            policy.resolve(AppSettings(), PrinterNotificationOverrides(progressNotifyStep = 10)).progressStep,
        )
    }

    @Test fun progressGateSuppressesRepeatedPollsAndFirstObservation() {
        val value = resolved()
        assertNull(policy.progressAlert("p1", 0, value))
        assertNull(policy.progressAlert("p1", 10, value))
        assertEquals(ProgressAlert(percent = 26, bucket = 25), policy.progressAlert("p1", 26, value))
        assertNull(policy.progressAlert("p1", 27, value))
        assertEquals(ProgressAlert(percent = 55, bucket = 50), policy.progressAlert("p1", 55, value))
        assertEquals(ProgressAlert(percent = 76, bucket = 75), policy.progressAlert("p1", 76, value))
        assertNull(policy.progressAlert("p1", 99, value))
    }

    @Test fun progressGateHonoursPrinterIntervalAndReset() {
        val value = resolved(overrides = PrinterNotificationOverrides(progressNotifyStep = 10))
        assertNull(policy.progressAlert("p1", 0, value))
        assertEquals(10, policy.progressAlert("p1", 10, value)?.bucket)
        assertNull(policy.progressAlert("p1", 18, value))
        policy.resetProgress("p1")
        assertNull(policy.progressAlert("p1", 20, value))
        assertEquals(30, policy.progressAlert("p1", 30, value)?.bucket)
    }

    @Test fun progressDisabledKeepsBaselineWithoutPosting() {
        val off = resolved(AppSettings(notifyProgress = false))
        assertNull(policy.progressAlert("p1", 0, off))
        assertNull(policy.progressAlert("p1", 30, off))
        val on = resolved(AppSettings(notifyProgress = true))
        assertNull(policy.progressAlert("p1", 30, on))
        assertEquals(50, policy.progressAlert("p1", 50, on)?.bucket)
    }

    @Test fun onlineIdlePrinterIsEvaluatedNormally() {
        val snapshot = snapshotWith(10).copy(
            connection = ConnectionStatus.ONLINE,
            state = PrinterState.IDLE,
        )
        val decision = policy.evaluateLowSpool(
            "p1",
            policy.readings(snapshot),
            resolved(AppSettings(lowSpoolThresholdPercent = 20)),
        )
        assertEquals(LowSpoolOutcome.ALERT, decision.outcome)
    }

    @Test fun lowSpoolDisabledWhenThresholdIsNull() {
        val value = resolved(AppSettings(lowSpoolThresholdPercent = null))
        assertFalse(value.lowSpoolEnabled)
        val decision = policy.evaluateLowSpool("p1", policy.readings(snapshotWith(1)), value)
        assertEquals(LowSpoolOutcome.DISABLED, decision.outcome)
        assertTrue(decision.alerts.isEmpty())
    }

    @Test fun lowSpoolDisabledByPerPrinterToggleAndByMute() {
        val threshold = AppSettings(lowSpoolThresholdPercent = 20)
        val disabled = policy.resolve(threshold, PrinterNotificationOverrides(notifyLowSpool = false))
        assertEquals(
            LowSpoolOutcome.DISABLED,
            policy.evaluateLowSpool("p1", policy.readings(snapshotWith(1)), disabled).outcome,
        )
        val muted = policy.resolve(threshold, PrinterNotificationOverrides(muted = true))
        assertEquals(
            LowSpoolOutcome.DISABLED,
            policy.evaluateLowSpool("p1", policy.readings(snapshotWith(1)), muted).outcome,
        )
    }

    @Test fun lowSpoolUnknownWhenThereAreNoReadings() {
        val value = resolved(AppSettings(lowSpoolThresholdPercent = 20))
        val decision = policy.evaluateLowSpool("p1", emptyList(), value)
        assertEquals(LowSpoolOutcome.UNKNOWN, decision.outcome)
        assertTrue(decision.alerts.isEmpty())
    }

    @Test fun lowSpoolUnknownWhenEveryPercentageIsMissing() {
        val value = resolved(AppSettings(lowSpoolThresholdPercent = 20))
        val unknownAms = policy.evaluateLowSpool(
            "p1",
            policy.readings(snapshotWith(null)),
            value,
        )
        assertEquals(LowSpoolOutcome.UNKNOWN, unknownAms.outcome)
        assertEquals(listOf("AMS 1 · Tray 1"), unknownAms.unknown)
        assertTrue(unknownAms.alerts.isEmpty())
    }

    @Test fun lowSpoolAlertsOncePerPrinterTrayThreshold() {
        val value = resolved(AppSettings(lowSpoolThresholdPercent = 20))
        val snapshot = snapshotWith(18)
        val first = policy.evaluateLowSpool("p1", policy.readings(snapshot), value)
        assertEquals(LowSpoolOutcome.ALERT, first.outcome)
        assertEquals(1, first.alerts.size)
        assertEquals(18, first.alerts.single().percent)
        assertEquals(20, first.alerts.single().threshold)
        assertEquals("p1", first.alerts.single().printerId)
        assertEquals("ams:0:0", first.alerts.single().trayKey)

        repeat(5) {
            val repeated = policy.evaluateLowSpool("p1", policy.readings(snapshot), value)
            assertEquals(LowSpoolOutcome.ALREADY_NOTIFIED, repeated.outcome)
            assertTrue(repeated.alerts.isEmpty())
        }
    }

    @Test fun lowSpoolAlertsAtTheThresholdInclusive() {
        val value = resolved(AppSettings(lowSpoolThresholdPercent = 20))
        assertEquals(
            LowSpoolOutcome.ALERT,
            policy.evaluateLowSpool("p1", policy.readings(snapshotWith(20)), value).outcome,
        )
    }

    @Test fun lowSpoolRearmsAfterRecovery() {
        val value = resolved(AppSettings(lowSpoolThresholdPercent = 20))
        assertEquals(
            LowSpoolOutcome.ALERT,
            policy.evaluateLowSpool("p1", policy.readings(snapshotWith(10)), value).outcome,
        )
        assertEquals(
            LowSpoolOutcome.CLEAR,
            policy.evaluateLowSpool("p1", policy.readings(snapshotWith(40)), value).outcome,
        )
        assertEquals(
            LowSpoolOutcome.ALERT,
            policy.evaluateLowSpool("p1", policy.readings(snapshotWith(5)), value).outcome,
        )
    }

    @Test fun thresholdChangeRearmsTheSameTray() {
        val low = snapshotWith(12)
        assertEquals(
            LowSpoolOutcome.ALERT,
            policy.evaluateLowSpool("p1", policy.readings(low), resolved(AppSettings(lowSpoolThresholdPercent = 20))).outcome,
        )
        assertEquals(
            LowSpoolOutcome.ALERT,
            policy.evaluateLowSpool("p1", policy.readings(low), resolved(AppSettings(lowSpoolThresholdPercent = 15))).outcome,
        )
    }

    @Test fun missingOrUnknownTrayKeepsTheDedupeKey() {
        val value = resolved(AppSettings(lowSpoolThresholdPercent = 20))
        assertEquals(
            LowSpoolOutcome.ALERT,
            policy.evaluateLowSpool("p1", policy.readings(snapshotWith(10)), value).outcome,
        )
        assertEquals(
            LowSpoolOutcome.UNKNOWN,
            policy.evaluateLowSpool("p1", emptyList(), value).outcome,
        )
        assertEquals(
            LowSpoolOutcome.UNKNOWN,
            policy.evaluateLowSpool("p1", policy.readings(snapshotWith(null)), value).outcome,
        )
        assertEquals(
            LowSpoolOutcome.ALREADY_NOTIFIED,
            policy.evaluateLowSpool("p1", policy.readings(snapshotWith(9)), value).outcome,
        )
    }

    @Test fun healthySpoolStaysClearAndDoesNotAlert() {
        val value = resolved(AppSettings(lowSpoolThresholdPercent = 20))
        val decision = policy.evaluateLowSpool("p1", policy.readings(snapshotWith(80)), value)
        assertEquals(LowSpoolOutcome.CLEAR, decision.outcome)
        assertTrue(decision.alerts.isEmpty())
        assertTrue(decision.unknown.isEmpty())
    }

    @Test fun missingTraysAreNotTreatedAsEmpty() {
        val snapshot = PrinterSnapshot(
            printerId = "p1",
            ams = listOf(
                AmsUnit(
                    id = 0,
                    trays = listOf(
                        AmsTray(0, null, "PLA", 80, exists = false),
                        AmsTray(1, null, "PLA", 10, exists = true),
                    ),
                ),
            ),
        )
        val decision = policy.evaluateLowSpool(
            "p1",
            policy.readings(snapshot),
            resolved(AppSettings(lowSpoolThresholdPercent = 20)),
        )
        assertEquals(LowSpoolOutcome.ALERT, decision.outcome)
        assertEquals("ams:0:1", decision.alerts.single().trayKey)
    }

    @Test fun mixedKnownAndUnknownKeepsUnknownSeparate() {
        val snapshot = PrinterSnapshot(
            printerId = "p1",
            ams = listOf(
                AmsUnit(
                    id = 0,
                    trays = listOf(
                        AmsTray(0, null, "PLA", 50),
                        AmsTray(1, null, "PETG", null),
                    ),
                ),
            ),
        )
        val decision = policy.evaluateLowSpool(
            "p1",
            policy.readings(snapshot),
            resolved(AppSettings(lowSpoolThresholdPercent = 20)),
        )
        assertEquals(LowSpoolOutcome.CLEAR, decision.outcome)
        assertEquals(listOf("AMS 1 · Tray 2"), decision.unknown)
    }

    @Test fun spoolmanGramsRemainUnknownInsteadOfGuessedAsPercent() {
        val spoolman = SpoolmanStatus(
            enabled = true,
            connected = true,
            spools = listOf(Spool(id = "s1", name = "PLA spool", material = "PLA", remainingWeight = 80f)),
        )
        val readings = policy.readings(PrinterSnapshot(printerId = "p1"), spoolman)
        assertEquals(1, readings.size)
        assertEquals(LowSpoolSource.SPOOLMAN, readings.single().source)
        assertNull(readings.single().remainingPercent)
        val decision = policy.evaluateLowSpool(
            "p1",
            readings,
            resolved(AppSettings(lowSpoolThresholdPercent = 20)),
        )
        assertEquals(LowSpoolOutcome.UNKNOWN, decision.outcome)
        assertTrue(decision.alerts.isEmpty())
    }

    @Test fun amsPercentagesTakePriorityOverSpoolmanInventory() {
        val spoolman = SpoolmanStatus(
            enabled = true,
            connected = true,
            spools = listOf(Spool(id = "s1", name = "PLA spool", material = "PLA", remainingWeight = 10f)),
        )
        val readings = policy.readings(snapshotWith(70), spoolman)
        assertEquals(1, readings.size)
        assertEquals(LowSpoolSource.AMS, readings.single().source)
        assertEquals(70, readings.single().remainingPercent)
    }

    @Test fun permissionDeniedBlocksEveryEvent() {
        val denied = NotificationAvailability(permissionGranted = false, notificationsEnabled = true)
        val value = resolved()
        NotificationEvent.entries.forEach { event ->
            assertFalse("$event must be blocked without permission", policy.shouldPost(event, value, denied))
        }
    }

    @Test fun userDisabledNotificationsBlockEveryEvent() {
        val disabled = NotificationAvailability(permissionGranted = true, notificationsEnabled = false)
        val value = resolved()
        NotificationEvent.entries.forEach { event ->
            assertFalse("$event must be blocked when notifications are off", policy.shouldPost(event, value, disabled))
        }
    }

    @Test fun quietHoursSuppressNonErrorsButNotErrors() {
        val value = resolved()
        assertFalse(policy.shouldPost(NotificationEvent.STARTED, value, available, quietHours = true))
        assertFalse(policy.shouldPost(NotificationEvent.LOW_SPOOL, value, available, quietHours = true))
        assertTrue(policy.shouldPost(NotificationEvent.ERROR, value, available, quietHours = true))
        assertTrue(policy.shouldPost(NotificationEvent.STARTED, value, available, quietHours = false))
    }

    @Test fun quietHoursWrapMidnight() {
        val overnight = LocalTimeWindow(22 * 60, 6 * 60)
        assertTrue(policy.isQuietHours(overnight, 23 * 60))
        assertTrue(policy.isQuietHours(overnight, 0))
        assertTrue(policy.isQuietHours(overnight, 5 * 60 + 59))
        assertFalse(policy.isQuietHours(overnight, 6 * 60))
        assertFalse(policy.isQuietHours(overnight, 12 * 60))
        assertFalse(policy.isQuietHours(null, 23 * 60))
    }
}
