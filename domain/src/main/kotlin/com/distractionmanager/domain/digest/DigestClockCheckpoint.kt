package com.distractionmanager.domain.digest

import java.time.Duration
import java.time.Instant

data class DigestClockReading(
    val wallTime: Instant,
    val elapsedRealtimeMillis: Long,
    val bootCount: Int?,
) {
    init {
        require(elapsedRealtimeMillis >= 0) { "Elapsed time since boot must be nonnegative" }
    }
}

data class DigestClockCheckpoint(
    val epoch: DigestClockEpoch,
    val lastReading: DigestClockReading,
    val latestObservedWallTime: Instant,
)

/**
 * Computes the checkpoint to persist alongside the active Focus revision. Repeated observations
 * preserve the epoch when elapsed time and wall time advance together. A discontinuity or missing
 * boot identity starts a new epoch so work planned against the old clock cannot be dispatched.
 */
fun advanceDigestClockCheckpoint(
    previous: DigestClockCheckpoint?,
    reading: DigestClockReading,
    allowedSkew: Duration,
): DigestClockCheckpoint {
    require(!allowedSkew.isNegative) { "Clock skew allowance must be nonnegative" }

    if (previous == null) {
        return DigestClockCheckpoint(DigestClockEpoch(1, reading.wallTime), reading, reading.wallTime)
    }

    val latestWallTime = maxOf(previous.latestObservedWallTime, reading.wallTime)
    if (isContinuous(previous.lastReading, reading, allowedSkew)) {
        return previous.copy(lastReading = reading, latestObservedWallTime = latestWallTime)
    }

    val trustworthyFrom =
        if (reading.wallTime <= previous.latestObservedWallTime) {
            previous.latestObservedWallTime.plusNanos(1)
        } else {
            reading.wallTime
        }
    val epoch = DigestClockEpoch(Math.incrementExact(previous.epoch.id), trustworthyFrom)
    return DigestClockCheckpoint(epoch, reading, latestWallTime)
}

private fun isContinuous(
    previous: DigestClockReading,
    current: DigestClockReading,
    allowedSkew: Duration,
): Boolean {
    if (current.bootCount == null || current.bootCount != previous.bootCount) return false
    if (current.elapsedRealtimeMillis < previous.elapsedRealtimeMillis || current.wallTime < previous.wallTime) return false

    val elapsed = Duration.ofMillis(current.elapsedRealtimeMillis - previous.elapsedRealtimeMillis)
    val wallAdvance = Duration.between(previous.wallTime, current.wallTime)
    return wallAdvance.minus(elapsed).abs() <= allowedSkew
}
