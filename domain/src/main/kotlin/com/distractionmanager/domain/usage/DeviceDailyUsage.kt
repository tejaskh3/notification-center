package com.distractionmanager.domain.usage

import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId

data class DeviceDailyUsage(
    val eventCoverage: Duration,
    val screenStateCoverage: Duration,
    val interactiveTime: Duration,
    val observedUnlocks: Long,
)

/** Converts one verified event window into local-day aggregates without retaining raw events. */
fun aggregateDeviceUsageDays(
    window: UsageInterval,
    sessions: DeviceUsageSessions,
    zone: ZoneId,
): Map<LocalDate, DeviceDailyUsage> {
    require(sessions.checkpoint.coveredUntil == window.endExclusive)
    val knownScreen = sessions.screenStateCoverage
    require(knownScreen == null || window.contains(knownScreen))
    require(sessions.interactiveSpans.all { knownScreen?.contains(it) == true })
    require(sessions.observedUnlocks.all { it >= window.start && it < window.endExclusive })

    val eventsByDay = dailyDurations(listOf(window), zone)
    val knownScreenByDay = dailyDurations(listOfNotNull(knownScreen), zone)
    val interactiveByDay = dailyDurations(mergeUsageIntervals(sessions.interactiveSpans), zone)
    val unlocksByDay = sessions.observedUnlocks.groupingBy { it.atZone(zone).toLocalDate() }.eachCount()
    return eventsByDay.mapValues { (date, eventCoverage) ->
        DeviceDailyUsage(
            eventCoverage,
            knownScreenByDay[date] ?: Duration.ZERO,
            interactiveByDay[date] ?: Duration.ZERO,
            unlocksByDay[date]?.toLong() ?: 0L,
        )
    }
}

private fun UsageInterval.contains(other: UsageInterval): Boolean = start <= other.start && other.endExclusive <= endExclusive

private fun dailyDurations(
    intervals: List<UsageInterval>,
    zone: ZoneId,
): Map<LocalDate, Duration> =
    hourlyDurations(intervals, zone).entries.groupingBy { it.key.date }.fold(Duration.ZERO) { total, entry -> total + entry.value }
