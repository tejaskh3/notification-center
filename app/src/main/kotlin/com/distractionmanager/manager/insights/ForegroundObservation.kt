package com.distractionmanager.manager.insights

import com.distractionmanager.manager.storage.UsageHourTotals
import java.time.Duration
import java.time.LocalDate
import java.time.ZonedDateTime

internal data class ForegroundObservation(
    val recentDate: LocalDate,
    val previousDate: LocalDate,
    val change: Duration,
)

/** Compare the last two completed local days using visible-app totals collected in this zone. */
internal fun compareRecentForeground(
    totals: UsageHourTotals,
    now: ZonedDateTime,
): ForegroundObservation? {
    val recentDate = now.toLocalDate().minusDays(1)
    val previousDate = recentDate.minusDays(1)
    val dayLength = expectedCoverage(recentDate, now)
    if (dayLength.isZero || expectedCoverage(previousDate, now) != dayLength) return null

    val coverage =
        totals.coverage.entries
            .groupingBy { it.key.date }
            .fold(Duration.ZERO) { sum, hour -> sum + hour.value }
    if (coverage[recentDate] != dayLength || coverage[previousDate] != dayLength) return null

    val foreground = totals.apps.groupingBy { it.hour.date }.fold(Duration.ZERO) { sum, hour -> sum + hour.foreground }
    val change = foreground.getOrDefault(recentDate, Duration.ZERO) - foreground.getOrDefault(previousDate, Duration.ZERO)
    return if (change.isZero) null else ForegroundObservation(recentDate, previousDate, change)
}
