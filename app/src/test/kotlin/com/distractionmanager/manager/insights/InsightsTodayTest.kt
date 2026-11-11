package com.distractionmanager.manager.insights

import com.distractionmanager.domain.usage.DeviceDailyUsage
import com.distractionmanager.domain.usage.UsageHour
import com.distractionmanager.manager.storage.UsageAppTotals
import com.distractionmanager.manager.storage.UsageHourTotals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.ZonedDateTime

class InsightsTodayTest {
    private val now = ZonedDateTime.parse("2026-11-02T02:30:00-05:00[America/New_York]")
    private val today = now.toLocalDate()
    private val todayHour = UsageHour(today, 0, now.offset)

    @Test
    fun distinguishesMissingCoverageFromObservedZeroForeground() {
        val missing = summarizeRecentUsage(UsageHourTotals(emptyMap(), emptyList()), now)
        assertNull(missing.today.coverage)

        val observed = summarizeRecentUsage(UsageHourTotals(mapOf(todayHour to Duration.ofMinutes(15)), emptyList()), now)
        assertEquals(Duration.ZERO, observed.foreground)
        assertTrue(observed.today.isPartial)
        assertEquals(Duration.ofMinutes(15), observed.today.coverage)
        assertNull(observed.recentDays.first().coverage)
        assertEquals((1L..6L).map(today::minusDays), observed.recentDays.map(UsageDay::date))
    }

    @Test
    fun screenTimeAndUnlocksUseTheirOwnCoverage() {
        val deviceDay = DeviceDailyUsage(Duration.ofMinutes(150), Duration.ofMinutes(20), Duration.ZERO, 0)
        val totals = UsageHourTotals(emptyMap(), emptyList(), mapOf(today to deviceDay))
        val metrics = summarizeRecentUsage(totals, now).device

        assertEquals(TodayDeviceUsage(Duration.ZERO, true, 0, false), metrics)
        val noScreenSignal = totals.copy(device = mapOf(today to deviceDay.copy(screenStateCoverage = Duration.ZERO)))
        assertEquals(TodayDeviceUsage(null, true, 0, false), summarizeRecentUsage(noScreenSignal, now).device)
    }

    @Test
    fun existingForegroundCoverageDoesNotSupplyDeviceMetrics() {
        val totals = UsageHourTotals(mapOf(todayHour to Duration.ofMinutes(15)), emptyList())
        assertNull(summarizeRecentUsage(totals, now).device)
    }

    @Test
    fun sumsRepeatedHoursAndUsesTheLongerFallBackDay() {
        val yesterday = today.minusDays(1)
        val dayStart = yesterday.atStartOfDay(now.zone)
        val full =
            (0L..24L).associate { elapsedHour ->
                val local = dayStart.plusHours(elapsedHour)
                UsageHour(yesterday, local.hour, local.offset) to Duration.ofHours(1)
            }
        val partialCoverage = full - UsageHour(yesterday, 0, dayStart.offset)
        val partial = summarizeRecentUsage(UsageHourTotals(partialCoverage, emptyList()), now).recentDays.first()
        assertEquals(Duration.ofHours(24), partial.coverage)
        assertTrue(partial.isPartial)

        assertFalse(summarizeRecentUsage(UsageHourTotals(full, emptyList()), now).recentDays.first().isPartial)
    }

    @Test
    fun topAppsCombineTodayHoursAndIgnoreHistoricalUsage() {
        val anotherTodayHour = todayHour.copy(hour = 1)
        val yesterday = todayHour.copy(date = today.minusDays(1))
        val apps =
            listOf(
                UsageAppTotals(todayHour, "com.example.beta", Duration.ofMinutes(9), 1),
                UsageAppTotals(todayHour, "com.example.alpha", Duration.ofMinutes(4), 1),
                UsageAppTotals(anotherTodayHour, "com.example.alpha", Duration.ofMinutes(5), 0),
                UsageAppTotals(yesterday, "com.example.history", Duration.ofHours(1), 1),
            )
        val coverage = mapOf(todayHour to Duration.ofMinutes(10), anotherTodayHour to Duration.ofMinutes(5))
        val summary = summarizeRecentUsage(UsageHourTotals(coverage, apps), now)
        assertEquals(Duration.ofMinutes(18), summary.foreground)
        assertEquals(listOf("com.example.alpha", "com.example.beta"), summary.topApps.map(AppForeground::packageName))
        assertTrue(summary.topApps.all { it.duration == Duration.ofMinutes(9) })
    }
}
