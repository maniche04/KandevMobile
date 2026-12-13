package ca.mslab.forge.notify

import ca.mslab.forge.data.TaskSummary
import ca.mslab.forge.data.sync.toRow
import org.junit.Assert.*
import org.junit.Test

class MonitorStateTest {
    @Test fun pendingRequestOverridesRunningFlag() {
        val row = TaskSummary("t", "Test", "RUNNING", sessionState = "RUNNING").toRow("w")
        assertTrue(row.needsMonitor)
        assertFalse(row.copy(pendingAction = "approval").needsMonitor)
        assertFalse(row.copy(pendingAction = "question").needsMonitor)
        assertFalse(row.copy(running = false).needsMonitor)
    }

    @Test fun monitorDeadlines() {
        val active = MonitorState(working = true, push = false, online = true)
        assertNull(active.remaining(true, 0))
        assertEquals(0L, active.copy(push = true).remaining(false, 0))
        assertEquals(20_000L, active.copy(working = false).remaining(false, 0))
        assertEquals(120_000L, active.copy(online = false).remaining(false, 0))
        assertEquals(1L, active.copy(online = false).remaining(false, 7_199_999))
        assertEquals(0L, active.remaining(false, 7_200_001))
    }
}
