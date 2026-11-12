package com.distractionmanager.manager.capture

import com.distractionmanager.domain.capture.AllowKind
import com.distractionmanager.domain.capture.AllowMatch
import com.distractionmanager.domain.capture.CapturePolicyInput
import com.distractionmanager.domain.capture.DeliveryMode
import com.distractionmanager.domain.capture.DeliveryModeRule
import com.distractionmanager.domain.capture.NotificationSafetyInput
import com.distractionmanager.domain.capture.SafetyEvidence
import com.distractionmanager.domain.capture.SourceSafetyContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MuteCaptureTest {
    private val safety =
        NotificationSafetyInput(SourceSafetyContext.NO_CREDIBLE_SAFETY_SIGNAL, SafetyEvidence.INCONCLUSIVE, emptyList(), false)
    private val mute = CapturePolicyInput(safety, appRule = DeliveryModeRule(1, DeliveryMode.MUTE))

    @Test
    fun committedSavePrecedesRequest() =
        runBlocking {
            val events = mutableListOf<String>()
            val result =
                captureMute({ mute }, {
                    events += "commit"
                    1L
                }, { true }, { events += "request" })
            assertEquals(listOf("commit", "request"), events)
            assertEquals(MuteCaptureResult.DISMISSAL_REQUESTED, result)
        }

    @Test
    fun saveFailureAndDuplicateNeverDismiss() =
        runBlocking {
            for (throws in listOf(false, true)) {
                var dismissed = false
                assertEquals(
                    MuteCaptureResult.LEFT_TO_ANDROID,
                    captureMute({ mute }, { if (throws) error("rollback") else null }, { true }, {
                        dismissed =
                            true
                    }),
                )
                assertFalse(dismissed)
            }
        }

    @Test
    fun safetyAllowPauseAndOtherModesLeaveOriginalAlone() =
        runBlocking {
            val inputs =
                listOf(
                    mute.copy(safety = safety.copy(alertEvidence = SafetyEvidence.PROTECTED)),
                    mute.copy(safety = safety.copy(messageEvidence = listOf(SafetyEvidence.PROTECTED))),
                    mute.copy(safety = safety.copy(isGroupSummary = true)),
                    mute.copy(safety = safety.copy(sourceContext = SourceSafetyContext.POSSIBLE_SAFETY_ALERT)),
                    mute.copy(allow = AllowMatch(2, AllowKind.EXPLICIT)),
                    mute.copy(allow = AllowMatch(3, AllowKind.VERIFIED_VIP)),
                    mute.copy(paused = true),
                    mute.copy(appRule = null),
                    mute.copy(appRule = DeliveryModeRule(1, DeliveryMode.BATCH)),
                )
            for (input in inputs) {
                val events = mutableListOf<String>()
                assertEquals(
                    MuteCaptureResult.LEFT_TO_ANDROID,
                    captureMute({ input }, {
                        events += "save"
                        1L
                    }, { true }, { events += "dismiss" }),
                )
                assertTrue(events.isEmpty())
            }
        }

    @Test
    fun replacementResetOrDisconnectDuringSaveSkipsDismissal() =
        runBlocking {
            var current = true
            assertEquals(
                MuteCaptureResult.SAVED,
                captureMute({ mute }, {
                    current = false
                    1L
                }, { current }, { error("must not dismiss") }),
            )
        }

    @Test
    fun settingsChangeDuringSaveSkipsDismissal() =
        runBlocking {
            val changedPolicies =
                listOf(
                    mute.copy(paused = true),
                    mute.copy(allow = AllowMatch(2, AllowKind.EXPLICIT)),
                    mute.copy(appRule = DeliveryModeRule(1, DeliveryMode.INSTANT)),
                )
            for (changed in changedPolicies) {
                var input = mute
                assertEquals(
                    MuteCaptureResult.SAVED,
                    captureMute({ input }, {
                        input = changed
                        1L
                    }, { true }, { error("must not dismiss") }),
                )
            }
        }

    @Test
    fun evaluationFailureAndRequestFailureAreFailOpen() =
        runBlocking {
            assertEquals(
                MuteCaptureResult.LEFT_TO_ANDROID,
                captureMute({
                    error("evaluation failed")
                }, { error("no save") }, { true }, { error("no request") }),
            )
            assertEquals(MuteCaptureResult.SAVED, captureMute({ mute }, { 1L }, { true }, { throw SecurityException("revoked") }))
        }

    @Test(expected = CancellationException::class)
    fun cancellationPropagatesWithoutDismissal() =
        runBlocking<Unit> {
            captureMute({ mute }, { throw CancellationException() }, { true }, { error("no request") })
        }
}
