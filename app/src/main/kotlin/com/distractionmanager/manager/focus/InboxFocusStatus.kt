package com.distractionmanager.manager.focus

import com.distractionmanager.domain.focus.FocusGate
import com.distractionmanager.domain.focus.FocusWindowKind
import com.distractionmanager.domain.focus.evaluateFocusGate
import com.distractionmanager.domain.focus.nextFocusOpening
import com.distractionmanager.manager.storage.FocusSource
import com.distractionmanager.manager.storage.ScheduledFocusWindow
import java.time.Instant
import java.time.ZoneId

internal data class InboxFocusStatus(
    val source: FocusSource,
    val gate: FocusGate,
    val activeWindows: List<ScheduledFocusWindow>,
    val nextOpening: Instant?,
)

internal fun inboxFocusStatus(
    schedules: List<ScheduledFocusWindow>,
    now: Instant,
    zone: ZoneId,
): List<InboxFocusStatus> {
    val schedulesBySource = mutableMapOf<FocusSource, MutableList<ScheduledFocusWindow>>()
    for (schedule in schedules) {
        if (!schedule.window.enabled) continue
        for (source in schedule.sources) schedulesBySource.getOrPut(source, ::mutableListOf).add(schedule)
    }
    return schedulesBySource.map { (source, scopedSchedules) ->
        val windows = scopedSchedules.map(ScheduledFocusWindow::window)
        val gate = evaluateFocusGate(windows, now, zone)
        val active =
            scopedSchedules.filter { schedule ->
                val window = schedule.window
                val windowGate = evaluateFocusGate(listOf(window), now, zone)
                when (window.kind) {
                    FocusWindowKind.HOLD -> windowGate is FocusGate.HoldWindow
                    FocusWindowKind.DELIVERY -> windowGate == FocusGate.Open
                }
            }
        InboxFocusStatus(
            source = source,
            gate = gate,
            activeWindows = active,
            nextOpening = if (gate == FocusGate.Open) null else nextFocusOpening(windows, now, zone),
        )
    }
}
