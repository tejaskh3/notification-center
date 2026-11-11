package com.distractionmanager.domain.usage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

class UsageCollectionContinuityTest {
    private val start = Instant.parse("2026-11-11T08:00:00Z")
    private val first = UsageCollectionObservation(start, 100_000, bootCount = 7, ZoneId.of("Asia/Kolkata"), accessVerified = true)
    private val second = first.copy(wallTime = start.plusSeconds(120), elapsedRealtimeMillis = 220_000)
    private val maxInterval = Duration.ofHours(24)
    private val allowedSkew = Duration.ofSeconds(2)

    @Test
    fun firstRunOnlyEstablishesBaselineEvenIfAReadSucceeded() {
        val plan = plan(null, first)

        assertNull(plan.readWindow)
        assertEquals(UsageCollectionResult(null, first), finishUsageCollection(plan, readSucceeded = true))
    }

    @Test
    fun matchingRecentObservationsOnlyBecomeCoverageAfterASuccessfulRead() {
        val plan = plan(first, second)
        val window = UsageInterval(first.wallTime, second.wallTime)

        assertEquals(window, plan.readWindow)
        assertEquals(UsageCollectionResult(window, second), finishUsageCollection(plan, readSucceeded = true))
        assertEquals(UsageCollectionResult(null, null), finishUsageCollection(plan, readSucceeded = false))
    }

    @Test
    fun unavailableReadRequiresFreshBaselineBeforeResuming() {
        val failed = finishUsageCollection(plan(first, second), readSucceeded = false)
        val third = second.copy(wallTime = second.wallTime.plusSeconds(60), elapsedRealtimeMillis = 280_000)
        val next = plan(failed.checkpoint, third)

        assertNull(next.readWindow)
        assertEquals(UsageCollectionResult(null, third), finishUsageCollection(next, readSucceeded = false))
    }

    @Test
    fun accessLossClearsTheBaselineAndRegrantDoesNotBridgeTheGap() {
        val denied = second.copy(accessVerified = false)
        val loss = plan(first, denied)
        val lost = finishUsageCollection(loss, readSucceeded = false)
        val regrant = plan(lost.checkpoint, second)

        assertNull(loss.readWindow)
        assertEquals(UsageCollectionResult(null, null), lost)
        assertNull(regrant.readWindow)
        assertEquals(UsageCollectionResult(null, second), finishUsageCollection(regrant, readSucceeded = false))
    }

    @Test
    fun knownInterruptionStartsBaselineEvenIfTheEndpointsOtherwiseMatch() {
        val plan = plan(first, second, knownGap = true)

        assertNull(plan.readWindow)
        assertEquals(UsageCollectionResult(null, second), finishUsageCollection(plan, readSucceeded = false))
    }

    @Test
    fun rebootOrZoneChangeStartsANewBaseline() {
        val reboot = second.copy(bootCount = 8, elapsedRealtimeMillis = 10_000)
        val travel = second.copy(zone = ZoneId.of("Europe/London"))

        for (observation in listOf(reboot, travel)) {
            val plan = plan(first, observation)
            assertNull(plan.readWindow)
            assertEquals(UsageCollectionResult(null, observation), finishUsageCollection(plan, readSucceeded = false))
        }
    }

    @Test
    fun unknownBootIdentityCannotSeedCoverage() {
        val unknownBoot = second.copy(bootCount = null)
        val plan = plan(first, unknownBoot)

        assertNull(plan.readWindow)
        assertEquals(UsageCollectionResult(null, null), finishUsageCollection(plan, readSucceeded = false))
    }

    @Test
    fun staleObservationIsNotBackfilledOrClampedToTheRetentionWindow() {
        val dayAndSecond = maxInterval.plusSeconds(1)
        val late =
            first.copy(
                wallTime = start + dayAndSecond,
                elapsedRealtimeMillis = first.elapsedRealtimeMillis + dayAndSecond.toMillis(),
            )
        val plan = plan(first, late)

        assertNull(plan.readWindow)
        assertEquals(UsageCollectionResult(null, late), finishUsageCollection(plan, readSucceeded = false))
    }

    @Test
    fun rollbackElapsedResetAndLargeWallClockStepBreakContinuity() {
        val readings =
            listOf(
                second.copy(wallTime = start.minusSeconds(1)),
                second.copy(elapsedRealtimeMillis = first.elapsedRealtimeMillis - 1),
                second.copy(wallTime = second.wallTime.plusSeconds(3)),
            )

        for (observation in readings) {
            val plan = plan(first, observation)
            assertNull(plan.readWindow)
            assertEquals(UsageCollectionResult(null, observation), finishUsageCollection(plan, readSucceeded = false))
        }
    }

    @Test
    fun smallClockCorrectionWithinConfiguredSkewKeepsCoverage() {
        val adjusted = second.copy(wallTime = second.wallTime.plus(allowedSkew))

        assertEquals(UsageInterval(start, adjusted.wallTime), plan(first, adjusted).readWindow)
    }

    private fun plan(
        checkpoint: UsageCollectionObservation?,
        current: UsageCollectionObservation,
        knownGap: Boolean = false,
    ) = planUsageCollection(checkpoint, current, knownGap, maxInterval, allowedSkew)
}
