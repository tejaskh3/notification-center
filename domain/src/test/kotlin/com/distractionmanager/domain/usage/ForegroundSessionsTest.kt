package com.distractionmanager.domain.usage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class ForegroundSessionsTest {
    private val start = Instant.parse("2026-11-11T08:00:00Z")
    private val first = UsageActivity("app.first", "Main")
    private val detail = UsageActivity("app.first", "Detail")
    private val second = UsageActivity("app.second", "Main")

    @Test
    fun samePackageActivityHandoffAndDuplicatesProduceOneLaunch() {
        val result =
            reduceForegroundSessions(
                window(0, 60),
                listOf(resume(5, first), resume(5, first), pause(20, first), resume(20, detail), pause(40, detail)),
            )

        assertEquals(listOf(span("app.first", 5, 40)), result.spans)
        assertEquals(listOf(ObservedLaunch("app.first", at(5))), result.launches)
        assertTrue(result.checkpoint.activeActivities.isEmpty())
    }

    @Test
    fun overlappingActivitiesAndAppsRemainForegroundIndependently() {
        val result =
            reduceForegroundSessions(
                window(0, 60),
                listOf(resume(5, first), resume(10, detail), resume(15, second), pause(20, first), pause(30, second), pause(40, detail)),
            )

        assertEquals(listOf(span("app.first", 5, 40), span("app.second", 15, 30)), result.spans)
        assertEquals(listOf(ObservedLaunch("app.first", at(5)), ObservedLaunch("app.second", at(15))), result.launches)
    }

    @Test
    fun contiguousWindowSeedsForegroundWithoutCountingAnotherLaunch() {
        val early = reduceForegroundSessions(window(0, 30), listOf(resume(5, first), pause(30, first)))
        val later = reduceForegroundSessions(window(30, 60), listOf(pause(45, first)), early.checkpoint)

        assertEquals(ForegroundCheckpoint(at(30), setOf(first)), early.checkpoint)
        assertEquals(listOf(span("app.first", 30, 45)), later.spans)
        assertTrue(later.launches.isEmpty())
    }

    @Test
    fun checkpointBeforeGapAndOutOfWindowResumeCannotProjectForegroundTime() {
        val early = reduceForegroundSessions(window(0, 20), listOf(resume(5, first)))
        val later =
            reduceForegroundSessions(
                window(30, 60),
                listOf(resume(25, first), pause(35, first), resume(45, second)),
                early.checkpoint,
            )

        assertEquals(listOf(span("app.second", 45, 60)), later.spans)
        assertEquals(listOf(ObservedLaunch("app.second", at(45))), later.launches)
    }

    @Test
    fun pauseAloneDoesNotInferEarlierForegroundTime() {
        val result = reduceForegroundSessions(window(0, 60), listOf(pause(20, first)))

        assertTrue(result.spans.isEmpty())
        assertTrue(result.launches.isEmpty())
    }

    @Test
    fun shutdownClosesActiveActivitiesAndStartupDoesNotRestoreThem() {
        val result =
            reduceForegroundSessions(
                window(0, 60),
                listOf(resume(5, first), ForegroundEvent.Shutdown(at(25)), ForegroundEvent.Startup(at(45))),
            )

        assertEquals(listOf(span("app.first", 5, 25)), result.spans)
        assertTrue(result.checkpoint.activeActivities.isEmpty())
    }

    @Test
    fun startupWithoutShutdownDropsUnclosedActivities() {
        val result =
            reduceForegroundSessions(
                window(0, 60),
                listOf(resume(5, first), ForegroundEvent.Startup(at(40)), resume(45, second)),
            )

        assertEquals(listOf(span("app.second", 45, 60)), result.spans)
        assertEquals(listOf(ObservedLaunch("app.second", at(45))), result.launches)
        assertEquals(setOf(second), result.checkpoint.activeActivities)
    }

    @Test
    fun classlessPauseEndsPackageActivitiesWithoutClosingOtherApps() {
        val result =
            reduceForegroundSessions(
                window(0, 60),
                listOf(resume(5, first), resume(10, detail), resume(15, second), pause(25, UsageActivity("app.first", null))),
            )

        assertEquals(listOf(span("app.first", 5, 25), span("app.second", 15, 60)), result.spans)
        assertEquals(setOf(second), result.checkpoint.activeActivities)
    }

    @Test
    fun aNewResumeAfterABackgroundGapCountsAsAnotherLaunch() {
        val result =
            reduceForegroundSessions(
                window(0, 60),
                listOf(pause(20, first), resume(5, first), resume(25, detail), pause(40, detail)),
            )

        assertEquals(listOf(span("app.first", 5, 20), span("app.first", 25, 40)), result.spans)
        assertEquals(listOf(ObservedLaunch("app.first", at(5)), ObservedLaunch("app.first", at(25))), result.launches)
    }

    private fun at(seconds: Long) = start.plusSeconds(seconds)

    private fun window(
        from: Long,
        until: Long,
    ) = UsageInterval(at(from), at(until))

    private fun resume(
        seconds: Long,
        activity: UsageActivity,
    ) = ForegroundEvent.Resumed(at(seconds), activity)

    private fun pause(
        seconds: Long,
        activity: UsageActivity,
    ) = ForegroundEvent.Paused(at(seconds), activity)

    private fun span(
        packageName: String,
        from: Long,
        until: Long,
    ) = ForegroundSpan(packageName, window(from, until))
}
