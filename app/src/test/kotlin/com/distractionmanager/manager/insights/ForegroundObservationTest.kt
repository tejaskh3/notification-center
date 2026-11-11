package com.distractionmanager.manager.insights

import com.distractionmanager.domain.usage.DeviceDailyUsage
import com.distractionmanager.domain.usage.UsageHour
import com.distractionmanager.manager.storage.UsageAppTotals
import com.distractionmanager.manager.storage.UsageHourTotals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.ZonedDateTime

class ForegroundObservationTest {
    private val now = ZonedDateTime.parse("2026-11-11T10:00:00Z")
    private val yesterday = now.toLocalDate().minusDays(1)
    private val previous = yesterday.minusDays(1)
    private val coverage = completeDay(yesterday) + completeDay(previous)
    private val hidden = "com.example.hidden"
    private val visible = "com.example.visible"

    @Test
    fun comparesOnlyTheLastTwoCompletedDaysAndVisibleApps() {
        val raw =
            UsageHourTotals(
                coverage,
                listOf(
                    appUse(yesterday, visible, 10),
                    appUse(previous, visible, 25),
                    appUse(yesterday, hidden, 30),
                    appUse(now.toLocalDate(), visible, 40),
                ),
            )
        val totals = raw.showingApps(setOf(hidden))

        assertEquals(ForegroundObservation(yesterday, previous, Duration.ofMinutes(-15)), compareRecentForeground(totals, now))
    }

    @Test
    fun partialAppCoverageCannotBeReplacedWithCompleteDeviceCoverage() {
        val deviceDay = DeviceDailyUsage(Duration.ofHours(24), Duration.ofHours(24), Duration.ofHours(4), 2)
        val totals =
            UsageHourTotals(
                coverage - UsageHour(previous, 0, ZoneOffset.UTC),
                listOf(appUse(yesterday, visible, 30)),
                mapOf(yesterday to deviceDay, previous to deviceDay),
            )

        assertNull(compareRecentForeground(totals, now))
    }

    @Test
    fun completeDaysWithDifferentDstLengthsAreNotCompared() {
        val afterFallback = ZonedDateTime.parse("2026-11-02T12:00:00-05:00[America/New_York]")
        val yesterday = afterFallback.toLocalDate().minusDays(1)
        val previous = yesterday.minusDays(1)
        val zone = afterFallback.zone
        val coverage =
            (0L..24L).associate { offset ->
                val local = yesterday.atStartOfDay(zone).plusHours(offset)
                UsageHour(yesterday, local.hour, local.offset) to Duration.ofHours(1)
            } + (0..23).associate { hour -> UsageHour(previous, hour, ZoneOffset.ofHours(-4)) to Duration.ofHours(1) }
        val totals = UsageHourTotals(coverage, listOf(appUse(yesterday, visible, 30)))

        assertNull(compareRecentForeground(totals, afterFallback))
    }

    @Test
    fun unchangedVisibleForegroundProducesNoObservation() {
        val totals = UsageHourTotals(coverage, listOf(appUse(yesterday, visible, 30), appUse(previous, visible, 30)))
        assertNull(compareRecentForeground(totals, now))
    }

    private fun completeDay(date: LocalDate): Map<UsageHour, Duration> =
        (0..23).associate { hour -> UsageHour(date, hour, ZoneOffset.UTC) to Duration.ofHours(1) }

    private fun appUse(
        date: LocalDate,
        packageName: String,
        minutes: Long,
    ): UsageAppTotals = UsageAppTotals(UsageHour(date, 9, ZoneOffset.UTC), packageName, Duration.ofMinutes(minutes), 1)
}
