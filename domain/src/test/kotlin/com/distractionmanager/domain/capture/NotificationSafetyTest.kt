package com.distractionmanager.domain.capture

import org.junit.Assert.assertEquals
import org.junit.Test

class NotificationSafetyTest {
    @Test
    fun olderVerificationMessageProtectsNotificationWithRoutineNewestMessage() {
        val input = ordinary.copy(messageEvidence = listOf(SafetyEvidence.PROTECTED, SafetyEvidence.ROUTINE))

        assertEquals(SafetyDecision.LEAVE_PROTECTED_ALERT, evaluateNotificationSafety(input))
    }

    @Test
    fun structuredSafetyAlertWinsEvenWithRoutineMessage() {
        val input = ordinary.copy(alertEvidence = SafetyEvidence.PROTECTED, messageEvidence = listOf(SafetyEvidence.ROUTINE))

        assertEquals(SafetyDecision.LEAVE_PROTECTED_ALERT, evaluateNotificationSafety(input))
    }

    @Test
    fun groupSummaryIsLeftVisibleWhenItsChildrenCannotBeEvaluatedTogether() {
        val input = ordinary.copy(isGroupSummary = true)

        assertEquals(SafetyDecision.LEAVE_GROUP_SUMMARY, evaluateNotificationSafety(input))
    }

    @Test
    fun unreadableAlertFromSensitiveSourceStaysVisible() {
        assertEquals(SafetyDecision.LEAVE_POSSIBLE_SAFETY_ALERT, evaluateNotificationSafety(sensitive))
    }

    @Test
    fun routineEnvelopeDoesNotOverrideAnUnreadableMessageFromSensitiveSource() {
        val input =
            sensitive.copy(
                alertEvidence = SafetyEvidence.ROUTINE,
                messageEvidence = listOf(SafetyEvidence.INCONCLUSIVE, SafetyEvidence.ROUTINE),
            )

        assertEquals(SafetyDecision.LEAVE_POSSIBLE_SAFETY_ALERT, evaluateNotificationSafety(input))
    }

    @Test
    fun verifiedRoutinePlainAlertFromSensitiveSourceCanReachOtherRules() {
        val input = sensitive.copy(alertEvidence = SafetyEvidence.ROUTINE)

        assertEquals(SafetyDecision.EVALUATE_OTHER_RULES, evaluateNotificationSafety(input))
    }

    @Test
    fun allRoutineMessagesFromSensitiveSourceCanReachOtherRules() {
        val input = sensitive.copy(messageEvidence = listOf(SafetyEvidence.ROUTINE, SafetyEvidence.ROUTINE))

        assertEquals(SafetyDecision.EVALUATE_OTHER_RULES, evaluateNotificationSafety(input))
    }

    @Test
    fun sparseMetadataWithoutCredibleSafetySignalCanReachOtherRules() {
        assertEquals(SafetyDecision.EVALUATE_OTHER_RULES, evaluateNotificationSafety(ordinary))
    }

    private val ordinary =
        NotificationSafetyInput(
            sourceContext = SourceSafetyContext.NO_CREDIBLE_SAFETY_SIGNAL,
            alertEvidence = SafetyEvidence.INCONCLUSIVE,
            messageEvidence = emptyList(),
            isGroupSummary = false,
        )
    private val sensitive = ordinary.copy(sourceContext = SourceSafetyContext.POSSIBLE_SAFETY_ALERT)
}
