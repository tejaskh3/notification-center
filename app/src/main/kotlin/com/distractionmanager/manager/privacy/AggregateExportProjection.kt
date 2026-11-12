package com.distractionmanager.manager.privacy

import com.distractionmanager.manager.storage.DailyNotificationCountRecord
import com.distractionmanager.manager.storage.UsageHourTotals
import java.time.LocalDate

internal fun projectAggregateExportDays(
    usage: UsageHourTotals,
    notificationRows: List<DailyNotificationCountRecord>,
    lastCountInterruption: LocalDate? = null,
): Map<LocalDate, DailyAggregate> {
    val usageDates = usage.coverage.keys.mapTo(mutableSetOf()) { it.date } + usage.device.keys
    val notificationsByDate = notificationRows.filter { it.observed > 0 }.groupBy { LocalDate.ofEpochDay(it.localEpochDay) }
    val foregroundByDate = usage.apps.groupBy { it.hour.date }

    return (usageDates + notificationsByDate.keys).associateWith { date ->
        val dayNotifications = notificationsByDate[date]
        val notificationsByPackage = dayNotifications.orEmpty().groupBy(DailyNotificationCountRecord::sourcePackage)
        val foregroundByPackage =
            foregroundByDate[date].orEmpty().groupBy { it.packageName }.mapValues { (_, hours) ->
                hours.sumOf { it.foreground.toMillis() }
            }
        val packages =
            (foregroundByPackage.keys + notificationsByPackage.keys).associateWith { packageName ->
                AppDailyAggregate(foregroundByPackage[packageName], notificationsByPackage[packageName]?.exportTotals())
            }
        val device = usage.device[date]

        DailyAggregate(
            notificationCoverage = if (dayNotifications == null) AggregateCoverage.UNAVAILABLE else AggregateCoverage.PARTIAL,
            usageCoverage = if (date in usageDates) AggregateCoverage.PARTIAL else AggregateCoverage.UNAVAILABLE,
            notifications = dayNotifications?.exportTotals(),
            screenOnMillis = device?.takeUnless { it.screenStateCoverage.isZero }?.interactiveTime?.toMillis(),
            unlockProxyCount = device?.takeUnless { it.eventCoverage.isZero }?.observedUnlocks,
            byPackage = packages,
            notificationCountingInterrupted = date == lastCountInterruption,
        )
    }
}

private fun List<DailyNotificationCountRecord>.exportTotals(): NotificationTotals =
    NotificationTotals(
        observed = sumOf(DailyNotificationCountRecord::observed),
        confirmedHeld = sumOf(DailyNotificationCountRecord::confirmedHeld).takeIf { it > 0 },
        leftToAndroid = sumOf(DailyNotificationCountRecord::leftToAndroid).takeIf { it > 0 },
    )
