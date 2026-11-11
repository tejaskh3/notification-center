package com.distractionmanager.domain.share

import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

private const val DAYS_PER_WEEK = 7

data class ShareCardWeek(
    val startInclusive: LocalDate,
    val endExclusive: LocalDate,
)

/** Counts from the local aggregate, already deduplicated and attributed to first-observed dates. */
data class DailyHeldSummary(
    val confirmedByApp: Map<String, Long>,
    val fullyObserved: Boolean,
) {
    init {
        require(confirmedByApp.values.none { it < 0 }) { "Held counts must be nonnegative" }
    }
}

/** Device screen time, without adding together foreground time from concurrent apps. */
data class DailyScreenTime(
    val observedDuration: Duration,
    val fullyObserved: Boolean,
) {
    init {
        require(!observedDuration.isNegative) { "Observed screen time must be nonnegative" }
    }
}

enum class WeeklyCoverage {
    UNAVAILABLE,
    PARTIAL,
    COMPLETE,
}

data class WeeklyScreenTime(
    val observedDuration: Duration?,
    val coverage: WeeklyCoverage,
)

data class ScreenTimeComparison(
    val previousWeek: ShareCardWeek,
    val previousDuration: Duration,
    val change: Duration,
)

/** Local presentation data. Resolve app keys to app labels before rendering a share image. */
data class WeeklyShareCard(
    val week: ShareCardWeek,
    val observedHeldCount: Long?,
    val mostHeldAppKeys: List<String>,
    val notificationCoverage: WeeklyCoverage,
    val screenTime: WeeklyScreenTime,
    val previousScreenTimeCoverage: WeeklyCoverage,
    val screenTimeComparison: ScreenTimeComparison?,
)

fun latestCompletedShareCardWeek(asOfLocalDate: LocalDate): ShareCardWeek {
    val end = asOfLocalDate.with(TemporalAdjusters.previousOrSame(DayOfWeek.SUNDAY))
    return ShareCardWeek(end.minusWeeks(1), end)
}

/**
 * Uses the latest completed Sunday-to-Sunday week in device-local dates. Missing dates mean
 * unavailable observations. A comparison conservatively requires complete coverage of both
 * weeks until a partial-week comparison policy is established.
 */
fun buildWeeklyShareCard(
    asOfLocalDate: LocalDate,
    heldByDate: Map<LocalDate, DailyHeldSummary>,
    screenTimeByDate: Map<LocalDate, DailyScreenTime>,
): WeeklyShareCard {
    val week = latestCompletedShareCardWeek(asOfLocalDate)
    val previousWeek = ShareCardWeek(week.startInclusive.minusWeeks(1), week.startInclusive)
    val heldDays = observedDays(week, heldByDate)

    val heldByApp = mutableMapOf<String, Long>()
    for (day in heldDays) {
        for ((app, count) in day.confirmedByApp) {
            heldByApp[app] = Math.addExact(heldByApp.getOrDefault(app, 0), count)
        }
    }
    val mostHeldCount = heldByApp.values.maxOrNull()
    val mostHeldApps =
        if (mostHeldCount != null && mostHeldCount > 0) {
            heldByApp.filterValues { it == mostHeldCount }.keys.sorted()
        } else {
            emptyList()
        }

    val currentUsage = summarizeScreenTime(week, screenTimeByDate)
    val previousUsage = summarizeScreenTime(previousWeek, screenTimeByDate)
    val comparison =
        if (currentUsage.coverage == WeeklyCoverage.COMPLETE && previousUsage.coverage == WeeklyCoverage.COMPLETE) {
            val current = checkNotNull(currentUsage.observedDuration)
            val previous = checkNotNull(previousUsage.observedDuration)
            ScreenTimeComparison(previousWeek, previous, current - previous)
        } else {
            null
        }

    return WeeklyShareCard(
        week = week,
        observedHeldCount = if (heldDays.isEmpty()) null else heldByApp.values.fold(0L, Math::addExact),
        mostHeldAppKeys = mostHeldApps,
        notificationCoverage = weeklyCoverage(heldDays.size, heldDays.all(DailyHeldSummary::fullyObserved)),
        screenTime = currentUsage,
        previousScreenTimeCoverage = previousUsage.coverage,
        screenTimeComparison = comparison,
    )
}

private fun summarizeScreenTime(
    week: ShareCardWeek,
    byDate: Map<LocalDate, DailyScreenTime>,
): WeeklyScreenTime {
    val days = observedDays(week, byDate)
    return WeeklyScreenTime(
        observedDuration = if (days.isEmpty()) null else days.fold(Duration.ZERO) { total, day -> total + day.observedDuration },
        coverage = weeklyCoverage(days.size, days.all(DailyScreenTime::fullyObserved)),
    )
}

private fun <T> observedDays(
    week: ShareCardWeek,
    byDate: Map<LocalDate, T>,
): List<T> = (0 until DAYS_PER_WEEK).mapNotNull { byDate[week.startInclusive.plusDays(it.toLong())] }

private fun weeklyCoverage(
    observedDays: Int,
    allObservedDaysComplete: Boolean,
): WeeklyCoverage =
    when {
        observedDays == 0 -> WeeklyCoverage.UNAVAILABLE
        observedDays == DAYS_PER_WEEK && allObservedDaysComplete -> WeeklyCoverage.COMPLETE
        else -> WeeklyCoverage.PARTIAL
    }
