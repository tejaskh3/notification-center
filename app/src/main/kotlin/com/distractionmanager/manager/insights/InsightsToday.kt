package com.distractionmanager.manager.insights

import com.distractionmanager.manager.storage.UsageHourTotals
import java.time.Duration
import java.time.LocalDate
import java.time.ZonedDateTime

internal const val RECENT_USAGE_DAYS = 7

internal data class InsightsToday(
    val today: UsageDay,
    val foreground: Duration,
    val device: TodayDeviceUsage?,
    val topApps: List<AppForeground>,
    val recentDays: List<UsageDay>,
)

internal data class TodayDeviceUsage(
    val screenOn: Duration?,
    val screenPartial: Boolean,
    val observedUnlocks: Long?,
    val unlocksPartial: Boolean,
)

internal data class UsageDay(
    val date: LocalDate,
    val coverage: Duration?,
    val isPartial: Boolean,
)

internal data class AppForeground(
    val packageName: String,
    val duration: Duration,
)

internal fun summarizeRecentUsage(
    totals: UsageHourTotals,
    now: ZonedDateTime,
): InsightsToday {
    val today = now.toLocalDate()
    val coverageByDay = totals.coverage.entries.groupBy { it.key.date }
    val todayApps = totals.apps.filter { it.hour.date == today }
    val days =
        (0 until RECENT_USAGE_DAYS).map { offset ->
            val date = today.minusDays(offset.toLong())
            val coverage = coverageByDay[date]?.fold(Duration.ZERO) { sum, entry -> sum.plus(entry.value) }
            UsageDay(
                date,
                coverage,
                coverage != null && coverage < expectedCoverage(date, now),
            )
        }
    val topApps =
        todayApps
            .groupBy { it.packageName }
            .mapNotNull { (packageName, hours) ->
                val duration = hours.fold(Duration.ZERO) { sum, hour -> sum.plus(hour.foreground) }
                AppForeground(packageName, duration).takeUnless { duration.isZero }
            }.sortedWith(compareByDescending(AppForeground::duration).thenBy(AppForeground::packageName))
            .take(5)
    val foreground = todayApps.fold(Duration.ZERO) { sum, entry -> sum.plus(entry.foreground) }
    val elapsed = expectedCoverage(today, now)
    val device =
        totals.device[today]?.let { day ->
            TodayDeviceUsage(
                screenOn = day.interactiveTime.takeUnless { day.screenStateCoverage.isZero },
                screenPartial = day.screenStateCoverage < elapsed,
                observedUnlocks = day.observedUnlocks.takeUnless { day.eventCoverage.isZero },
                unlocksPartial = day.eventCoverage < elapsed,
            )
        }
    return InsightsToday(days.first(), foreground, device, topApps, days.drop(1))
}

internal fun expectedCoverage(
    date: LocalDate,
    now: ZonedDateTime,
): Duration {
    val end = if (date == now.toLocalDate()) now else date.plusDays(1).atStartOfDay(now.zone)
    return Duration.between(date.atStartOfDay(now.zone), end)
}
