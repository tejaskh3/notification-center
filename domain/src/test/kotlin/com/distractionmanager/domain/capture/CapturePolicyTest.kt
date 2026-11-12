package com.distractionmanager.domain.capture

import org.junit.Assert.assertEquals
import org.junit.Test

class CapturePolicyTest {
    private val routine =
        NotificationSafetyInput(
            sourceContext = SourceSafetyContext.NO_CREDIBLE_SAFETY_SIGNAL,
            alertEvidence = SafetyEvidence.ROUTINE,
            messageEvidence = emptyList(),
            isGroupSummary = false,
        )
    private val input = CapturePolicyInput(safety = routine)
    private val focus = FocusHold(scheduleId = 10)
    private val muteApp = DeliveryModeRule(ruleId = 20, mode = DeliveryMode.MUTE)
    private val muteChat = ChatRuleMatch(rule = DeliveryModeRule(ruleId = 30, mode = DeliveryMode.MUTE))

    @Test
    fun protectionInOlderMessageWinsOverEveryOtherRule() {
        val alert =
            input.copy(
                safety = routine.copy(messageEvidence = listOf(SafetyEvidence.PROTECTED, SafetyEvidence.ROUTINE)),
                paused = true,
                allow = AllowMatch(40, AllowKind.EXPLICIT),
                focusHold = focus,
                enabledCommerce = CommerceMatch(50, CommerceKind.CLEAR_PROMOTION),
                verifiedChat = muteChat,
                strangersRuleId = 60,
                appRule = muteApp,
            )

        assertApplied(CaptureDisposition.INSTANT, CaptureReason.PROTECTED_ALERT, alert)
    }

    @Test
    fun unreadableSensitiveAlertAndGroupSummaryRemainVisibleDuringFocus() {
        val sensitive =
            routine.copy(
                sourceContext = SourceSafetyContext.POSSIBLE_SAFETY_ALERT,
                alertEvidence = SafetyEvidence.INCONCLUSIVE,
            )
        val held = input.copy(focusHold = focus, appRule = muteApp)

        assertApplied(CaptureDisposition.INSTANT, CaptureReason.POSSIBLE_SAFETY_ALERT, held.copy(safety = sensitive))
        assertApplied(CaptureDisposition.INSTANT, CaptureReason.GROUP_SUMMARY, held.copy(safety = routine.copy(isGroupSummary = true)))
    }

    @Test
    fun pauseWinsOverAllowAndFocus() {
        val alert = input.copy(paused = true, allow = AllowMatch(40, AllowKind.VERIFIED_VIP), focusHold = focus)

        assertApplied(CaptureDisposition.INSTANT, CaptureReason.PAUSED, alert)
    }

    @Test
    fun explicitAllowAndVerifiedVipBypassFocusButInstantAppModeDoesNot() {
        val alert = input.copy(focusHold = focus, appRule = DeliveryModeRule(20, DeliveryMode.INSTANT))

        assertApplied(CaptureDisposition.INSTANT, CaptureReason.ALWAYS_ALLOW, alert.copy(allow = AllowMatch(40, AllowKind.EXPLICIT)), 40)
        assertApplied(CaptureDisposition.INSTANT, CaptureReason.VIP, alert.copy(allow = AllowMatch(41, AllowKind.VERIFIED_VIP)), 41)
        assertFocus(alert, CaptureDisposition.INSTANT, CaptureReason.APP_MODE, 20)
    }

    @Test
    fun closedDeliveryWindowsCanHoldWithoutAnActiveScheduleId() {
        val outsideDeliveryWindows = FocusHold(scheduleId = null)

        assertEquals(
            CaptureDecision.HoldForFocus(
                outsideDeliveryWindows,
                CaptureRuleMatch(CaptureDisposition.INSTANT, CaptureReason.DEFAULT_INSTANT),
            ),
            evaluateCapturePolicy(input.copy(focusHold = outsideDeliveryWindows)),
        )
    }

    @Test
    fun commercePrecedesChatAndStrangersButRetainsOrdinaryResultWhenFocusHolds() {
        val alert =
            input.copy(
                enabledCommerce = CommerceMatch(50, CommerceKind.CLEAR_TRANSACTION),
                verifiedChat = muteChat,
                strangersRuleId = 60,
                appRule = muteApp,
            )

        assertApplied(CaptureDisposition.INSTANT, CaptureReason.COMMERCE_TRANSACTION, alert, 50)
        assertFocus(alert.copy(focusHold = focus), CaptureDisposition.INSTANT, CaptureReason.COMMERCE_TRANSACTION, 50)
        assertApplied(
            CaptureDisposition.MUTE,
            CaptureReason.COMMERCE_PROMOTION,
            alert.copy(enabledCommerce = CommerceMatch(50, CommerceKind.CLEAR_PROMOTION)),
            50,
        )
    }

