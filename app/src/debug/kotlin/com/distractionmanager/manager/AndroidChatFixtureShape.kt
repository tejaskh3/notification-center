package com.distractionmanager.manager

import android.app.Notification
import android.content.Context
import com.distractionmanager.manager.capture.readAndroidMessagingStyle

/** Field presence for a controlled fixture. The recorded shape carries no message or identity values. */
internal data class AndroidChatFixtureShape(
    val currentMessageCount: Int,
    val historicMessageCount: Int,
    val explicitGroup: Boolean?,
    val hasShortcut: Boolean,
    val lastCurrentHasText: Boolean,
    val lastCurrentHasSenderKey: Boolean,
    val lastCurrentHasSenderUri: Boolean,
    val lastCurrentHasAttachment: Boolean,
)

internal enum class ChatFixtureFieldRelation {
    SAME,
    DIFFERENT,
    UNAVAILABLE,
}

/** Equality alone is a fixture observation. Source, profile and account boundaries need separate evidence. */
internal data class AndroidChatFixtureComparison(
    val shortcut: ChatFixtureFieldRelation,
    val lastCurrentSenderKey: ChatFixtureFieldRelation,
    val lastCurrentSenderUri: ChatFixtureFieldRelation,
)

internal fun compareAndroidChatFixtures(
    context: Context,
    first: Notification,
    second: Notification,
): AndroidChatFixtureComparison? {
    val firstMessage = readCompleteMessagingFixture(context, first)?.messages?.lastOrNull() ?: return null
    val secondMessage = readCompleteMessagingFixture(context, second)?.messages?.lastOrNull() ?: return null
    return AndroidChatFixtureComparison(
        shortcut = compareFixtureField(first.shortcutId, second.shortcutId),
        lastCurrentSenderKey = compareFixtureField(firstMessage.senderPerson?.key, secondMessage.senderPerson?.key),
        lastCurrentSenderUri = compareFixtureField(firstMessage.senderPerson?.uri, secondMessage.senderPerson?.uri),
    )
}

private fun compareFixtureField(
    first: String?,
    second: String?,
): ChatFixtureFieldRelation =
    when {
        first.isNullOrBlank() || second.isNullOrBlank() -> ChatFixtureFieldRelation.UNAVAILABLE
        first == second -> ChatFixtureFieldRelation.SAME
        else -> ChatFixtureFieldRelation.DIFFERENT
    }

@Suppress("DEPRECATION") // Read the explicit flag without guessing a group from the conversation title.
internal fun readAndroidChatFixtureShape(
    context: Context,
    notification: Notification,
): AndroidChatFixtureShape? {
    val style = readCompleteMessagingFixture(context, notification) ?: return null
    val last = style.messages.lastOrNull() ?: return null
    return AndroidChatFixtureShape(
        currentMessageCount = style.messages.size,
        historicMessageCount = style.historicMessages.size,
        explicitGroup = notification.extras?.get(Notification.EXTRA_IS_GROUP_CONVERSATION) as? Boolean,
        hasShortcut = !notification.shortcutId.isNullOrBlank(),
        lastCurrentHasText = !last.text.isNullOrBlank(),
        lastCurrentHasSenderKey = !last.senderPerson?.key.isNullOrBlank(),
        lastCurrentHasSenderUri = !last.senderPerson?.uri.isNullOrBlank(),
        lastCurrentHasAttachment = last.dataUri != null && !last.dataMimeType.isNullOrBlank(),
    )
}

private fun readCompleteMessagingFixture(
    context: Context,
    notification: Notification,
): Notification.MessagingStyle? {
    if (notification.flags and Notification.FLAG_GROUP_SUMMARY != 0) return null
    val parsed = readAndroidMessagingStyle(context, notification)
    return parsed.style.takeUnless { parsed.incomplete }
}
