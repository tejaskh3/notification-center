package com.distractionmanager.manager.capture

import com.distractionmanager.domain.capture.CaptureDecision
import com.distractionmanager.domain.capture.CaptureDisposition
import com.distractionmanager.domain.capture.CapturePolicyInput
import com.distractionmanager.domain.capture.CaptureReason
import com.distractionmanager.domain.capture.ChatSource
import com.distractionmanager.domain.capture.VerifiedChatEvidence
import com.distractionmanager.domain.capture.evaluateCapturePolicy
import com.distractionmanager.domain.capture.greetingGroupForHeldChat
import com.distractionmanager.domain.capture.verifiedGroupKey
import com.distractionmanager.domain.capture.verifiedSenderForContext
import com.distractionmanager.domain.digest.DigestHoldKind
import com.distractionmanager.manager.storage.InboxEntry
import com.distractionmanager.manager.storage.InboxStore
import com.distractionmanager.manager.storage.InboxVerifiedSender
import java.time.Instant

internal data class ObservedInboxContent(
    val title: String,
    val preview: String?,
    val sourceLabel: String? = null,
    val senderLabel: String? = null,
)

/** Persist a hold decision. A saved ID provides no evidence of Android removal. */
internal suspend fun InboxStore.saveObservedHold(
    observation: AndroidObservedAlert,
    generation: Long,
    now: Instant,
    content: ObservedInboxContent,
    policy: CapturePolicyInput,
    chat: VerifiedChatEvidence? = null,
): Long? {
    val source = observation.source
    if (chat != null && chat.source != ChatSource(source.packageName, source.profileId.toLong())) return null

    val decision = evaluateCapturePolicy(policy.copy(safety = observation.safety))
    val ordinary =
        when (decision) {
            is CaptureDecision.Apply -> {
                if (decision.match.disposition == CaptureDisposition.INSTANT) return null
                decision.match
            }
            is CaptureDecision.HoldForFocus -> decision.ordinary
        }
    val heldForFocus = decision is CaptureDecision.HoldForFocus
    val holdKind =
        when (ordinary.disposition) {
            CaptureDisposition.INSTANT -> DigestHoldKind.FOCUS_HELD_ORDINARY_INSTANT
            CaptureDisposition.BATCH ->
                if (heldForFocus) DigestHoldKind.FOCUS_HELD_ORDINARY_BATCH else DigestHoldKind.ORDINARY_BATCH
            CaptureDisposition.MUTE, CaptureDisposition.STRANGERS -> DigestHoldKind.INBOX_ONLY
        }

    return save(
        InboxEntry(
            sourcePackage = source.packageName,
            profileId = source.profileId,
            sourceKey = observation.sourceKey,
            generation = generation,
            postedAtMillis = observation.postedAtMillis,
            savedAtMillis = now.toEpochMilli(),
            title = content.title,
            preview = content.preview,
            reason = if (heldForFocus) CaptureReason.FOCUS_HOLD.name else ordinary.reason.name,
            ordinaryDisposition = ordinary.disposition.name,
            sourceLabel = content.sourceLabel,
            senderLabel = content.senderLabel,
            verifiedSender = chat?.verifiedSenderForContext()?.let(InboxVerifiedSender::from),
            digestHoldKind = holdKind.name,
        ),
        greetingGroup = chat?.let { greetingGroupForHeldChat(it, decision) },
        verifiedGroup = chat?.verifiedGroupKey(),
    )
}
