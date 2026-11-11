package com.distractionmanager.domain.usage

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit

data class UsageInterval(
    val start: Instant,
    val endExclusive: Instant,
) {
    init {
        require(start < endExclusive) { "Usage intervals must be nonempty and ordered" }
    }
}

/** Foreground time established by the collector, with unverified sessions closed at gaps. */
data class ForegroundSpan(
    val packageName: String,
    val interval: UsageInterval,
)

data class UsageHour(
    val date: LocalDate,
    val hour: Int,
    val offset: ZoneOffset,
)

data class ForegroundUsage(
    val coverageByHour: Map<UsageHour, Duration>,
    val foregroundByPackage: Map<String, Map<UsageHour, Duration>>,
)

/**
 * Aggregates one known local-zone segment. Coverage must come from the collector, including
 * known idle periods. An absent coverage bucket means unknown. Recomputing the same window
 * produces replacement totals, which callers can persist without adding replayed time.
 */
fun aggregateForegroundUsage(
    window: UsageInterval,
    knownCoverage: Iterable<UsageInterval>,
    foregroundSpans: Iterable<ForegroundSpan>,
    zone: ZoneId,
): ForegroundUsage {
    val covered = mergeUsageIntervals(knownCoverage.mapNotNull { intersect(it, window) })
    val coverageByHour = hourlyDurations(covered, zone)
    if (covered.isEmpty()) return ForegroundUsage(coverageByHour, emptyMap())

    val foregroundByPackage =
        buildMap {
            for ((packageName, intervals) in foregroundSpans.groupBy(ForegroundSpan::packageName, ForegroundSpan::interval)) {
                val coveredForeground = intersectIntervals(mergeUsageIntervals(intervals), covered)
                if (coveredForeground.isNotEmpty()) put(packageName, hourlyDurations(coveredForeground, zone))
            }
        }
    return ForegroundUsage(coverageByHour, foregroundByPackage)
}

private fun intersect(
    first: UsageInterval,
    second: UsageInterval,
): UsageInterval? {
    val start = maxOf(first.start, second.start)
    val end = minOf(first.endExclusive, second.endExclusive)
    return if (start < end) UsageInterval(start, end) else null
}

internal fun mergeUsageIntervals(intervals: List<UsageInterval>): List<UsageInterval> =
    buildList {
        for (interval in intervals.sortedBy(UsageInterval::start)) {
            val previous = lastOrNull()
            if (previous != null && interval.start <= previous.endExclusive) {
                this[lastIndex] = UsageInterval(previous.start, maxOf(previous.endExclusive, interval.endExclusive))
            } else {
                add(interval)
            }
        }
    }

// Both inputs are ordered, disjoint, and coalesced.
private fun intersectIntervals(
    foreground: List<UsageInterval>,
    coverage: List<UsageInterval>,
): List<UsageInterval> =
    buildList {
        var foregroundIndex = 0
        var coverageIndex = 0
        while (foregroundIndex < foreground.size && coverageIndex < coverage.size) {
            val span = foreground[foregroundIndex]
            val covered = coverage[coverageIndex]
            intersect(span, covered)?.let(::add)
            if (span.endExclusive <= covered.endExclusive) {
                foregroundIndex++
            } else {
                coverageIndex++
            }
        }
    }

internal fun hourlyDurations(
    intervals: List<UsageInterval>,
    zone: ZoneId,
): Map<UsageHour, Duration> =
    buildMap {
        val rules = zone.rules
        for (interval in intervals) {
            var cursor = interval.start
            while (cursor < interval.endExclusive) {
                val local = cursor.atZone(zone)
                val hour = UsageHour(local.toLocalDate(), local.hour, local.offset)
                val nextHour =
                    local
                        .toLocalDateTime()
                        .truncatedTo(ChronoUnit.HOURS)
                        .plusHours(1)
                        .toInstant(local.offset)
                // A transition can split an hour, including a repeated half hour.
                val transition = rules.nextTransition(cursor)?.instant ?: interval.endExclusive
                val end = minOf(interval.endExclusive, nextHour, transition)
                val duration = Duration.between(cursor, end)
                put(hour, getOrDefault(hour, Duration.ZERO) + duration)
                cursor = end
            }
        }
    }
