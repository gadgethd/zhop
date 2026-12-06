package io.github.hermesgadget.zhop.ui

import org.junit.Assert.*
import org.junit.Test

class LanAccessTest {
    @Test fun `only permission restricted Android versions need recovery`() {
        assertEquals(LanAccessState.ALLOWED, lanAccessState(36, false, false, false))
        assertEquals(LanAccessState.REQUEST, lanAccessState(37, false, false, false))
        assertEquals(LanAccessState.RETRY, lanAccessState(37, false, true, true))
        assertEquals(LanAccessState.SETTINGS, lanAccessState(37, false, true, false))
        assertEquals(LanAccessState.ALLOWED, lanAccessState(37, true, true, false))
    }

    @Test fun `rechecking after revocation disables monitoring without changing preference`() {
        val enabled = true
        assertTrue(shouldMonitor(enabled, lanAccessState(37, true, true, false)))
        assertFalse(shouldMonitor(enabled, lanAccessState(37, false, true, false)))
        assertFalse(shouldMonitor(false, LanAccessState.ALLOWED))
    }
}
