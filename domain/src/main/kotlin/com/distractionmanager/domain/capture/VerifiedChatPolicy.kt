package com.distractionmanager.domain.capture

data class ChatSource(
    val packageName: String,
    val profileId: Long,
)

enum class SenderIdScope {
    DIRECT,
    GROUP,

    /** Use only when fixtures establish the same newest-message identity in both contexts. */
    SHARED,
}

sealed interface VerifiedSenderId {
    val scope: SenderIdScope

    /** Unambiguous within its source and scope, including any account boundary established by fixtures. */
    data class StableId(
        val value: String,
        override val scope: SenderIdScope,
    ) : VerifiedSenderId {
        init {
            require(value.isNotBlank()) { "A verified sender ID must be nonblank" }
        }
    }

    /** The exact exposed phone identity was explicitly verified, independently of the title. */
    data class ConfirmedPhone(
        val number: String,
        override val scope: SenderIdScope,
    ) : VerifiedSenderId {
        init {
            require(canonicalPhoneNumber.matches(number)) { "Use a canonical international phone number" }
        }
    }
}

sealed interface ChatContext {
    /** The adapter has established direct context and parsed the entire title, when available. */
    data class Direct(
        val phoneNumberTitle: String? = null,
    ) : ChatContext

    /** Only a fixture-validated ID can identify this group. A title is never an ID. */
    data class Group(
        val stableConversationId: String?,
    ) : ChatContext

    data object Unverified : ChatContext
}

sealed interface NewestChatPreview {
    data class Text(
        val body: String,
    ) : NewestChatPreview

    /** Verified image-only or sticker payload with no caption. */
    data object UncaptionedMedia : NewestChatPreview

    /** Visible content that cannot form a greeting-only row, such as captioned media. */
    data object OtherVisible : NewestChatPreview

    data object Unavailable : NewestChatPreview
}

data class VerifiedChatEvidence(
    val source: ChatSource,
    val context: ChatContext,
    val newestPreview: NewestChatPreview,
    val newestSender: VerifiedSenderId? = null,
    val isCall: Boolean = false,
    // Null means the source does not expose a reliable mention indicator for this message.
    val hasVerifiedMention: Boolean? = null,
)

data class VerifiedPersonRule(
    val source: ChatSource,
    val sender: VerifiedSenderId,
    val allow: AllowMatch,
)

data class ChatGroupKey(
    val source: ChatSource,
    val stableConversationId: String,
)

data class VerifiedGroupRule(
    val group: ChatGroupKey,
    val mode: DeliveryModeRule,
    val enabledBatchExceptions: Set<GroupBatchException> = emptySet(),
    val urgentPhrases: Set<String> = defaultGroupUrgentPhrases,
    val mentionFallbackName: String? = null,
)

data class PhoneNumberTrayRule(
    val source: ChatSource,
    val ruleId: Long,
    val enabled: Boolean,
)

data class VerifiedChatMatches(
    val allow: AllowMatch? = null,
    val chat: ChatRuleMatch? = null,
    val strangersRuleId: Long? = null,
)

private val canonicalPhoneNumber = Regex("""\+[1-9][0-9]{6,14}""")
private val exactGreeting = Regex("""good morning[.!]?""", RegexOption.IGNORE_CASE)

/**
 * Resolves candidates for the existing capture precedence. Android metadata must be validated
 * before creating evidence. The phone-number tray has no address-book information.
 */
