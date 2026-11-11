package com.distractionmanager.manager.privacy

import com.distractionmanager.domain.usage.DeviceDailyUsage
import com.distractionmanager.domain.usage.UsageHour
import com.distractionmanager.manager.storage.DailyNotificationCountRecord
import com.distractionmanager.manager.storage.UsageAppTotals
import com.distractionmanager.manager.storage.UsageHourTotals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneOffset

class AggregateExportProjectionTest {
    private val date = LocalDate.of(2026, 11, 11)
    private val app = "com.example.synthetic"
    private val other = "com.example.other"
    private val noUsage = UsageHourTotals(emptyMap(), emptyList())

    @Test
    fun notificationOnlyDayCombinesProfilesWithoutInventingOutcomesOrUsage() {
        val day = projectAggregateExportDays(noUsage, listOf(count(app, 0, 4), count(app, 10, 2), count(other, 0, 1))).getValue(date)

        assertEquals(AggregateCoverage.PARTIAL, day.notificationCoverage)
        assertEquals(AggregateCoverage.UNAVAILABLE, day.usageCoverage)
        assertEquals(NotificationTotals(7, null, null), day.notifications)
        assertEquals(AppDailyAggregate(null, NotificationTotals(6, null, null)), day.byPackage[app])
        assertEquals(AppDailyAggregate(null, NotificationTotals(1, null, null)), day.byPackage[other])
        assertNull(day.screenOnMillis)
        assertNull(day.unlockProxyCount)
    }

    @Test
    fun mergesObservedOutcomesWithIndependentUsageAndIncludesBothPackageSets() {
        val hour = UsageHour(date, 8, ZoneOffset.UTC)
        val coverage = Duration.ofMinutes(15)
        val usage =
            UsageHourTotals(
                mapOf(hour to coverage),
                listOf(UsageAppTotals(hour, app, Duration.ofMinutes(5), 1)),
                mapOf(date to DeviceDailyUsage(coverage, coverage, Duration.ofMinutes(2), 3)),
            )
        val day =
            projectAggregateExportDays(
                usage,
                listOf(count(app, 0, 4, left = 1), count(app, 10, 2), count(other, 0, 1, held = 1)),
            ).getValue(date)

        assertEquals(NotificationTotals(7, 1, 1), day.notifications)
        assertEquals(AppDailyAggregate(300_000, NotificationTotals(6, null, 1)), day.byPackage[app])
        assertEquals(AppDailyAggregate(null, NotificationTotals(1, 1, null)), day.byPackage[other])
        assertEquals(120_000L, day.screenOnMillis)
        assertEquals(3L, day.unlockProxyCount)
    }

    @Test
    fun zeroRowsDoNotCreateCoverage() {
        assertEquals(emptyMap<LocalDate, DailyAggregate>(), projectAggregateExportDays(noUsage, listOf(count(app, 0, 0))))
    }

    private fun count(
        packageName: String,
        profile: Long,
        observed: Long,
        held: Long = 0,
        left: Long = 0,
    ): DailyNotificationCountRecord = DailyNotificationCountRecord(packageName, profile, date.toEpochDay(), observed, left, held)
}
