package com.distractionmanager.manager.share

import com.distractionmanager.domain.share.DailyHeldSummary
import com.distractionmanager.domain.share.DailyScreenTime
import com.distractionmanager.domain.share.WeeklyShareCard
import com.distractionmanager.domain.share.buildWeeklyShareCard
import com.distractionmanager.domain.share.latestCompletedShareCardWeek
import com.distractionmanager.domain.usage.DeviceDailyUsage
import com.distractionmanager.manager.storage.DailyNotificationCountRecord
import com.distractionmanager.manager.storage.NotificationCountStore
import com.distractionmanager.manager.storage.UsageStore
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId

internal suspend fun loadWeeklySummary(
    usageStore: UsageStore,
    notificationCounts: NotificationCountStore,
    zone: ZoneId = ZoneId.systemDefault(),
    asOfDate: LocalDate = LocalDate.now(zone),
): WeeklyShareCard {
    val week = latestCompletedShareCardWeek(asOfDate)
    val deviceDays = usageStore.deviceTotals(week.startInclusive.minusWeeks(1), week.endExclusive.minusDays(1), zone)
    val counts = notificationCounts.snapshot(week.startInclusive, week.endExclusive).rows
    return summarizeWeeklyUsage(asOfDate, zone, deviceDays, summarizeConfirmedHolds(counts))
}

internal fun summarizeWeeklyUsage(
    asOfDate: LocalDate,
    zone: ZoneId,
    deviceDays: Map<LocalDate, DeviceDailyUsage>,
    heldByDate: Map<LocalDate, DailyHeldSummary> = emptyMap(),
): WeeklyShareCard {
    val screenTimeByDate =
        buildMap {
            for ((date, day) in deviceDays) {
                if (day.screenStateCoverage.isZero) continue
                val dayLength = Duration.between(date.atStartOfDay(zone), date.plusDays(1).atStartOfDay(zone))
                put(date, DailyScreenTime(day.interactiveTime, fullyObserved = day.screenStateCoverage == dayLength))
            }
        }
    return buildWeeklyShareCard(asOfDate, heldByDate, screenTimeByDate)
}

private fun summarizeConfirmedHolds(rows: List<DailyNotificationCountRecord>): Map<LocalDate, DailyHeldSummary> =
    rows
        .filter { it.confirmedHeld > 0 }
        .groupBy { LocalDate.ofEpochDay(it.localEpochDay) }
        .mapValues { (_, day) ->
            val byApp =
                day.groupingBy(DailyNotificationCountRecord::sourcePackage).fold(0L) { count, row ->
                    Math.addExact(count, row.confirmedHeld)
                }
            // Positive confirmed counts do not establish uninterrupted notification coverage.
            DailyHeldSummary(byApp, fullyObserved = false)
        }