fun matchVerifiedChatRules(
    evidence: VerifiedChatEvidence,
    people: Iterable<VerifiedPersonRule>,
    groups: Iterable<VerifiedGroupRule>,
    tray: PhoneNumberTrayRule?,
): VerifiedChatMatches {
    if (!evidence.hasUsableChatContext()) return VerifiedChatMatches()

    val sender = evidence.verifiedSenderForContext()
    val allow =
        if (sender == null) {
            null
        } else {
            people
                .asSequence()
                .filter { it.source == evidence.source && it.sender == sender }
                .map(VerifiedPersonRule::allow)
                .minWithOrNull(compareBy({ it.kind != AllowKind.EXPLICIT }, AllowMatch::ruleId))
        }

    val groupKey = evidence.verifiedGroupKey()
    val groupRule = groupKey?.let { key -> groups.asSequence().filter { it.group == key }.singleOrNull() }
    val chat = groupRule?.let { ChatRuleMatch(it.mode, it.matchBatchException(evidence)) }

    val direct = evidence.context as? ChatContext.Direct
    val phoneTitle = direct?.exactPhoneTitle()
    val strangersRuleId =
        tray
            ?.takeIf {
                it.enabled &&
                    it.source == evidence.source &&
                    sender != null &&
                    phoneTitle != null &&
                    allow == null
            }?.ruleId

    return VerifiedChatMatches(allow, chat, strangersRuleId)
}

private fun VerifiedGroupRule.matchBatchException(evidence: VerifiedChatEvidence): GroupBatchMatch? {
    if (mode.mode != DeliveryMode.BATCH) return null
    if (GroupBatchException.MENTION in enabledBatchExceptions) {
        if (evidence.hasVerifiedMention == true) return GroupBatchMatch.VERIFIED_MENTION
        if (
            evidence.hasVerifiedMention == null &&
            mentionFallbackName != null &&
            matchesWholeGroupPhrase(evidence.newestPreview, setOf(mentionFallbackName))
        ) {
            return GroupBatchMatch.NAME_MATCH
        }
    }
    if (GroupBatchException.URGENT_WORD in enabledBatchExceptions && matchesWholeGroupPhrase(evidence.newestPreview, urgentPhrases)) {
        return GroupBatchMatch.URGENT_WORD
    }
    return null
}

/** Call for persisted inbox items. Grouping changes presentation and does not merge the saved rows. */
fun greetingGroupForHeldChat(
    evidence: VerifiedChatEvidence,
    decision: CaptureDecision,
): ChatGroupKey? {
    val group = evidence.verifiedGroupKey() ?: return null
    val held =
        when (decision) {
            is CaptureDecision.HoldForFocus -> true
            is CaptureDecision.Apply ->
                decision.match.disposition == CaptureDisposition.BATCH || decision.match.disposition == CaptureDisposition.MUTE
        }
    if (!held) return null

    return when (val preview = evidence.newestPreview) {
        is NewestChatPreview.Text -> group.takeIf { exactGreeting.matches(preview.body.trim()) }
        NewestChatPreview.UncaptionedMedia -> group
        NewestChatPreview.OtherVisible, NewestChatPreview.Unavailable -> null
    }
}

private fun VerifiedChatEvidence.hasUsableChatContext(): Boolean =
    !isCall &&
        context != ChatContext.Unverified &&
        newestPreview != NewestChatPreview.Unavailable &&
        (newestPreview !is NewestChatPreview.Text || newestPreview.body.isNotBlank())

private fun ChatContext.Direct.exactPhoneTitle(): String? = phoneNumberTitle?.takeIf(canonicalPhoneNumber::matches)

/** Identity established by the source adapter for an observed group. */
fun VerifiedChatEvidence.verifiedGroupKey(): ChatGroupKey? {
    if (!hasUsableChatContext()) return null
    val group = context as? ChatContext.Group ?: return null
    val id = group.stableConversationId?.takeUnless(String::isBlank) ?: return null
    return ChatGroupKey(source, id)
}

fun VerifiedChatEvidence.verifiedSenderForContext(): VerifiedSenderId? {
    if (!hasUsableChatContext()) return null
    val sender = newestSender ?: return null
    val matchingScope =
        when (context) {
            is ChatContext.Direct -> sender.scope != SenderIdScope.GROUP
            is ChatContext.Group -> sender.scope != SenderIdScope.DIRECT
            ChatContext.Unverified -> false
        }
    if (!matchingScope) return null

    val phoneTitle = (context as? ChatContext.Direct)?.exactPhoneTitle()
    if (sender is VerifiedSenderId.ConfirmedPhone && phoneTitle != null && phoneTitle != sender.number) return null
    return sender
}
