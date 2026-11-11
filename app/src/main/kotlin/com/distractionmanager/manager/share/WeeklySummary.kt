package com.distractionmanager.manager.share

import com.distractionmanager.domain.share.DailyScreenTime
import com.distractionmanager.domain.share.WeeklyShareCard
import com.distractionmanager.domain.share.buildWeeklyShareCard
import com.distractionmanager.domain.share.latestCompletedShareCardWeek
import com.distractionmanager.domain.usage.DeviceDailyUsage
import com.distractionmanager.manager.storage.UsageStore
import java.net.URI
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId

internal suspend fun loadWeeklySummary(
    usageStore: UsageStore,
    zone: ZoneId = ZoneId.systemDefault(),
    asOfDate: LocalDate = LocalDate.now(zone),
): WeeklyShareCard {
    val week = latestCompletedShareCardWeek(asOfDate)
    val deviceDays = usageStore.deviceTotals(week.startInclusive.minusWeeks(1), week.endExclusive.minusDays(1), zone)
    return summarizeWeeklyUsage(asOfDate, zone, deviceDays)
}

internal fun summarizeWeeklyUsage(
    asOfDate: LocalDate,
    zone: ZoneId,
    deviceDays: Map<LocalDate, DeviceDailyUsage>,
): WeeklyShareCard {
    val screenTimeByDate =
        buildMap {
            for ((date, day) in deviceDays) {
                if (day.screenStateCoverage.isZero) continue
                val dayLength = Duration.between(date.atStartOfDay(zone), date.plusDays(1).atStartOfDay(zone))
                put(date, DailyScreenTime(day.interactiveTime, fullyObserved = day.screenStateCoverage == dayLength))
            }
        }
    // Current inbox observations supply no independent proof that the app removed a notification.
    return buildWeeklyShareCard(asOfDate, heldByDate = emptyMap(), screenTimeByDate)
}

internal fun officialWeeklyDownloadUrl(configuredValue: String): String? {
    val value = configuredValue.trim()
    if (value.isEmpty()) return null
    val uri =
        try {
            URI.create(value)
        } catch (_: IllegalArgumentException) {
            return null
        }
    return value.takeIf { uri.scheme.equals("https", ignoreCase = true) && uri.host != null && uri.userInfo == null }
}
