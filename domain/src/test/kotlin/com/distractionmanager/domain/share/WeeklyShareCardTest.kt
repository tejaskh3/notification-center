package com.distractionmanager.domain.share

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Duration
import java.time.LocalDate

class WeeklyShareCardTest {
    private val start = LocalDate.of(2026, 11, 1)
    private val end = start.plusWeeks(1)
    private val previousStart = start.minusWeeks(1)
    private val currentWeek = ShareCardWeek(start, end)
    private val previousWeek = ShareCardWeek(previousStart, start)

    @Test
    fun sundayIncludesTheStartingDateAndExcludesTheEndingDate() {
        val card =
            buildWeeklyShareCard(
                asOfLocalDate = end,
                heldByDate =
                    mapOf(
                        start.minusDays(1) to held("excluded" to 20),
                        start to held("app.alpha" to 3),
                        end.minusDays(1) to held("app.beta" to 1),
                        end to held("excluded" to 40),
                    ),
                screenTimeByDate =
                    mapOf(
                        start.minusDays(1) to screenTime(50),
                        start to screenTime(10),
                        end.minusDays(1) to screenTime(20),
                        end to screenTime(80),
                    ),
            )

        assertEquals(currentWeek, card.week)
        assertEquals(4L, card.observedHeldCount)
        assertEquals(listOf("app.alpha"), card.mostHeldAppKeys)
        assertEquals(WeeklyCoverage.PARTIAL, card.notificationCoverage)
        assertEquals(WeeklyScreenTime(minutes(30), WeeklyCoverage.PARTIAL), card.screenTime)
    }

    @Test
    fun saturdayStillUsesTheMostRecentCompletedWeek() {
        val card = buildWeeklyShareCard(end.minusDays(1), emptyMap(), emptyMap())

        assertEquals(previousWeek, card.week)
    }

    @Test
    fun jointLeadersAreSortedByStableAppKey() {
        val card =
            buildWeeklyShareCard(
                end.plusDays(2),
                mapOf(
                    start to held("app.beta" to 3, "app.alpha" to 1),
                    start.plusDays(2) to held("app.alpha" to 3, "app.beta" to 1, "app.gamma" to 2),
                ),
                emptyMap(),
            )

        assertEquals(currentWeek, card.week)
        assertEquals(10L, card.observedHeldCount)
        assertEquals(listOf("app.alpha", "app.beta"), card.mostHeldAppKeys)
    }

    @Test
    fun comparesTwoFullyObservedWeeksWithoutIncludingTheCurrentSunday() {
        val time =
            fullWeek(previousStart, screenTime(20)) +
                fullWeek(start, screenTime(10)) +
                (end to screenTime(500))
        val card = buildWeeklyShareCard(end, emptyMap(), time)

        assertEquals(WeeklyScreenTime(minutes(70), WeeklyCoverage.COMPLETE), card.screenTime)
        assertEquals(WeeklyCoverage.COMPLETE, card.previousScreenTimeCoverage)
        assertEquals(ScreenTimeComparison(previousWeek, minutes(140), minutes(-70)), card.screenTimeComparison)
        assertNull(card.observedHeldCount)
    }

    @Test
    fun missingPreviousDaySuppressesComparisonWithoutHidingCurrentUsage() {
        val time = fullWeek(previousStart, screenTime(20)) - previousStart + fullWeek(start, screenTime(10))
        val card = buildWeeklyShareCard(end, emptyMap(), time)

        assertEquals(WeeklyScreenTime(minutes(70), WeeklyCoverage.COMPLETE), card.screenTime)
        assertEquals(WeeklyCoverage.PARTIAL, card.previousScreenTimeCoverage)
        assertNull(card.screenTimeComparison)
    }

    @Test
    fun partiallyObservedCurrentDaySuppressesComparisonEvenWithSevenRows() {
        val time =
            fullWeek(previousStart, screenTime(20)) +
                fullWeek(start, screenTime(10)) +
                (start to DailyScreenTime(minutes(5), fullyObserved = false))
        val card = buildWeeklyShareCard(end, emptyMap(), time)

        assertEquals(WeeklyScreenTime(minutes(65), WeeklyCoverage.PARTIAL), card.screenTime)
        assertEquals(WeeklyCoverage.COMPLETE, card.previousScreenTimeCoverage)
        assertNull(card.screenTimeComparison)
    }

    @Test
    fun unknownWeeksAndFullyObservedZeroWeeksStayDistinct() {
        val unknown = buildWeeklyShareCard(end, emptyMap(), emptyMap())
        val zero = buildWeeklyShareCard(end, fullWeek(start, held()), fullWeek(start, screenTime(0)))

        assertNull(unknown.observedHeldCount)
        assertEquals(WeeklyCoverage.UNAVAILABLE, unknown.notificationCoverage)
        assertEquals(WeeklyScreenTime(null, WeeklyCoverage.UNAVAILABLE), unknown.screenTime)
        assertNull(unknown.screenTimeComparison)
        assertEquals(0L, zero.observedHeldCount)
        assertEquals(WeeklyCoverage.COMPLETE, zero.notificationCoverage)
        assertEquals(emptyList<String>(), zero.mostHeldAppKeys)
        assertEquals(WeeklyScreenTime(Duration.ZERO, WeeklyCoverage.COMPLETE), zero.screenTime)
        assertNull(zero.screenTimeComparison)
    }

    @Test
    fun aPartialListenerDayReportsObservedCountsAndCoverage() {
        val held = fullWeek(start, held()) + (start to DailyHeldSummary(mapOf("app.alpha" to 1L), fullyObserved = false))
        val card = buildWeeklyShareCard(end, held, emptyMap())

        assertEquals(1L, card.observedHeldCount)
        assertEquals(listOf("app.alpha"), card.mostHeldAppKeys)
        assertEquals(WeeklyCoverage.PARTIAL, card.notificationCoverage)
    }

    private fun held(vararg counts: Pair<String, Long>) = DailyHeldSummary(mapOf(*counts), fullyObserved = true)

    private fun screenTime(value: Long) = DailyScreenTime(minutes(value), fullyObserved = true)

    private fun minutes(value: Long) = Duration.ofMinutes(value)

    private fun <T> fullWeek(
        start: LocalDate,
        value: T,
    ): Map<LocalDate, T> = (0L..6L).associate { start.plusDays(it) to value }
}
