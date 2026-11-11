package com.distractionmanager.domain.digest

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Duration
import java.time.Instant

class DigestClockCheckpointTest {
    private val start = Instant.parse("2026-11-11T09:00:00Z")
    private val firstReading = DigestClockReading(start, elapsedRealtimeMillis = 100_000, bootCount = 7)
    private val allowedSkew = Duration.ofSeconds(2)
    private val first = advanceDigestClockCheckpoint(null, firstReading, allowedSkew)

    @Test
    fun firstObservationCreatesAnEpochStartingAtTheReading() {
        assertEquals(DigestClockCheckpoint(DigestClockEpoch(1, start), firstReading, start), first)
    }

    @Test
    fun elapsedTimeAndSmallClockCorrectionsPreserveTheEpoch() {
        val reading = firstReading.copy(wallTime = start.plusMillis(60_800), elapsedRealtimeMillis = 160_000)

        assertEquals(first.copy(lastReading = reading, latestObservedWallTime = reading.wallTime), advance(first, reading))
    }

    @Test
    fun backwardJumpStartsANewEpochAndKeepsThePreviousHighWater() {
        val rolledBack = firstReading.copy(wallTime = start.minusSeconds(60), elapsedRealtimeMillis = 101_000)
        val checkpoint = advance(first, rolledBack)
        val revision = FocusRevision(id = 1, clockEpochId = checkpoint.epoch.id, effectiveAt = rolledBack.wallTime)

        assertEquals(DigestClockEpoch(2, start.plusNanos(1)), checkpoint.epoch)
        assertEquals(start, checkpoint.latestObservedWallTime)
        assertNull(focusRevisionAtDigestCutoff(start, first.epoch.id, checkpoint.epoch, listOf(revision)))
        assertNull(focusRevisionAtDigestCutoff(start, checkpoint.epoch.id, checkpoint.epoch, listOf(revision)))
    }

    @Test
    fun forwardJumpStartsANewEpochAtTheNewObservation() {
        val reading = firstReading.copy(wallTime = start.plusSeconds(3600), elapsedRealtimeMillis = 101_000)

        assertEquals(DigestClockCheckpoint(DigestClockEpoch(2, reading.wallTime), reading, reading.wallTime), advance(first, reading))
    }

    @Test
    fun shortWallAdvanceRelativeToElapsedTimeBreaksContinuity() {
        val reading = firstReading.copy(wallTime = start.plusSeconds(10), elapsedRealtimeMillis = 160_000)

        assertEquals(DigestClockEpoch(2, reading.wallTime), advance(first, reading).epoch)
    }

    @Test
    fun rebootAndMissingBootIdentityCannotReuseAnEpoch() {
        val reading = firstReading.copy(wallTime = start.plusSeconds(60), elapsedRealtimeMillis = 160_000)

        assertEquals(DigestClockEpoch(2, reading.wallTime), advance(first, reading.copy(bootCount = 8)).epoch)
        assertEquals(DigestClockEpoch(2, reading.wallTime), advance(first, reading.copy(bootCount = null)).epoch)
    }

    @Test
    fun elapsedCounterResetBreaksContinuityEvenWithTheSameBootCount() {
        val reading = firstReading.copy(wallTime = start.plusSeconds(5), elapsedRealtimeMillis = 500)

        assertEquals(DigestClockEpoch(2, reading.wallTime), advance(first, reading).epoch)
    }

    @Test
    fun laterCheckpointsInTheRepeatedIntervalDoNotLowerTheCutoffFloor() {
        val rolledBack = firstReading.copy(wallTime = start.minusSeconds(60), elapsedRealtimeMillis = 101_000)
        val checkpoint = advance(first, rolledBack)
        val whileCatchingUp = rolledBack.copy(wallTime = start.minusSeconds(30), elapsedRealtimeMillis = 131_000)

        assertEquals(checkpoint.copy(lastReading = whileCatchingUp), advance(checkpoint, whileCatchingUp))
    }

    private fun advance(
        previous: DigestClockCheckpoint,
        reading: DigestClockReading,
    ) = advanceDigestClockCheckpoint(previous, reading, allowedSkew)
}
