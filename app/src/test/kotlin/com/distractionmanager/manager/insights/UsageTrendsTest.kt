package com.distractionmanager.manager.insights

import com.distractionmanager.domain.usage.UsageHour
import com.distractionmanager.manager.storage.UsageAppTotals
import com.distractionmanager.manager.storage.UsageHourTotals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.ZoneOffset
import java.time.ZonedDateTime

class UsageTrendsTest {
    private val now = ZonedDateTime.parse("2026-11-09T12:00:00-05:00[America/New_York]")
    private val today = now.toLocalDate()
    private val packageName = "com.example.synthetic"

    @Test
    fun rollingWeekAndMonthKeepMissingDaysDistinctFromIdleDays() {
        val knownIdle = UsageHour(today.minusDays(1), 12, now.offset)
        val old = UsageHour(today.minusDays(7), 8, now.offset)
        val outsideMonth = UsageHour(today.minusDays(30), 8, now.offset)
        val totals =
            UsageHourTotals(
                mapOf(knownIdle to Duration.ofHours(1), old to Duration.ofHours(1), outsideMonth to Duration.ofHours(1)),
                listOf(
                    UsageAppTotals(old, packageName, Duration.ofMinutes(15), 1),
                    UsageAppTotals(outsideMonth, "com.example.outside", Duration.ofMinutes(20), 1),
                ),
            )
        val week = UsageTrendRange(totals, now, 7).trends()
        val month = UsageTrendRange(totals, now, 30).trends()

        assertEquals(7, week.days.size)
        assertEquals(30, month.days.size)
        assertEquals(today.minusDays(29), month.days.last().date)
        assertNull(week.days[0].amount.coverage)
        assertEquals(UsageAmount(Duration.ofHours(1), Duration.ZERO), week.days[1].amount)
        assertTrue(week.isPartial)
        assertTrue(week.apps.isEmpty())
        assertEquals(listOf(AppForeground(packageName, Duration.ofMinutes(15))), month.apps)
    }

    @Test
    fun heatmapNormalizesActivityByObservedTimeAndKeepsUnknownHoursAbsent() {
        val firstMonday = UsageHour(today.minusDays(7), 8, now.offset)
        val thisMonday = UsageHour(today, 8, now.offset)
        val idle = UsageHour(today, 9, now.offset)
        val totals =
            UsageHourTotals(
                mapOf(firstMonday to Duration.ofMinutes(45), thisMonday to Duration.ofMinutes(15), idle to Duration.ofHours(1)),
                listOf(
                    UsageAppTotals(firstMonday, packageName, Duration.ofMinutes(15), 1),
                    UsageAppTotals(thisMonday, packageName, Duration.ofMinutes(15), 1),
                ),
            )
        val heatmap = UsageTrendRange(totals, now, 30).trends().heatmap
        val monday = today.dayOfWeek
        assertEquals(UsageAmount(Duration.ofHours(1), Duration.ofMinutes(30)), heatmap[HourOfWeek(monday, 8)])
        assertEquals(0.5f, heatmap.getValue(HourOfWeek(monday, 8)).activityFraction(), 0f)
        assertEquals(0f, heatmap.getValue(HourOfWeek(monday, 9)).activityFraction(), 0f)
        assertFalse(heatmap.containsKey(HourOfWeek(monday, 10)))
    }

    @Test
    fun appHourDetailPreservesRepeatedLocalHourAndScopesLaunchesToSelectedApp() {
        val fallBack = today.minusDays(8)
        val first = UsageHour(fallBack, 1, ZoneOffset.ofHours(-4))
        val second = UsageHour(fallBack, 1, ZoneOffset.ofHours(-5))
        val totals =
            UsageHourTotals(
                mapOf(second to Duration.ofHours(1), first to Duration.ofHours(1)),
                listOf(
                    UsageAppTotals(first, packageName, Duration.ofMinutes(20), 2),
                    UsageAppTotals(second, "com.example.other", Duration.ofMinutes(5), 1),
                ),
            )
        val range = UsageTrendRange(totals, now, 30)
        assertEquals(
            listOf(
                AppUsageHour(first, UsageAmount(Duration.ofHours(1), Duration.ofMinutes(20)), 2),
                AppUsageHour(second, UsageAmount(Duration.ofHours(1), Duration.ZERO), 0),
            ),
            range.appHours(packageName, fallBack),
        )
        val day = range.appDays(packageName).first { it.date == fallBack }
        assertEquals(UsageAmount(Duration.ofHours(2), Duration.ofMinutes(20)), day.amount)
        assertTrue(day.isPartial)
        assertTrue(range.appHours(packageName, fallBack.minusDays(1)).isEmpty())
    }

    @Test
    fun overlappingForegroundCanExceedCoverageWithoutOverflowingCellIntensity() {
        val hour = UsageHour(today, 9, now.offset)
        val totals =
            UsageHourTotals(
                mapOf(hour to Duration.ofHours(1)),
                listOf(
                    UsageAppTotals(hour, packageName, Duration.ofHours(1), 1),
                    UsageAppTotals(hour, "com.example.other", Duration.ofMinutes(30), 1),
                ),
            )
        val cell = UsageTrendRange(totals, now, 7).trends().heatmap.getValue(HourOfWeek(today.dayOfWeek, 9))
        assertEquals(Duration.ofMinutes(90), cell.foreground)
        assertEquals(1f, cell.activityFraction(), 0f)
    }
}
