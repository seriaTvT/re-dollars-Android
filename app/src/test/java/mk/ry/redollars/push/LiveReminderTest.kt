package mk.ry.redollars.push

import org.junit.Assert.*
import org.junit.Test

class LiveReminderTest {
    @Test fun permissionAndSessionLossDoNotErasePreference() {
        val choice = LiveReminder(12, true)
        assertFalse(choice.canRun(null, true))
        assertFalse(choice.canRun(12, false))
        assertFalse(choice.canRun(33, true))
        assertTrue(choice.canRun(12, true))
        assertTrue(choice.forAccount(12).requested)
    }

    @Test fun explicitStopAndAccountChangesDoNotAutoResume() {
        val choice = LiveReminder(12, true)
        assertFalse(choice.copy(requested = false).canRun(12, true))
        assertFalse(choice.forAccount(33).canRun(33, true))
        assertFalse(choice.forAccount(0).forAccount(12).requested)
        assertFalse(LiveReminder(0, true).canRun(0, true))
    }
}
