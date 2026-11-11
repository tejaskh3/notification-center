package com.distractionmanager.domain.usage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class DeviceUsageSessionsTest {
    private val start = Instant.parse("2026-11-11T08:00:00Z")

    @Test
    fun leavesTimeBeforeFirstScreenTransitionUnknown() {
        val result =
            reduceDeviceUsageSessions(
                window(0, 60),
                listOf(screen(40, ScreenState.NON_INTERACTIVE), screen(10, ScreenState.INTERACTIVE)),
            )

        assertEquals(window(10, 60), result.screenStateCoverage)
        assertEquals(listOf(window(10, 40)), result.interactiveSpans)
        assertEquals(DeviceUsageCheckpoint(at(60), ScreenState.NON_INTERACTIVE), result.checkpoint)
    }

    @Test
    fun firstOffEdgeGivesKnownOffCoverageWithoutBackfillingScreenOn() {
        val result = reduceDeviceUsageSessions(window(0, 60), listOf(screen(10, ScreenState.NON_INTERACTIVE)))

        assertEquals(window(10, 60), result.screenStateCoverage)
        assertTrue(result.interactiveSpans.isEmpty())
    }

    @Test
    fun contiguousCheckpointContinuesScreenStateUntilNextTransition() {
        val initial =
            reduceDeviceUsageSessions(
                window(0, 30),
                listOf(screen(5, ScreenState.INTERACTIVE), screen(10, ScreenState.INTERACTIVE)),
            )
        val next =
            reduceDeviceUsageSessions(
                window(30, 60),
                listOf(screen(40, ScreenState.NON_INTERACTIVE)),
                initial.checkpoint,
            )

        assertEquals(listOf(window(5, 30)), initial.interactiveSpans)
        assertEquals(window(30, 60), next.screenStateCoverage)
        assertEquals(listOf(window(30, 40)), next.interactiveSpans)
    }

    @Test
    fun aGapDiscardsThePriorInteractiveState() {
        val result =
            reduceDeviceUsageSessions(
                window(30, 60),
                emptyList(),
                DeviceUsageCheckpoint(at(25), ScreenState.INTERACTIVE),
            )

        assertNull(result.screenStateCoverage)
        assertTrue(result.interactiveSpans.isEmpty())
        assertEquals(DeviceUsageCheckpoint(at(60), null), result.checkpoint)
    }

    @Test
    fun unlockProxyIsIndependentOfScreenCoverageAndDeduplicatesTimestamps() {
        val result =
            reduceDeviceUsageSessions(
                window(0, 60),
                listOf(unlock(-1), unlock(0), unlock(0), unlock(15), unlock(60)),
            )

        assertEquals(setOf(at(0), at(15)), result.observedUnlocks)
        assertNull(result.screenStateCoverage)
        assertTrue(result.interactiveSpans.isEmpty())
    }

    @Test
    fun sameTimestampScreenTransitionsPreserveEventOrder() {
        val result =
            reduceDeviceUsageSessions(
                window(0, 60),
                listOf(
                    screen(-1, ScreenState.INTERACTIVE),
                    screen(10, ScreenState.INTERACTIVE),
                    screen(10, ScreenState.NON_INTERACTIVE),
                    screen(60, ScreenState.INTERACTIVE),
                ),
            )

        assertEquals(window(10, 60), result.screenStateCoverage)
        assertTrue(result.interactiveSpans.isEmpty())
        assertEquals(ScreenState.NON_INTERACTIVE, result.checkpoint.screenState)
    }

    private fun window(
        from: Long,
        until: Long,
    ): UsageInterval = UsageInterval(at(from), at(until))

    private fun screen(
        seconds: Long,
        state: ScreenState,
    ): DeviceUsageEvent = DeviceUsageEvent.ScreenChanged(at(seconds), state)

    private fun unlock(seconds: Long): DeviceUsageEvent = DeviceUsageEvent.KeyguardHidden(at(seconds))

    private fun at(seconds: Long): Instant = start.plusSeconds(seconds)
}
