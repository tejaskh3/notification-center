package com.distractionmanager.manager

import java.util.concurrent.CancellationException

internal enum class SpikeMode(
    val cancellationDelayMillis: Long = 0,
) {
    INSTANT,
    HOLD,
    HOLD_WITH_DELAY(cancellationDelayMillis = 8_000),
    FAIL_EVALUATION,
    ROLLBACK_SAVE,
}

internal data class SyntheticTrial(
    val id: Long,
    val postedAt: Long,
)

internal fun captureTrial(
    trial: SyntheticTrial,
    mode: SpikeMode,
    save: (SyntheticTrial, rollback: Boolean) -> Unit,
    saved: () -> Unit,
): Boolean {
    try {
        when (mode) {
            SpikeMode.INSTANT -> return false
            SpikeMode.FAIL_EVALUATION -> error("Injected evaluation failure")
            SpikeMode.HOLD, SpikeMode.HOLD_WITH_DELAY, SpikeMode.ROLLBACK_SAVE -> save(trial, mode == SpikeMode.ROLLBACK_SAVE)
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        // Fail open. The listener must never attempt cancellation from this path.
        return false
    }
    saved()
    return true
}
