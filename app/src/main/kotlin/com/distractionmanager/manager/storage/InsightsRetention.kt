package com.distractionmanager.manager.storage

import androidx.room.withTransaction
import java.time.Instant
import java.time.ZoneOffset

internal suspend fun ManagerDatabase.pruneInsightsHistory(now: Instant) {
    // Keep the boundary calendar day across time-zone changes. A usage window can contain
    // that day as early as midnight UTC+14, while today's date can be as late as UTC-12.
    val oldestDay = now.atOffset(ZoneOffset.ofHours(-12)).toLocalDate().minusMonths(12)
    val cutoff = oldestDay.atStartOfDay().toInstant(ZoneOffset.ofHours(14))
    withTransaction {
        usageDao().pruneWindows(cutoff.toEpochMilli())
        notificationCountDao().pruneCounts(oldestDay.toEpochDay())
    }
}
