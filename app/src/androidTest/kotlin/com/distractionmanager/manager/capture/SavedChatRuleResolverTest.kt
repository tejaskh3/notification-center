package com.distractionmanager.manager.capture

import androidx.test.platform.app.InstrumentationRegistry
import com.distractionmanager.domain.capture.CaptureDecision
import com.distractionmanager.domain.capture.CaptureDisposition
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
import com.distractionmanager.domain.digest.DigestHoldKind
import com.distractionmanager.manager.rules.AppRuleSettings
import com.distractionmanager.manager.rules.AppRuleStore
import com.distractionmanager.manager.rules.AppSource
import com.distractionmanager.manager.storage.GroupRuleStore
import com.distractionmanager.manager.storage.InboxEntry
import com.distractionmanager.manager.storage.InboxStore
import com.distractionmanager.manager.storage.InboxVerifiedSender
import com.distractionmanager.manager.storage.ManagerDatabase
import com.distractionmanager.manager.storage.VipRuleStore
import com.distractionmanager.manager.storage.fixtureQuery
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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
                        sourceKey = "fixture-group",
                        generation = 1,
                        postedAtMillis = now.toEpochMilli(),
                        savedAtMillis = now.toEpochMilli(),
                        title = "Synthetic alert",
                        preview = null,
                        reason = "APP_MODE",
                        ordinaryDisposition = "BATCH",
                    )
                val groupId =
                    checkNotNull(
                        inbox.save(entry, verifiedGroup = group),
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

                val observed =
                    AndroidObservedAlert(ObservedAlertSource(source.packageName, appSource.profileId), "fixture-observed", 42, input.safety)
                val greeting = groupMessage.copy(newestPreview = NewestChatPreview.Text("Good morning!"))
                val content = ObservedInboxContent("Fixture group", "Good morning!")
                val greetingPolicy = resolver.resolve(input, greeting, tray)
                val saved = checkNotNull(inbox.saveObservedHold(observed, 1, now, content, greetingPolicy, greeting))
                val savedGreeting = checkNotNull(inbox.activeEntry(saved, now))
                assertEquals(group, savedGreeting.verifiedGroup())
                assertEquals(group.stableConversationId, savedGreeting.greetingConversationId)
                assertEquals(CaptureReason.CHAT_MODE.name, savedGreeting.reason)
                assertEquals(DigestHoldKind.ORDINARY_BATCH.name, savedGreeting.digestHoldKind)
                assertNull(inbox.saveObservedHold(observed, 1, now, content, greetingPolicy, greeting))
                assertNull(inbox.saveObservedHold(observed, 2, now, content, resolver.resolve(input, nameMatch, tray), nameMatch))

                val focused =
                    checkNotNull(inbox.saveObservedHold(observed, 2, now, content, resolver.resolve(focus, nameMatch, tray), nameMatch))
                val focusRow = checkNotNull(inbox.activeEntry(focused, now))
                assertEquals(CaptureReason.FOCUS_HOLD.name, focusRow.reason)
                assertEquals(CaptureDisposition.INSTANT.name, focusRow.ordinaryDisposition)
                assertEquals(DigestHoldKind.FOCUS_HELD_ORDINARY_INSTANT.name, focusRow.digestHoldKind)
                assertNull(focusRow.greetingConversationId)

                val safety = observed.copy(safety = input.safety.copy(messageEvidence = listOf(SafetyEvidence.PROTECTED)))
                assertNull(inbox.saveObservedHold(safety, 3, now, content, greetingPolicy, greeting))
                val otherGroupProfile = greeting.copy(source = source.copy(profileId = source.profileId + 1))
                assertNull(inbox.saveObservedHold(observed, 3, now, content, greetingPolicy, otherGroupProfile))
                database.fixtureQuery("SELECT COUNT(*) FROM confirmed_inbox_removal") { rows ->
                    assertTrue(rows.step())
                    assertEquals(0L, rows.getLong(0))
                }

                assertEquals(CaptureReason.DEFAULT_INSTANT, (apply(direct) as CaptureDecision.Apply).match.reason)
                appRules.save(appSource, AppRuleSettings(phoneNumberSendersEnabled = true))
                assertEquals(CaptureReason.STRANGERS, (apply(direct) as CaptureDecision.Apply).match.reason)

                val personId =
                    checkNotNull(
                        inbox.saveObservedHold(
                            observed.copy(sourceKey = "fixture-direct"),
                            1,
                            now,
                            ObservedInboxContent("Synthetic direct", "Hello", senderLabel = "Fixture sender"),
                            resolver.resolve(input, direct, tray),
                            direct,
                        ),
                    )
                val directRow = checkNotNull(inbox.activeEntry(personId, now))
                assertEquals(InboxVerifiedSender.from(sender), directRow.verifiedSender)
                assertEquals(DigestHoldKind.INBOX_ONLY.name, directRow.digestHoldKind)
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
