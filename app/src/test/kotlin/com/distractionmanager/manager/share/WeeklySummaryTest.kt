package com.distractionmanager.manager.share

import com.distractionmanager.domain.share.WeeklyCoverage
import com.distractionmanager.domain.usage.DeviceDailyUsage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId

class WeeklySummaryTest {
    private val zone = ZoneId.of("America/New_York")
    private val sunday = LocalDate.of(2026, 11, 15)

    @Test
    fun missingScreenSignalsAndConfirmedHoldsStayUnavailable() {
        val record = DeviceDailyUsage(Duration.ofHours(2), Duration.ZERO, Duration.ZERO, 0)
        val card = summarizeWeeklyUsage(sunday, zone, mapOf(sunday.minusDays(1) to record))

        assertEquals(sunday.minusWeeks(1), card.week.startInclusive)
        assertEquals(sunday, card.week.endExclusive)
        assertEquals(WeeklyCoverage.UNAVAILABLE, card.screenTime.coverage)
        assertNull(card.screenTime.observedDuration)
        assertNull(card.observedHeldCount)
        assertEquals(WeeklyCoverage.UNAVAILABLE, card.notificationCoverage)
    }

    @Test
    fun partialCoverageDisplaysObservedZeroWithoutComparingWeeks() {
        val observed = DeviceDailyUsage(Duration.ofHours(2), Duration.ofHours(1), Duration.ZERO, 0)
        val card = summarizeWeeklyUsage(sunday, zone, mapOf(sunday.minusDays(1) to observed))

        assertEquals(WeeklyCoverage.PARTIAL, card.screenTime.coverage)
        assertEquals(Duration.ZERO, card.screenTime.observedDuration)
        assertNull(card.screenTimeComparison)
    }

    @Test
    fun comparesOnlyCompleteWeeksIncludingTheLongDayWhenClocksGoBack() {
        val days =
            (1L..14L).associate { offset ->
                val day = sunday.minusDays(offset)
                val length = Duration.between(day.atStartOfDay(zone), day.plusDays(1).atStartOfDay(zone))
                val interactive = Duration.ofHours(if (offset <= 7) 2 else 1)
                day to DeviceDailyUsage(length, length, interactive, 0)
            }
        val card = summarizeWeeklyUsage(sunday.plusDays(2), zone, days)

        assertEquals(WeeklyCoverage.COMPLETE, card.screenTime.coverage)
        assertEquals(WeeklyCoverage.COMPLETE, card.previousScreenTimeCoverage)
        assertEquals(Duration.ofHours(7), card.screenTimeComparison?.change)
    }

    @Test
    fun shareRequiresAConfiguredHttpsUrlWithoutCredentials() {
        assertNull(officialWeeklyDownloadUrl(""))
        assertNull(officialWeeklyDownloadUrl("http://example.invalid/download"))
        assertNull(officialWeeklyDownloadUrl("https://user:secret@example.invalid/download"))
        assertNull(officialWeeklyDownloadUrl("https:/download"))
        assertEquals("https://example.invalid/download", officialWeeklyDownloadUrl(" https://example.invalid/download "))
    }
}
