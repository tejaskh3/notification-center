package com.distractionmanager.manager.insights

import com.distractionmanager.domain.usage.UsageHour
import com.distractionmanager.manager.storage.UsageAppTotals
import com.distractionmanager.manager.storage.UsageHourTotals
import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDate
import java.time.ZonedDateTime

internal const val MONTH_USAGE_DAYS = 30

internal data class UsageAmount(
    val coverage: Duration?,
    val foreground: Duration,
) {
    fun activityFraction(): Float {
        val observed = coverage ?: return 0f
        if (observed.isZero) return 0f
        return (foreground.toMillis().toDouble() / observed.toMillis()).coerceAtMost(1.0).toFloat()
    }
}

internal data class TrendDay(
    val date: LocalDate,
    val amount: UsageAmount,
    val isPartial: Boolean,
)

internal data class HourOfWeek(
    val day: DayOfWeek,
    val hour: Int,
)

internal data class UsageTrends(
    val total: UsageAmount,
    val isPartial: Boolean,
    val days: List<TrendDay>,
    val apps: List<AppForeground>,
    val heatmap: Map<HourOfWeek, UsageAmount>,
)

internal data class AppUsageHour(
    val bucket: UsageHour,
    val amount: UsageAmount,
    val launches: Long,
)

internal class UsageTrendRange(
    totals: UsageHourTotals,
    private val now: ZonedDateTime,
    dayCount: Int,
) {
    private val lastDay = now.toLocalDate()
    private val dates = (0 until dayCount).map { lastDay.minusDays(it.toLong()) }
    private val firstDay = dates.last()
    private val coverage = totals.coverage.filterKeys { it.date in firstDay..lastDay }
    private val apps = totals.apps.filter { it.hour.date in firstDay..lastDay }
    private val coverageByDate = coverage.entries.groupBy { it.key.date }
    private val appsByPackage = apps.groupBy(UsageAppTotals::packageName)

    fun trends(): UsageTrends {
        val rankedApps =
            appsByPackage
                .map { (packageName, hours) -> AppForeground(packageName, hours.foregroundTotal()) }
                .filterNot { it.duration.isZero }
                .sortedWith(compareByDescending(AppForeground::duration).thenBy(AppForeground::packageName))
        val foregroundBySlot = apps.groupBy { HourOfWeek(it.hour.date.dayOfWeek, it.hour.hour) }
        val heatmap =
            coverage.entries.groupBy { HourOfWeek(it.key.date.dayOfWeek, it.key.hour) }.mapValues { (slot, hours) ->
                UsageAmount(
                    hours.fold(Duration.ZERO) { sum, hour -> sum.plus(hour.value) },
                    foregroundBySlot[slot].orEmpty().foregroundTotal(),
                )
            }
        val days = dailyAmounts(apps)
        return UsageTrends(
            total = UsageAmount(coverage.values.sumDurations(), apps.foregroundTotal()),
            isPartial = days.any(TrendDay::isPartial),
            days = days,
            apps = rankedApps,
            heatmap = heatmap,
        )
    }

    fun hasApp(packageName: String): Boolean = packageName in appsByPackage

    fun appDays(packageName: String): List<TrendDay> = dailyAmounts(appsByPackage[packageName].orEmpty())

    fun appHours(
        packageName: String,
        date: LocalDate,
    ): List<AppUsageHour> {
        val appHours = appsByPackage[packageName].orEmpty().filter { it.hour.date == date }.associateBy(UsageAppTotals::hour)
        return coverageByDate[date]
            .orEmpty()
            .sortedBy { (bucket, _) -> bucket.date.atTime(bucket.hour, 0).toInstant(bucket.offset) }
            .map { (bucket, observed) ->
                val app = appHours[bucket]
                AppUsageHour(
                    bucket,
                    UsageAmount(observed, app?.foreground ?: Duration.ZERO),
                    app?.launches ?: 0,
                )
            }
    }

    private fun dailyAmounts(appHours: List<UsageAppTotals>): List<TrendDay> {
        val appHoursByDate = appHours.groupBy { it.hour.date }
        return dates.map { date ->
            val coverage = coverageByDate[date]?.fold(Duration.ZERO) { sum, hour -> sum.plus(hour.value) }
            TrendDay(
                date,
                UsageAmount(coverage, appHoursByDate[date].orEmpty().foregroundTotal()),
                (coverage ?: Duration.ZERO) < expectedCoverage(date, now),
            )
        }
    }
}

private fun Collection<Duration>.sumDurations(): Duration? = if (isEmpty()) null else fold(Duration.ZERO, Duration::plus)

private fun List<UsageAppTotals>.foregroundTotal(): Duration = fold(Duration.ZERO) { sum, hour -> sum.plus(hour.foreground) }
