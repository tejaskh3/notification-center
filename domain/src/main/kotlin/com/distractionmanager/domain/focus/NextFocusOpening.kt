package com.distractionmanager.domain.focus

import java.time.Instant
import java.time.LocalDate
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
    return focusBoundaries(enabled, now, end, zone).firstOrNull {
        it > now && evaluateFocusGate(enabled, it, zone) == FocusGate.Open
    }
}

/** Returns dates on which no instant permits delivery. A date skipped by the zone is omitted. */
fun closedFocusDates(
    windows: Iterable<FocusWindow>,
    dates: ClosedRange<LocalDate>,
    zone: ZoneId,
): List<LocalDate> {
    if (dates.isEmpty()) return emptyList()
    val enabled = windows.filter(FocusWindow::enabled)
    if (enabled.isEmpty()) return emptyList()
    val start = dates.start.atStartOfDay(zone).toInstant()
    val end =
        dates.endInclusive
            .plusDays(1)
            .atStartOfDay(zone)
            .toInstant()
    val datesWithOpening =
        focusBoundaries(enabled, start, end, zone)
            .filter { evaluateFocusGate(enabled, it, zone) == FocusGate.Open }
            .mapTo(mutableSetOf()) { it.atZone(zone).toLocalDate() }
    return generateSequence(dates.start) { date -> date.takeIf { it < dates.endInclusive }?.plusDays(1) }
        .filter { date ->
            val dayStart = date.atStartOfDay(zone)
            dayStart.toLocalDate() == date &&
                date !in datesWithOpening &&
                evaluateFocusGate(enabled, dayStart.toInstant(), zone) != FocusGate.Open
        }.toList()
}

private fun focusBoundaries(
    enabled: List<FocusWindow>,
    start: Instant,
    end: Instant,
    zone: ZoneId,
): List<Instant> {
    val boundaries = sortedSetOf<Instant>()
    var date = start.atZone(zone).toLocalDate().minusDays(1)
    val endDate = end.atZone(zone).toLocalDate()
    while (date < endDate) {
        for (window in enabled) {
            if (date.dayOfWeek !in window.startDays) continue
            val windowEndDate = if (window.endMinute < window.startMinute) date.plusDays(1) else date
            val startWallTime = date.atTime(LocalTime.ofSecondOfDay(window.startMinute * 60L))
            val endWallTime = windowEndDate.atTime(LocalTime.ofSecondOfDay(window.endMinute * 60L))
            for (boundary in listOf(startWallTime, endWallTime)) {
                zone.rules.getValidOffsets(boundary).mapTo(boundaries, boundary::toInstant)
            }
        }
        date = date.plusDays(1)
    }
    var transition = zone.rules.nextTransition(start)
    while (transition != null && transition.instant < end) {
        boundaries += transition.instant
        transition = zone.rules.nextTransition(transition.instant)
    }

    return boundaries.filter { it >= start && it < end }
}
