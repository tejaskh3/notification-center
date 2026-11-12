package com.distractionmanager.manager.capture

import androidx.test.platform.app.InstrumentationRegistry
import com.distractionmanager.domain.capture.CaptureDecision
import com.distractionmanager.domain.capture.CapturePolicyInput
import com.distractionmanager.domain.capture.CaptureReason
import com.distractionmanager.domain.capture.ChatContext
import com.distractionmanager.domain.capture.ChatGroupKey
import com.distractionmanager.domain.capture.ChatSource
import com.distractionmanager.domain.capture.DeliveryMode
import com.distractionmanager.domain.capture.FocusHold
import com.distractionmanager.domain.capture.GroupBatchException
import com.distractionmanager.domain.capture.NewestChatPreview
import com.distractionmanager.domain.capture.NotificationSafetyInput
import com.distractionmanager.domain.capture.PhoneNumberTrayRule
import com.distractionmanager.domain.capture.SafetyEvidence
import com.distractionmanager.domain.capture.SenderIdScope
import com.distractionmanager.domain.capture.SourceSafetyContext
import com.distractionmanager.domain.capture.VerifiedChatEvidence
import com.distractionmanager.domain.capture.VerifiedSenderId
import com.distractionmanager.domain.capture.evaluateCapturePolicy
import com.distractionmanager.manager.rules.AppRuleSettings
import com.distractionmanager.manager.rules.AppRuleStore
import com.distractionmanager.manager.rules.AppSource
import com.distractionmanager.manager.storage.GroupRuleStore
import com.distractionmanager.manager.storage.InboxEntry
import com.distractionmanager.manager.storage.InboxStore
import com.distractionmanager.manager.storage.InboxVerifiedSender
import com.distractionmanager.manager.storage.ManagerDatabase
import com.distractionmanager.manager.storage.VipRuleStore
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant

class SavedChatRuleResolverTest {
    @Test
    fun savedRulesReachCapturePolicyWithTheirOriginalScopeAndPrecedence() =
        runBlocking {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val database = ManagerDatabase.inMemory(context)
            val inbox = InboxStore(database)
            val vip = VipRuleStore(database, inbox)
            val groups = GroupRuleStore(database, inbox)
            val appRules = AppRuleStore(context)
            val resolver = SavedChatRuleResolver(appRules, vip, groups)
            val source = ChatSource("com.example.chat.resolver.fixture", 991)
            val appSource = AppSource(source.packageName, source.profileId.toInt())
            val now = Instant.parse("2026-11-11T09:00:00Z")
            val group = ChatGroupKey(source, "fixture-group")
            val sender = VerifiedSenderId.StableId("fixture-sender", SenderIdScope.DIRECT)
            val input =
                CapturePolicyInput(
                    NotificationSafetyInput(SourceSafetyContext.NO_CREDIBLE_SAFETY_SIGNAL, SafetyEvidence.ROUTINE, emptyList(), false),
                )
            val direct = VerifiedChatEvidence(source, ChatContext.Direct("+12025550101"), NewestChatPreview.Text("Hello"), sender)
            val tray = PhoneNumberTrayRule(source, 91, true)

            suspend fun apply(
                evidence: VerifiedChatEvidence,
                base: CapturePolicyInput = input,
            ): CaptureDecision = evaluateCapturePolicy(resolver.resolve(base, evidence, tray))

            try {
                val entry =
                    InboxEntry(
                        sourcePackage = source.packageName,
                        profileId = source.profileId.toInt(),
                        sourceKey = "fixture-direct",
                        generation = 1,
                        postedAtMillis = now.toEpochMilli(),
                        savedAtMillis = now.toEpochMilli(),
                        title = "Synthetic alert",
                        preview = null,
                        reason = "APP_MODE",
                        ordinaryDisposition = "BATCH",
                        verifiedSender = InboxVerifiedSender.from(sender),
                    )
                val groupId =
                    checkNotNull(
                        inbox.save(entry.copy(sourceKey = "fixture-group", verifiedSender = null), verifiedGroup = group),
                    )
                groups.saveFromActiveEntry(
                    groupId,
                    now,
                    DeliveryMode.BATCH,
                    exceptions = setOf(GroupBatchException.MENTION),
                    mentionFallbackName = "@alex",
                )
                val groupMessage = direct.copy(context = ChatContext.Group(group.stableConversationId), newestSender = null)
                val nameMatch = groupMessage.copy(newestPreview = NewestChatPreview.Text("Ask @alex."))
                assertEquals(CaptureReason.CHAT_MODE, (apply(groupMessage) as CaptureDecision.Apply).match.reason)
                assertEquals(CaptureReason.GROUP_NAME_MATCH, (apply(nameMatch) as CaptureDecision.Apply).match.reason)
                val focus = input.copy(focusHold = FocusHold(1))
                assertEquals(CaptureReason.GROUP_NAME_MATCH, (apply(nameMatch, focus) as CaptureDecision.HoldForFocus).ordinary.reason)

                assertEquals(CaptureReason.DEFAULT_INSTANT, (apply(direct) as CaptureDecision.Apply).match.reason)
                appRules.save(appSource, AppRuleSettings(phoneNumberSendersEnabled = true))
                assertEquals(CaptureReason.STRANGERS, (apply(direct) as CaptureDecision.Apply).match.reason)

                val personId = checkNotNull(inbox.save(entry))
                vip.allowFromActiveEntry(personId, now)
                assertEquals(CaptureReason.VIP, (apply(direct, focus) as CaptureDecision.Apply).match.reason)
                val protected = focus.copy(safety = input.safety.copy(messageEvidence = listOf(SafetyEvidence.PROTECTED)))
                assertEquals(CaptureReason.PROTECTED_ALERT, (apply(direct, protected) as CaptureDecision.Apply).match.reason)
                val otherProfile = direct.copy(source = source.copy(profileId = source.profileId + 1))
                assertEquals(CaptureReason.DEFAULT_INSTANT, (apply(otherProfile) as CaptureDecision.Apply).match.reason)
            } finally {
                appRules.save(appSource, AppRuleSettings())
                database.close()
            }
        }
}
