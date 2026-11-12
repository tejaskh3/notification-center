package com.distractionmanager.domain.capture

private const val ACCOUNT_RECEIPT =
    """(?:₹|\bINR|\bRs\.?)\s*\p{Nd}[\p{Nd},.]*\s+(?:(?:was|has been)\s+)?""" +
        """(?:debited from|credited to)\s+(?:your\s+)?(?:bank\s+)?account\b"""

private val accountReceiptPhrase = Regex(ACCOUNT_RECEIPT, RegexOption.IGNORE_CASE)
private val accountReceiptStatement = Regex("""(?:^|[.!?\n])\s*$ACCOUNT_RECEIPT(?![^.!?\n]*\?)""", RegexOption.IGNORE_CASE)

internal fun hasAccountReceiptPhrase(text: CharSequence): Boolean = accountReceiptPhrase.containsMatchIn(text)

/** Recognizes visible verification codes and declarative account receipts as positive safety evidence. */
fun classifyVisibleSafetyText(text: CharSequence): SafetyEvidence =
    if (classifyVerificationText(text) == SafetyEvidence.PROTECTED || accountReceiptStatement.containsMatchIn(text)) {
        SafetyEvidence.PROTECTED
    } else {
        SafetyEvidence.INCONCLUSIVE
    }

enum class SourceSafetyContext {
    NO_CREDIBLE_SAFETY_SIGNAL,
    POSSIBLE_SAFETY_ALERT,
}

enum class SafetyEvidence {
    PROTECTED,
    ROUTINE,
    INCONCLUSIVE,
}

enum class SafetyDecision {
    LEAVE_PROTECTED_ALERT,
    LEAVE_POSSIBLE_SAFETY_ALERT,
    LEAVE_GROUP_SUMMARY,
    EVALUATE_OTHER_RULES,
}

data class NotificationSafetyInput(
    val sourceContext: SourceSafetyContext,
    val alertEvidence: SafetyEvidence,
    val messageEvidence: List<SafetyEvidence>,
    val isGroupSummary: Boolean,
)

/**
 * Assesses the whole unit Android would remove. Include every exposed message that would be
 * dismissed and mark unavailable message content inconclusive. Alert-level evidence represents
 * the notification itself, including structured safety signals.
 *
 * Continuing to other rules does not grant permission to dismiss the notification.
 */
fun evaluateNotificationSafety(input: NotificationSafetyInput): SafetyDecision {
    if (input.alertEvidence == SafetyEvidence.PROTECTED || SafetyEvidence.PROTECTED in input.messageEvidence) {
        return SafetyDecision.LEAVE_PROTECTED_ALERT
    }
    if (input.isGroupSummary) return SafetyDecision.LEAVE_GROUP_SUMMARY
    if (input.sourceContext == SourceSafetyContext.POSSIBLE_SAFETY_ALERT) {
        val wholeAlertIsRoutine =
            if (input.messageEvidence.isEmpty()) {
                input.alertEvidence == SafetyEvidence.ROUTINE
            } else {
                input.messageEvidence.all { it == SafetyEvidence.ROUTINE }
            }
        if (!wholeAlertIsRoutine) return SafetyDecision.LEAVE_POSSIBLE_SAFETY_ALERT
    }
    return SafetyDecision.EVALUATE_OTHER_RULES
}
