package io.github.hermesgadget.zhop.core.maintenance

import io.github.hermesgadget.zhop.core.model.MaintenanceDueState.*
import io.github.hermesgadget.zhop.core.schedule.testPreferences
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class MaintenanceStoreTest {
    @Test fun `usage is per printer and repeated refresh does not increment it`() = runTest {
        val prefs = testPreferences()
        val store = MaintenanceStore(prefs)
        store.setRule("a", "target-a", 10, 7200)
        store.setRule("b", "target-b", 10, null)
        repeat(2) { store.refresh("a", "target-a", Usage(9, 7200), 1000) }
        val reopened = MaintenanceStore(prefs)
        assertEquals(DUE, reopened.get("a", "target-a")?.record?.dueState)
        assertEquals(9L, reopened.get("a", "target-a")?.record?.completedPrints)
        assertEquals(UNKNOWN, reopened.get("b", "target-b")?.record?.dueState)
    }

    @Test fun `mark done records a baseline and later usage becomes due again`() = runTest {
        val store = MaintenanceStore(testPreferences())
        store.setRule("a", "target-a", 10, null)
        store.refresh("a", "target-a", Usage(12, 3500), 10)
        store.markDone("a", "target-a", Usage(12, 3500), 20)
        val record = store.get("a", "target-a")!!.record
        assertEquals(12L, record.serviceHistory.single().completedPrints)
        assertEquals(NOT_DUE, record.dueState)
        store.refresh("a", "target-a", Usage(22, 7000), 30)
        assertEquals(DUE, store.get("a", "target-a")?.record?.dueState)
    }

    @Test fun `truncated history does not turn a due reminder into okay`() = runTest {
        val store = MaintenanceStore(testPreferences())
        store.setRule("a", "target-a", 10, null)
        store.refresh("a", "target-a", Usage(30, 9000), 10)
        store.refresh("a", "target-a", Usage(3, 1000), 20)
        assertEquals(UNKNOWN, store.get("a", "target-a")?.record?.dueState)
        assertNull(store.get("a", "different target"))
    }
}
