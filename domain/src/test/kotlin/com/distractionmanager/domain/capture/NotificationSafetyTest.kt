package com.distractionmanager.domain.capture

import org.junit.Assert.assertEquals
import org.junit.Test

class NotificationSafetyTest {
    @Test
    fun visibleVerificationCodesAreStillProtected() {
        assertEquals(SafetyEvidence.PROTECTED, classifyVisibleSafetyText("Your verification code is 000000"))
    }

    @Test
    fun statementsOfAccountActivityAreProtected() {
        val receipts =
            listOf(
                "₹500 debited from your account. Cashback was applied.",
                "Transaction completed. INR 1,250.00 was credited to your bank account.",
                "Rs. 250.00 has been credited to your account.",
                "₹ १,२५०.०० debited from your account.",
                "INR ২৫০.০০ credited to your bank account.",
            )
        for (receipt in receipts) assertEquals(receipt, SafetyEvidence.PROTECTED, classifyVisibleSafetyText(receipt))
    }

    @Test
    fun promisesAndQuestionsAreNotAccountReceiptEvidence() {
        val marketing =
            listOf(
                "Get ₹500 credited to your account today.",
                "₹500 credited to your account? Check this offer.",
                "Get ₹ ५०० credited to your account today.",
                "₹ ৫০ credited to your account? Check this offer.",
                "Earn cashback on your next payment.",
            )
        for (text in marketing) assertEquals(text, SafetyEvidence.INCONCLUSIVE, classifyVisibleSafetyText(text))
    }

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
