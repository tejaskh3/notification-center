package com.distractionmanager.manager.capture

import com.distractionmanager.domain.capture.CaptureDecision
import com.distractionmanager.domain.capture.CaptureDisposition
import com.distractionmanager.domain.capture.CapturePolicyInput
import com.distractionmanager.domain.capture.evaluateCapturePolicy
import kotlinx.coroutines.CancellationException

internal enum class MuteCaptureResult { LEFT_TO_ANDROID, SAVED, DISMISSAL_REQUESTED }

/** The save callback must return only after its transaction commits. No removal attribution is inferred. */
internal suspend fun captureMute(
    policy: () -> CapturePolicyInput,
    save: suspend (CapturePolicyInput) -> Long?,
    isCurrent: () -> Boolean,
    dismiss: () -> Unit,
): MuteCaptureResult {
    var saved = false
    return try {
        val input = policy()
        if (!input.isMute() || !isCurrent()) return MuteCaptureResult.LEFT_TO_ANDROID
        if (save(input) == null) return MuteCaptureResult.LEFT_TO_ANDROID
        saved = true
        // Recheck Pause, Always Allow, reset, connection and replacement after the suspended write.
        if (!isCurrent() || !policy().isMute()) return MuteCaptureResult.SAVED
        dismiss()
        MuteCaptureResult.DISMISSAL_REQUESTED
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        if (saved) MuteCaptureResult.SAVED else MuteCaptureResult.LEFT_TO_ANDROID
    }
}

private fun CapturePolicyInput.isMute(): Boolean =
    when (val decision = evaluateCapturePolicy(this)) {
        is CaptureDecision.Apply -> decision.match.disposition == CaptureDisposition.MUTE
        is CaptureDecision.HoldForFocus -> decision.ordinary.disposition == CaptureDisposition.MUTE
    }
