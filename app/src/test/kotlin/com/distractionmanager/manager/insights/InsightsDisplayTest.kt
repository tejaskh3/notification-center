package com.distractionmanager.manager.insights

import com.distractionmanager.domain.usage.DeviceDailyUsage
import com.distractionmanager.domain.usage.UsageHour
import com.distractionmanager.manager.storage.UsageAppTotals
import com.distractionmanager.manager.storage.UsageHourTotals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.ZoneOffset
import java.time.ZonedDateTime

class InsightsDisplayTest {
    private val now = ZonedDateTime.parse("2026-11-11T10:00:00Z")
    private val date = now.toLocalDate()
    private val hour = UsageHour(date, 9, ZoneOffset.UTC)
    private val hidden = "com.example.hidden"
    private val visible = "com.example.visible"
    private val totals =
        UsageHourTotals(
            coverage = mapOf(hour to Duration.ofHours(1)),
            apps =
                listOf(
                    UsageAppTotals(hour, hidden, Duration.ofMinutes(30), 1),
                    UsageAppTotals(hour, visible, Duration.ofMinutes(15), 1),
                ),
            device = mapOf(date to DeviceDailyUsage(Duration.ofHours(1), Duration.ofHours(1), Duration.ofMinutes(55), 2)),
        )

    @Test
    fun hiddenForegroundIsRemovedFromTodayTrendsAndHeatmap() {
        val filtered = totals.showingApps(setOf(hidden))
        val today = summarizeRecentUsage(filtered, now)
        val range = UsageTrendRange(filtered, now, 7)
        val trends = range.trends()

        assertEquals(Duration.ofMinutes(15), today.foreground)
        assertEquals(listOf(visible), today.topApps.map(AppForeground::packageName))
        assertEquals(
            Duration.ofMinutes(15),
            trends.days
                .first()
                .amount.foreground,
        )
        assertEquals(listOf(visible), trends.apps.map(AppForeground::packageName))
        assertEquals(0.25f, trends.heatmap.getValue(HourOfWeek(date.dayOfWeek, 9)).activityFraction(), 0f)
        assertFalse(range.hasApp(hidden))
    }

    @Test
    fun hidingAllAppsPreservesDeviceMetricsCoverageAndOriginalRows() {
        val filtered = totals.showingApps(setOf(hidden, visible))
        val today = summarizeRecentUsage(filtered, now)
        val trends = UsageTrendRange(filtered, now, 7).trends()
        assertEquals(totals.coverage, filtered.coverage)
        assertEquals(totals.device, filtered.device)
        assertEquals(Duration.ofMinutes(55), today.device?.screenOn)
        assertEquals(2L, today.device?.observedUnlocks)
        assertEquals(Duration.ZERO, today.foreground)
        assertTrue(trends.apps.isEmpty())
        assertEquals(UsageAmount(Duration.ofHours(1), Duration.ZERO), trends.heatmap[HourOfWeek(date.dayOfWeek, 9)])
        assertEquals(2, totals.apps.size)
        assertEquals(totals, totals.showingApps(emptySet()))
    }
}
