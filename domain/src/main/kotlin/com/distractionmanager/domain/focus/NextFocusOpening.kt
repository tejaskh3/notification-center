package com.distractionmanager.domain.focus

import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId

/**
 * Returns the first opening after [now] if delivery is currently closed. Both occurrences of an
 * ambiguous boundary and the offset change itself can open delivery. Check two weekly cycles so a
 * single skipped occurrence during a zone transition does not hide the following opening.
 */
fun nextFocusOpening(
    windows: Iterable<FocusWindow>,
    now: Instant,
    zone: ZoneId,
): Instant? {
    val enabled = windows.filter(FocusWindow::enabled)
    if (evaluateFocusGate(enabled, now, zone) == FocusGate.Open) return null

    val today = now.atZone(zone).toLocalDate()
    val end = today.plusDays(15).atStartOfDay(zone).toInstant()
    val boundaries = sortedSetOf<Instant>()
    for (dayOffset in -1L..14L) {
        val date = today.plusDays(dayOffset)
        for (window in enabled) {
            if (date.dayOfWeek !in window.startDays) continue
            val endDate = if (window.endMinute < window.startMinute) date.plusDays(1) else date
            val startWallTime = date.atTime(LocalTime.ofSecondOfDay(window.startMinute * 60L))
            val endWallTime = endDate.atTime(LocalTime.ofSecondOfDay(window.endMinute * 60L))
            for (boundary in listOf(startWallTime, endWallTime)) {
                zone.rules.getValidOffsets(boundary).mapTo(boundaries, boundary::toInstant)
            }
        }
    }
    var transition = zone.rules.nextTransition(now)
    while (transition != null && transition.instant < end) {
        boundaries += transition.instant
        transition = zone.rules.nextTransition(transition.instant)
    }

    return boundaries.firstOrNull { it > now && it < end && evaluateFocusGate(enabled, it, zone) == FocusGate.Open }
}
