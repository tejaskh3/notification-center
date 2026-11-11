package com.distractionmanager.domain.usage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

class ForegroundUsageTest {
    @Test
    fun splitsAtLocalMidnightInAZoneWithAHalfHourOffset() {
        val window = interval("2026-11-11T18:20:00Z", "2026-11-11T18:50:00Z")
        val result = aggregateForegroundUsage(window, listOf(window), listOf(span("app", window)), ZoneId.of("Asia/Kolkata"))
        val expected =
            mapOf(
                hour("2026-11-11", 23, "+05:30") to minutes(10),
                hour("2026-11-12", 0, "+05:30") to minutes(20),
            )

        assertEquals(expected, result.coverageByHour)
        assertEquals(expected, result.foregroundByPackage.getValue("app"))
    }

    @Test
    fun clipsToTheWindowAndNeverCountsUncoveredTime() {
        val window = interval("2026-11-11T09:00:00Z", "2026-11-11T10:00:00Z")
        val early = interval("2026-11-11T08:50:00Z", "2026-11-11T09:15:00Z")
        val late = interval("2026-11-11T09:45:00Z", "2026-11-11T10:10:00Z")
        val uncovered = interval("2026-11-11T09:20:00Z", "2026-11-11T09:30:00Z")
        val result =
            aggregateForegroundUsage(
                window,
                knownCoverage = listOf(late, early),
                foregroundSpans = listOf(span("covered", early), span("uncovered", uncovered)),
                zone = ZoneOffset.UTC,
            )
        val bucket = hour("2026-11-11", 9, "Z")

        assertEquals(mapOf(bucket to minutes(30)), result.coverageByHour)
        assertEquals(mapOf("covered" to mapOf(bucket to minutes(15))), result.foregroundByPackage)
    }

    @Test
    fun coalescesReplayAndSamePackageOverlapWhileKeepingConcurrentAppsSeparate() {
        val window = interval("2026-11-11T09:00:00Z", "2026-11-11T10:00:00Z")
        val early = interval("2026-11-11T09:00:00Z", "2026-11-11T09:35:00Z")
        val late = interval("2026-11-11T09:15:00Z", "2026-11-11T10:00:00Z")
        val result =
            aggregateForegroundUsage(
                window,
                knownCoverage = listOf(early, late, early),
                foregroundSpans = listOf(span("primary", late), span("secondary", late), span("primary", early), span("primary", early)),
                zone = ZoneOffset.UTC,
            )
        val bucket = hour("2026-11-11", 9, "Z")

        assertEquals(mapOf(bucket to minutes(60)), result.coverageByHour)
        assertEquals(
            mapOf("primary" to mapOf(bucket to minutes(60)), "secondary" to mapOf(bucket to minutes(45))),
            result.foregroundByPackage,
        )
    }

    @Test
    fun distinguishesKnownIdleTimeFromMissingCoverage() {
        val window = interval("2026-11-11T09:00:00Z", "2026-11-11T10:00:00Z")
        val idle = aggregateForegroundUsage(window, listOf(window), emptyList(), ZoneOffset.UTC)
        val unknown = aggregateForegroundUsage(window, emptyList(), listOf(span("app", window)), ZoneOffset.UTC)

        assertEquals(mapOf(hour("2026-11-11", 9, "Z") to minutes(60)), idle.coverageByHour)
        assertTrue(idle.foregroundByPackage.isEmpty())
        assertEquals(ForegroundUsage(emptyMap(), emptyMap()), unknown)
    }

    @Test
    fun splitsRepeatedLocalHourByOffset() {
        val window = interval("2026-11-01T05:15:00Z", "2026-11-01T06:45:00Z")
        val result = aggregateForegroundUsage(window, listOf(window), listOf(span("app", window)), ZoneId.of("America/New_York"))
        val expected =
            mapOf(
                hour("2026-11-01", 1, "-04:00") to minutes(45),
                hour("2026-11-01", 1, "-05:00") to minutes(45),
            )

        assertEquals(expected, result.coverageByHour)
        assertEquals(expected, result.foregroundByPackage.getValue("app"))
    }

    @Test
    fun springForwardHasNoCoverageForTheSkippedHour() {
        val window = interval("2026-03-08T06:45:00Z", "2026-03-08T07:15:00Z")
        val result = aggregateForegroundUsage(window, listOf(window), listOf(span("app", window)), ZoneId.of("America/New_York"))
        val expected =
            mapOf(
                hour("2026-03-08", 1, "-05:00") to minutes(15),
                hour("2026-03-08", 3, "-04:00") to minutes(15),
            )

        assertEquals(expected, result.coverageByHour)
        assertEquals(expected, result.foregroundByPackage.getValue("app"))
    }

    @Test
    fun splitsAtAnOffsetTransitionInsideALocalHour() {
        val window = interval("2026-04-04T14:45:00Z", "2026-04-04T15:45:00Z")
        val result = aggregateForegroundUsage(window, listOf(window), listOf(span("app", window)), ZoneId.of("Australia/Lord_Howe"))
        val expected =
            mapOf(
                hour("2026-04-05", 1, "+11:00") to minutes(15),
                hour("2026-04-05", 1, "+10:30") to minutes(30),
                hour("2026-04-05", 2, "+10:30") to minutes(15),
            )

        assertEquals(expected, result.coverageByHour)
        assertEquals(expected, result.foregroundByPackage.getValue("app"))
    }

    private fun interval(
        start: String,
        endExclusive: String,
    ) = UsageInterval(Instant.parse(start), Instant.parse(endExclusive))

    private fun span(
        packageName: String,
        interval: UsageInterval,
    ) = ForegroundSpan(packageName, interval)

    private fun hour(
        date: String,
        hour: Int,
        offset: String,
    ) = UsageHour(LocalDate.parse(date), hour, ZoneOffset.of(offset))

    private fun minutes(count: Long) = Duration.ofMinutes(count)
}
