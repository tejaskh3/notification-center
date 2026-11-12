package com.distractionmanager.domain.capture

enum class DeliveryMode {
    INSTANT,
    BATCH,
    MUTE,
}

enum class CaptureDisposition {
    INSTANT,
    BATCH,
    MUTE,
    STRANGERS,
}

enum class CaptureReason {
    PROTECTED_ALERT,
    POSSIBLE_SAFETY_ALERT,
    GROUP_SUMMARY,
    PAUSED,
    ALWAYS_ALLOW,
    VIP,
    FOCUS_HOLD,
    COMMERCE_TRANSACTION,
    COMMERCE_PROMOTION,
    COMMERCE_UNCERTAIN_OVERLAP,
    CHAT_MODE,
    GROUP_MENTION,
    GROUP_NAME_MATCH,
    GROUP_URGENT_WORD,
    STRANGERS,
    APP_MODE,
    DEFAULT_INSTANT,
}

enum class AllowKind {
    EXPLICIT,
    VERIFIED_VIP,
}

data class AllowMatch(
    val ruleId: Long,
    val kind: AllowKind,
)

enum class CommerceKind {
    CLEAR_TRANSACTION,
    CLEAR_PROMOTION,
    UNCERTAIN_OVERLAP,
}

data class CommerceMatch(
    val ruleId: Long,
    val kind: CommerceKind,
)

enum class GroupBatchException {
    MENTION,
    URGENT_WORD,
}

enum class GroupBatchMatch {
    VERIFIED_MENTION,
    NAME_MATCH,
    URGENT_WORD,
}

data class DeliveryModeRule(
    val ruleId: Long,
    val mode: DeliveryMode,
)

data class ChatRuleMatch(
    val rule: DeliveryModeRule,
    val groupBatchMatch: GroupBatchMatch? = null,
)

data class FocusHold(
    val scheduleId: Long?,
)

/**
 * Matches are resolved for the posting package and profile before evaluation. Supply commerce
 * and Strangers matches only when enabled. Chat, VIP and group exceptions need verified identity
 * and message evidence. Ambiguous matches are absent.
 */
data class CapturePolicyInput(
    val safety: NotificationSafetyInput,
    val paused: Boolean = false,
    val allow: AllowMatch? = null,
    val focusHold: FocusHold? = null,
    val enabledCommerce: CommerceMatch? = null,
    val verifiedChat: ChatRuleMatch? = null,
    val strangersRuleId: Long? = null,
    val appRule: DeliveryModeRule? = null,
)

data class CaptureRuleMatch(
    val disposition: CaptureDisposition,
    val reason: CaptureReason,
    val ruleId: Long? = null,
)

sealed interface CaptureDecision {
    data class Apply(
        val match: CaptureRuleMatch,
    ) : CaptureDecision

    /**
     * Focus holds the alert now. The ordinary match is retained for the proposed digest policy,
     * which separately checks eligibility, read state, and the Focus gate at dispatch.
     */
    data class HoldForFocus(
        val focusHold: FocusHold,
        val ordinary: CaptureRuleMatch,
    ) : CaptureDecision
}

/** Evaluates policy only. A hold still requires a committed save and a current-generation check. */
fun evaluateCapturePolicy(input: CapturePolicyInput): CaptureDecision {
    val safetyReason =
        when (evaluateNotificationSafety(input.safety)) {
            SafetyDecision.LEAVE_PROTECTED_ALERT -> CaptureReason.PROTECTED_ALERT
            SafetyDecision.LEAVE_POSSIBLE_SAFETY_ALERT -> CaptureReason.POSSIBLE_SAFETY_ALERT
            SafetyDecision.LEAVE_GROUP_SUMMARY -> CaptureReason.GROUP_SUMMARY
            SafetyDecision.EVALUATE_OTHER_RULES -> null
        }
    if (safetyReason != null) return CaptureDecision.Apply(CaptureRuleMatch(CaptureDisposition.INSTANT, safetyReason))
    if (input.paused) return CaptureDecision.Apply(CaptureRuleMatch(CaptureDisposition.INSTANT, CaptureReason.PAUSED))

    val allow = input.allow
    if (allow != null) {
        val reason =
            when (allow.kind) {
                AllowKind.EXPLICIT -> CaptureReason.ALWAYS_ALLOW
                AllowKind.VERIFIED_VIP -> CaptureReason.VIP
            }
        return CaptureDecision.Apply(CaptureRuleMatch(CaptureDisposition.INSTANT, reason, allow.ruleId))
    }

    val ordinary = ordinaryMatch(input)
    val focusHold = input.focusHold
    return if (focusHold != null) CaptureDecision.HoldForFocus(focusHold, ordinary) else CaptureDecision.Apply(ordinary)
}

private fun ordinaryMatch(input: CapturePolicyInput): CaptureRuleMatch {
    val commerce = input.enabledCommerce
    if (commerce != null) {
        return when (commerce.kind) {
            CommerceKind.CLEAR_TRANSACTION ->
                CaptureRuleMatch(CaptureDisposition.INSTANT, CaptureReason.COMMERCE_TRANSACTION, commerce.ruleId)

            CommerceKind.CLEAR_PROMOTION ->
                CaptureRuleMatch(CaptureDisposition.MUTE, CaptureReason.COMMERCE_PROMOTION, commerce.ruleId)

            CommerceKind.UNCERTAIN_OVERLAP -> {
                // The proposed fallback uses app mode and keeps an app set to Mute out of silent storage.
                val disposition =
                    when (input.appRule?.mode) {
                        DeliveryMode.MUTE, DeliveryMode.BATCH -> CaptureDisposition.BATCH
                        DeliveryMode.INSTANT, null -> CaptureDisposition.INSTANT
                    }
                CaptureRuleMatch(disposition, CaptureReason.COMMERCE_UNCERTAIN_OVERLAP, commerce.ruleId)
            }
        }
    }

    val chat = input.verifiedChat
    if (chat != null) {
        if (chat.rule.mode == DeliveryMode.BATCH) {
            val reason =
                when (chat.groupBatchMatch) {
                    GroupBatchMatch.VERIFIED_MENTION -> CaptureReason.GROUP_MENTION
                    GroupBatchMatch.NAME_MATCH -> CaptureReason.GROUP_NAME_MATCH
                    GroupBatchMatch.URGENT_WORD -> CaptureReason.GROUP_URGENT_WORD
                    null -> null
                }
            if (reason != null) return CaptureRuleMatch(CaptureDisposition.INSTANT, reason, chat.rule.ruleId)
        }
        return CaptureRuleMatch(chat.rule.mode.toDisposition(), CaptureReason.CHAT_MODE, chat.rule.ruleId)
    }

    val strangersRuleId = input.strangersRuleId
    if (strangersRuleId != null) return CaptureRuleMatch(CaptureDisposition.STRANGERS, CaptureReason.STRANGERS, strangersRuleId)

    val app = input.appRule
    return if (app == null) {
        CaptureRuleMatch(CaptureDisposition.INSTANT, CaptureReason.DEFAULT_INSTANT)
    } else {
        CaptureRuleMatch(app.mode.toDisposition(), CaptureReason.APP_MODE, app.ruleId)
    }
}

private fun DeliveryMode.toDisposition(): CaptureDisposition =
    when (this) {
        DeliveryMode.INSTANT -> CaptureDisposition.INSTANT
        DeliveryMode.BATCH -> CaptureDisposition.BATCH
        DeliveryMode.MUTE -> CaptureDisposition.MUTE
    }
