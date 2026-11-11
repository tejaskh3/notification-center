package com.distractionmanager.domain.usage

import java.time.Duration
import java.time.Instant
import java.time.ZoneId

/** Capture access and the unlocked state with the clock readings for the current profile. */
data class UsageCollectionObservation(
    val wallTime: Instant,
    val elapsedRealtimeMillis: Long,
    val bootCount: Int?,
    val zone: ZoneId,
    val accessVerified: Boolean,
) {
    init {
        require(elapsedRealtimeMillis >= 0) { "Elapsed time since boot must be nonnegative" }
        require(bootCount == null || bootCount >= 0) { "An unavailable boot count must be null" }
    }
}

class UsageCollectionPlan internal constructor(
    val readWindow: UsageInterval?,
    internal val nextCheckpoint: UsageCollectionObservation?,
)

data class UsageCollectionResult(
    val coveredWindow: UsageInterval?,
    val checkpoint: UsageCollectionObservation?,
)

/**
 * Plans a bounded read between two verified observations. Report any observed interruption in
 * access, user unlock state, or clock continuity, even when the endpoints match again. Samples
 * alone cannot detect a permission or time-zone change that was reversed between observations.
 */
fun planUsageCollection(
    checkpoint: UsageCollectionObservation?,
    current: UsageCollectionObservation,
    knownGapSinceCheckpoint: Boolean,
    maximumInterval: Duration,
    allowedClockSkew: Duration,
): UsageCollectionPlan {
    require(!maximumInterval.isNegative && !maximumInterval.isZero) { "Maximum interval must be positive" }
    require(!allowedClockSkew.isNegative) { "Clock skew allowance must be nonnegative" }

    val nextCheckpoint = current.takeIf { it.accessVerified && it.bootCount != null }
    val readWindow =
        if (checkpoint != null && nextCheckpoint != null && !knownGapSinceCheckpoint) {
            recentContinuousWindow(checkpoint, nextCheckpoint, maximumInterval, allowedClockSkew)
        } else {
            null
        }
    return UsageCollectionPlan(readWindow, nextCheckpoint)
}

/**
 * An observed query supplies coverage only for a previously planned window. If that query
 * is unavailable or a gap is observed during the read, pass false and discard the checkpoint
 * so the next verified observation starts a new baseline. Persist the result with its aggregates
 * and session state.
 */
fun finishUsageCollection(
    plan: UsageCollectionPlan,
    readSucceeded: Boolean,
): UsageCollectionResult =
    when {
        plan.readWindow == null -> UsageCollectionResult(null, plan.nextCheckpoint)
        readSucceeded -> UsageCollectionResult(plan.readWindow, plan.nextCheckpoint)
        else -> UsageCollectionResult(null, null)
    }

private fun recentContinuousWindow(
    previous: UsageCollectionObservation,
    current: UsageCollectionObservation,
    maximumInterval: Duration,
    allowedClockSkew: Duration,
): UsageInterval? {
    if (!previous.accessVerified || previous.bootCount != current.bootCount || previous.zone != current.zone) return null
    if (current.wallTime <= previous.wallTime || current.elapsedRealtimeMillis <= previous.elapsedRealtimeMillis) return null

    val wallAdvance = Duration.between(previous.wallTime, current.wallTime)
    val elapsedAdvance = Duration.ofMillis(current.elapsedRealtimeMillis - previous.elapsedRealtimeMillis)
    if (wallAdvance > maximumInterval || elapsedAdvance > maximumInterval) return null
    if (wallAdvance.minus(elapsedAdvance).abs() > allowedClockSkew) return null

    return UsageInterval(previous.wallTime, current.wallTime)
}
