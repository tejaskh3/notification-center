package com.distractionmanager.domain.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VerifiedChatPolicyTest {
    private val source = ChatSource("example.messaging", profileId = 1)
    private val group = ChatGroupKey(source, stableConversationId = "fixture-group-id")
    private val sender = VerifiedSenderId.StableId("fixture-sender-id", SenderIdScope.DIRECT)
    private val direct =
        VerifiedChatEvidence(
            source = source,
            context = ChatContext.Direct("+911234567890"),
            newestPreview = NewestChatPreview.Text("Fixture message"),
            newestSender = sender,
        )
    private val groupAlert = direct.copy(context = ChatContext.Group(group.stableConversationId), newestSender = null)
    private val vip = VerifiedPersonRule(source, sender, AllowMatch(11, AllowKind.VERIFIED_VIP))
    private val groupRule = VerifiedGroupRule(group, DeliveryModeRule(21, DeliveryMode.BATCH), setOf(GroupBatchException.URGENT_WORD))
    private val tray = PhoneNumberTrayRule(source, ruleId = 31, enabled = true)
    private val batch = CaptureDecision.Apply(CaptureRuleMatch(CaptureDisposition.BATCH, CaptureReason.CHAT_MODE, 21))

    @Test
    fun packageAndProfileMustMatchForPersonGroupAndTrayRules() {
        for (otherSource in listOf(source.copy(packageName = "example.business"), source.copy(profileId = 2))) {
            assertEquals(VerifiedChatMatches(), match(direct.copy(source = otherSource)))
            assertEquals(VerifiedChatMatches(), match(groupAlert.copy(source = otherSource)))
        }
        assertEquals(vip.allow, match(direct).allow)
        assertEquals(groupRule.mode, match(groupAlert).chat?.rule)
    }

    @Test
    fun groupModeNeedsBothGroupContextAndAStableObservedConversationId() {
        assertNull(match(groupAlert.copy(context = ChatContext.Group(null))).chat)
        assertNull(match(groupAlert.copy(context = ChatContext.Group("   "))).chat)
        assertNull(match(groupAlert.copy(context = ChatContext.Group("other-group-id"))).chat)
        assertNull(match(groupAlert.copy(context = ChatContext.Unverified)).chat)
        assertNull(match(groupAlert.copy(context = ChatContext.Direct())).chat)
        assertEquals(groupRule.mode, match(groupAlert).chat?.rule)
    }

    @Test
    fun groupObservationRejectsRedactionCallsAndDirectContexts() {
        assertEquals(group, groupAlert.verifiedGroupKey())
        assertNull(direct.verifiedGroupKey())
        assertNull(groupAlert.copy(context = ChatContext.Group(" ")).verifiedGroupKey())
        assertNull(groupAlert.copy(newestPreview = NewestChatPreview.Unavailable).verifiedGroupKey())
        assertNull(groupAlert.copy(isCall = true).verifiedGroupKey())
    }

    @Test
    fun phoneNumberTitleAndSenderNameCannotCreateAVipMatch() {
        val phone = VerifiedSenderId.ConfirmedPhone("+911234567890", SenderIdScope.DIRECT)
        val phoneRule = VerifiedPersonRule(source, phone, AllowMatch(12, AllowKind.VERIFIED_VIP))

        assertNull(match(direct.copy(newestSender = null), people = listOf(phoneRule)).allow)
        assertNull(match(direct, people = listOf(phoneRule)).allow)
        assertEquals(phoneRule.allow, match(direct.copy(newestSender = phone), people = listOf(phoneRule)).allow)
        val conflictingTitle = direct.copy(context = ChatContext.Direct("+919876543210"), newestSender = phone)
        assertNull(match(conflictingTitle, people = listOf(phoneRule)).allow)
        assertNull(
            match(
                direct.copy(newestSender = phone.copy(number = "+919876543210")),
                people = listOf(phoneRule),
            ).allow,
        )
    }

    @Test
    fun sameSenderIdAcrossDirectAndGroupOnlyMatchesWithSharedEvidence() {
        val groupSender = sender.copy(scope = SenderIdScope.GROUP)
        assertNull(match(groupAlert.copy(newestSender = sender)).allow)
        assertNull(match(groupAlert.copy(newestSender = groupSender)).allow)

        val shared = sender.copy(scope = SenderIdScope.SHARED)
        val sharedRule = vip.copy(sender = shared)
        assertEquals(sharedRule.allow, match(direct.copy(newestSender = shared), people = listOf(sharedRule)).allow)
        assertEquals(sharedRule.allow, match(groupAlert.copy(newestSender = shared), people = listOf(sharedRule)).allow)
    }

    @Test
    fun explicitAllowWinsDeterministicallyOverVipForTheSameVerifiedPerson() {
        val explicit = vip.copy(allow = AllowMatch(99, AllowKind.EXPLICIT))

        assertEquals(explicit.allow, match(direct, people = listOf(vip, explicit)).allow)
        assertEquals(explicit.allow, match(direct, people = listOf(explicit, vip)).allow)
    }

    @Test
    fun unavailableAmbiguousAndCallAlertsNeverProduceChatMatches() {
        assertEquals(VerifiedChatMatches(), match(direct.copy(newestPreview = NewestChatPreview.Unavailable)))
        assertEquals(VerifiedChatMatches(), match(groupAlert.copy(newestPreview = NewestChatPreview.Unavailable)))
        assertEquals(VerifiedChatMatches(), match(direct.copy(newestPreview = NewestChatPreview.Text(" "))))
        assertEquals(VerifiedChatMatches(), match(direct.copy(context = ChatContext.Unverified)))
        assertEquals(VerifiedChatMatches(), match(direct.copy(isCall = true)))
    }

    @Test
    fun groupExceptionNeedsASelectedBatchGroupAndExplicitEnablement() {
        val urgent = groupAlert.copy(newestPreview = NewestChatPreview.Text("Please call me."))

        assertEquals(ChatRuleMatch(groupRule.mode, GroupBatchMatch.URGENT_WORD), match(urgent).chat)
        assertEquals(ChatRuleMatch(groupRule.mode), match(groupAlert.copy(hasVerifiedMention = true)).chat)
        val muted = groupRule.copy(mode = groupRule.mode.copy(mode = DeliveryMode.MUTE))
        assertEquals(ChatRuleMatch(muted.mode), match(urgent, groupRules = listOf(muted)).chat)
        assertNull(match(urgent, groupRules = listOf(groupRule, muted)).chat)
    }

    @Test
    fun urgentPhrasesMatchWholeNewestMessageWordsAndRespectRuleScope() {
        fun matchBody(
            body: String,
            rule: VerifiedGroupRule = groupRule,
        ): GroupBatchMatch? =
            match(groupAlert.copy(newestPreview = NewestChatPreview.Text(body)), groupRules = listOf(rule)).chat?.groupBatchMatch

        for (body in listOf("URGENT!", "Please call\u00a0me.", "Hospital?", "emergency.")) {
            assertEquals(GroupBatchMatch.URGENT_WORD, matchBody(body))
        }
        for (body in listOf("nonurgent", "urgent_notice", "hospitality", "call meowing", "emergency2", "éurgent")) {
            assertNull(matchBody(body))
        }
        val custom = groupRule.copy(urgentPhrases = setOf("Café rendezvous", "gate (4)"))
        assertEquals(GroupBatchMatch.URGENT_WORD, matchBody("Cafe\u0301 rendezvous!", custom))
        assertEquals(GroupBatchMatch.URGENT_WORD, matchBody("Meet at gate (4).", custom))
        assertNull(matchBody("Urgent!", custom))
        assertNull(matchBody("Urgent!", groupRule.copy(urgentPhrases = emptySet())))
        assertNull(match(groupAlert.copy(newestPreview = NewestChatPreview.UncaptionedMedia)).chat?.groupBatchMatch)
    }

    @Test
    fun mentionAndUrgentEvidenceAreEvaluatedIndependently() {
        val both = groupAlert.copy(newestPreview = NewestChatPreview.Text("urgent"), hasVerifiedMention = true)
        val mentions = groupRule.copy(enabledBatchExceptions = setOf(GroupBatchException.MENTION))
        val bothEnabled = groupRule.copy(enabledBatchExceptions = GroupBatchException.entries.toSet())

        assertEquals(GroupBatchMatch.URGENT_WORD, match(both).chat?.groupBatchMatch)
        assertEquals(GroupBatchMatch.VERIFIED_MENTION, match(both, groupRules = listOf(mentions)).chat?.groupBatchMatch)
        assertEquals(GroupBatchMatch.VERIFIED_MENTION, match(both, groupRules = listOf(bothEnabled)).chat?.groupBatchMatch)
    }

    @Test
    fun nameFallbackRequiresOptInAndAnUnavailableMentionIndicator() {
        val text = groupAlert.copy(newestPreview = NewestChatPreview.Text("Could ALEX Li help?"))
        val mentions = groupRule.copy(enabledBatchExceptions = setOf(GroupBatchException.MENTION))
        val nameMatch = mentions.copy(mentionFallbackName = "Alex Li")

        assertNull(match(text, groupRules = listOf(mentions)).chat?.groupBatchMatch)
        assertEquals(GroupBatchMatch.NAME_MATCH, match(text, groupRules = listOf(nameMatch)).chat?.groupBatchMatch)
        assertNull(match(text.copy(hasVerifiedMention = false), groupRules = listOf(nameMatch)).chat?.groupBatchMatch)
        assertEquals(
            GroupBatchMatch.VERIFIED_MENTION,
            match(text.copy(hasVerifiedMention = true), groupRules = listOf(nameMatch)).chat?.groupBatchMatch,
        )
        assertNull(
            match(
                text.copy(newestPreview = NewestChatPreview.Text("Alex Linton")),
                groupRules = listOf(nameMatch),
            ).chat?.groupBatchMatch,
        )
        val handle = nameMatch.copy(mentionFallbackName = "@alex")
        for ((body, expected) in listOf("Ask @Alex." to GroupBatchMatch.NAME_MATCH, "alex@example.test" to null, "me@alex" to null)) {
            assertEquals(
                expected,
                match(text.copy(newestPreview = NewestChatPreview.Text(body)), groupRules = listOf(handle)).chat?.groupBatchMatch,
            )
        }
        assertNull(match(text.copy(source = source.copy(profileId = 9)), groupRules = listOf(nameMatch)).chat)
    }

    @Test
    fun phoneNumberTrayNeedsOptInVerifiedDirectSenderAndWholeNumberTitle() {
        assertEquals(tray.ruleId, match(direct, people = emptyList()).strangersRuleId)
        assertNull(match(direct).strangersRuleId)
        assertNull(match(direct, people = emptyList(), phoneTray = tray.copy(enabled = false)).strangersRuleId)
        assertNull(match(direct.copy(newestSender = null)).strangersRuleId)
        assertNull(match(groupAlert.copy(newestSender = sender.copy(scope = SenderIdScope.SHARED))).strangersRuleId)
        val conflictingNumber = VerifiedSenderId.ConfirmedPhone("+919876543210", SenderIdScope.DIRECT)
        assertNull(match(direct.copy(newestSender = conflictingNumber)).strangersRuleId)
        val nonNumber = direct.copy(context = ChatContext.Direct("Fixture sender +911234567890"))
        assertNull(match(nonNumber, people = emptyList()).strangersRuleId)
    }

    @Test
    fun resolvedTrayCandidateDoesNotOverrideSafetyOrVerifiedVip() {
        val matches = match(direct, people = emptyList())
        val safety =
            NotificationSafetyInput(SourceSafetyContext.NO_CREDIBLE_SAFETY_SIGNAL, SafetyEvidence.PROTECTED, emptyList(), false)
        val input = CapturePolicyInput(safety, strangersRuleId = matches.strangersRuleId)

        assertEquals(
            CaptureDecision.Apply(CaptureRuleMatch(CaptureDisposition.INSTANT, CaptureReason.PROTECTED_ALERT)),
            evaluateCapturePolicy(input),
        )
        val routine = input.copy(safety = safety.copy(alertEvidence = SafetyEvidence.ROUTINE))
        assertEquals(
            CaptureDecision.Apply(CaptureRuleMatch(CaptureDisposition.STRANGERS, CaptureReason.STRANGERS, tray.ruleId)),
            evaluateCapturePolicy(routine),
        )
        assertEquals(
            CaptureDecision.Apply(CaptureRuleMatch(CaptureDisposition.INSTANT, CaptureReason.VIP, vip.allow.ruleId)),
            evaluateCapturePolicy(routine.copy(allow = match(direct).allow)),
        )
    }

    @Test
    fun onlyExactGreetingsAndVerifiedUncaptionedMediaInHeldGroupsCollapse() {
        val greeting = groupAlert.copy(newestPreview = NewestChatPreview.Text(" Good morning! "))
        val media = groupAlert.copy(newestPreview = NewestChatPreview.UncaptionedMedia)
        val instant = CaptureDecision.Apply(CaptureRuleMatch(CaptureDisposition.INSTANT, CaptureReason.ALWAYS_ALLOW))
        val focusHeld = CaptureDecision.HoldForFocus(FocusHold(4), CaptureRuleMatch(CaptureDisposition.INSTANT, CaptureReason.APP_MODE))

        assertEquals(group, greetingGroupForHeldChat(greeting, batch))
        assertEquals(group, greetingGroupForHeldChat(media, focusHeld))
        assertNull(greetingGroupForHeldChat(greeting, instant))
        assertNull(greetingGroupForHeldChat(greeting.copy(context = ChatContext.Group(null)), batch))
        assertNull(greetingGroupForHeldChat(greeting.copy(context = ChatContext.Direct()), batch))
        assertNull(greetingGroupForHeldChat(greeting.copy(newestPreview = NewestChatPreview.Text("Good morning, please call")), batch))
        assertNull(greetingGroupForHeldChat(greeting.copy(newestPreview = NewestChatPreview.OtherVisible), batch))
        assertNull(greetingGroupForHeldChat(greeting.copy(newestPreview = NewestChatPreview.Unavailable), batch))
    }

    private fun match(
        evidence: VerifiedChatEvidence,
        people: List<VerifiedPersonRule> = listOf(vip),
        groupRules: List<VerifiedGroupRule> = listOf(groupRule),
        phoneTray: PhoneNumberTrayRule? = tray,
    ): VerifiedChatMatches = matchVerifiedChatRules(evidence, people, groupRules, phoneTray)
}
