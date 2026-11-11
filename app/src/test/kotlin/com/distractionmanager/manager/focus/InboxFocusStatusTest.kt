package com.distractionmanager.manager.focus

import com.distractionmanager.domain.focus.FocusGate
import com.distractionmanager.domain.focus.FocusWindow
import com.distractionmanager.domain.focus.FocusWindowKind
import com.distractionmanager.manager.storage.FocusSource
import com.distractionmanager.manager.storage.ScheduledFocusWindow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneOffset

class InboxFocusStatusTest {
    private val personal = FocusSource("example.synthetic", 0)
    private val work = personal.copy(profileId = 1)
    private val other = FocusSource("example.disabled", 0)
    private val now = Instant.parse("2026-11-10T01:00:00Z")

    @Test
    fun showsActiveWindowsAndEffectiveOpeningForOnlyTheSelectedProfile() {
        val overnight = schedule(1, FocusWindowKind.HOLD, DayOfWeek.MONDAY, 22 * 60, 3 * 60, personal)
        val delivery = schedule(2, FocusWindowKind.DELIVERY, DayOfWeek.TUESDAY, 60, 4 * 60, personal, work)
        val disabled =
            schedule(3, FocusWindowKind.HOLD, DayOfWeek.TUESDAY, 0, 60, other).let { it.copy(window = it.window.copy(enabled = false)) }
        val status = inboxFocusStatus(listOf(overnight, delivery, disabled), now, ZoneOffset.UTC).associateBy { it.source }

        assertEquals(setOf(personal, work), status.keys)
        assertEquals(FocusGate.HoldWindow(1), status.getValue(personal).gate)
        assertEquals(listOf(overnight, delivery), status.getValue(personal).activeWindows)
        assertEquals(Instant.parse("2026-11-10T03:00:00Z"), status.getValue(personal).nextOpening)
        assertEquals(FocusGate.Open, status.getValue(work).gate)
        assertEquals(listOf(delivery), status.getValue(work).activeWindows)
        assertNull(status.getValue(work).nextOpening)
    }

    @Test
    fun closedDeliveryDayShowsNextOpeningWithoutAnActiveWindow() {
        val schedule = schedule(1, FocusWindowKind.DELIVERY, DayOfWeek.WEDNESDAY, 8 * 60, 9 * 60, personal)
        val status = inboxFocusStatus(listOf(schedule), now, ZoneOffset.UTC).single()

        assertEquals(FocusGate.OutsideDeliveryWindows, status.gate)
        assertEquals(emptyList<ScheduledFocusWindow>(), status.activeWindows)
        assertEquals(Instant.parse("2026-11-11T08:00:00Z"), status.nextOpening)
    }

    private fun schedule(
        id: Long,
        kind: FocusWindowKind,
        day: DayOfWeek,
        start: Int,
        end: Int,
        vararg sources: FocusSource,
    ) = ScheduledFocusWindow(FocusWindow(id, kind, setOf(day), start, end), sources.toSet())
}
