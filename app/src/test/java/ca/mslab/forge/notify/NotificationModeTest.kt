package ca.mslab.forge.notify

import org.junit.Assert.*
import org.junit.Test

class NotificationModeTest {
    @Test fun everyModeKeepsSuccessfulAndFailedTurnAlerts() {
        for (mode in NotificationMode.entries) {
            assertTrue(mode.allows(AlertKind.TurnFinished))
            assertTrue(mode.allows(AlertKind.Failed))
            assertEquals(mode, NotificationMode.of(mode.name))
        }
        assertEquals(NotificationMode.Live, NotificationMode.of(null))
        assertEquals(NotificationMode.Live, NotificationMode.of("unknown"))
    }

    @Test fun approvalsAreOptionalWhenProgressIsOff() {
        assertTrue(NotificationMode.Live.allows(AlertKind.NeedsYou))
        assertTrue(NotificationMode.Alerts.allows(AlertKind.NeedsYou))
        assertFalse(NotificationMode.Finished.allows(AlertKind.NeedsYou))
    }

    @Test fun quieterModesStopTheForegroundSummaryEvenMidTurn() {
        val active = MonitorState(working = true, push = false, online = true)
        assertTrue(active.shouldStart)
        assertFalse(active.copy(push = true).shouldStart)
        for (mode in listOf(NotificationMode.Alerts, NotificationMode.Finished)) {
            val muted = active.copy(showProgress = mode.showProgress)
            assertFalse(muted.shouldStart)
            assertEquals(0L, muted.remaining(visible = true, backgroundMs = 0))
            assertEquals(0L, muted.remaining(visible = false, backgroundMs = 10))
        }
    }
}