    @Test
    fun uncertainCommerceUsesAppModeWithABatchFloorForMute() {
        val alert =
            input.copy(
                enabledCommerce = CommerceMatch(50, CommerceKind.UNCERTAIN_OVERLAP),
                verifiedChat = muteChat,
                appRule = muteApp,
            )

        assertApplied(CaptureDisposition.BATCH, CaptureReason.COMMERCE_UNCERTAIN_OVERLAP, alert, 50)
        assertFocus(alert.copy(focusHold = focus), CaptureDisposition.BATCH, CaptureReason.COMMERCE_UNCERTAIN_OVERLAP, 50)
        assertApplied(
            CaptureDisposition.BATCH,
            CaptureReason.COMMERCE_UNCERTAIN_OVERLAP,
            alert.copy(appRule = DeliveryModeRule(20, DeliveryMode.BATCH)),
            50,
        )
        assertApplied(
            CaptureDisposition.INSTANT,
            CaptureReason.COMMERCE_UNCERTAIN_OVERLAP,
            alert.copy(appRule = DeliveryModeRule(20, DeliveryMode.INSTANT)),
            50,
        )
        assertApplied(CaptureDisposition.INSTANT, CaptureReason.COMMERCE_UNCERTAIN_OVERLAP, alert.copy(appRule = null), 50)
    }

    @Test
    fun batchGroupExceptionsAllowOutsideFocusAndRetainOrdinaryInstantUnderFocus() {
        val batch = DeliveryModeRule(30, DeliveryMode.BATCH)
        val reasons =
            mapOf(
                GroupBatchMatch.VERIFIED_MENTION to CaptureReason.GROUP_MENTION,
                GroupBatchMatch.NAME_MATCH to CaptureReason.GROUP_NAME_MATCH,
                GroupBatchMatch.URGENT_WORD to CaptureReason.GROUP_URGENT_WORD,
            )
        for ((exception, reason) in reasons) {
            val alert = input.copy(verifiedChat = ChatRuleMatch(batch, exception), appRule = muteApp)
            assertApplied(CaptureDisposition.INSTANT, reason, alert, 30)
            assertFocus(alert.copy(focusHold = focus), CaptureDisposition.INSTANT, reason, 30)
        }
    }

    @Test
    fun verifiedBatchWithoutAnExceptionKeepsTheChatRule() {
        val alert = input.copy(verifiedChat = ChatRuleMatch(DeliveryModeRule(30, DeliveryMode.BATCH)), appRule = muteApp)

        assertApplied(CaptureDisposition.BATCH, CaptureReason.CHAT_MODE, alert, 30)
        assertFocus(alert.copy(focusHold = focus), CaptureDisposition.BATCH, CaptureReason.CHAT_MODE, 30)
    }

    @Test
    fun groupExceptionNeverOverridesAnExplicitChatMute() {
        val alert = input.copy(verifiedChat = muteChat.copy(groupBatchMatch = GroupBatchMatch.URGENT_WORD), strangersRuleId = 60)

        assertApplied(CaptureDisposition.MUTE, CaptureReason.CHAT_MODE, alert, 30)
        assertFocus(alert.copy(focusHold = focus), CaptureDisposition.MUTE, CaptureReason.CHAT_MODE, 30)
    }

    @Test
    fun chatPrecedesStrangersAndStrangersPrecedesAppMode() {
        val alert = input.copy(strangersRuleId = 60, appRule = muteApp)

        assertApplied(CaptureDisposition.MUTE, CaptureReason.CHAT_MODE, alert.copy(verifiedChat = muteChat), 30)
        assertApplied(CaptureDisposition.STRANGERS, CaptureReason.STRANGERS, alert, 60)
        assertFocus(alert.copy(focusHold = focus), CaptureDisposition.STRANGERS, CaptureReason.STRANGERS, 60)
    }

    @Test
    fun absentRulesDefaultToInstantAndAppBatchRetainsItsRuleId() {
        assertApplied(CaptureDisposition.INSTANT, CaptureReason.DEFAULT_INSTANT, input)
        assertApplied(CaptureDisposition.BATCH, CaptureReason.APP_MODE, input.copy(appRule = DeliveryModeRule(20, DeliveryMode.BATCH)), 20)
    }

    private fun assertApplied(
        disposition: CaptureDisposition,
        reason: CaptureReason,
        input: CapturePolicyInput,
        ruleId: Long? = null,
    ) {
        assertEquals(CaptureDecision.Apply(CaptureRuleMatch(disposition, reason, ruleId)), evaluateCapturePolicy(input))
    }

    private fun assertFocus(
        input: CapturePolicyInput,
        ordinaryDisposition: CaptureDisposition,
        ordinaryReason: CaptureReason,
        ordinaryRuleId: Long,
    ) {
        assertEquals(
            CaptureDecision.HoldForFocus(focus, CaptureRuleMatch(ordinaryDisposition, ordinaryReason, ordinaryRuleId)),
            evaluateCapturePolicy(input),
        )
    }
}
