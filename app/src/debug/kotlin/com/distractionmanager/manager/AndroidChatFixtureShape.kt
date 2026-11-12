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

@Suppress("DEPRECATION") // Read the explicit flag without guessing a group from the conversation title.
internal fun readAndroidChatFixtureShape(
    context: Context,
    notification: Notification,
): AndroidChatFixtureShape? {
    if (notification.flags and Notification.FLAG_GROUP_SUMMARY != 0) return null
    val parsed = readAndroidMessagingStyle(context, notification)
    if (parsed.incomplete) return null
    val style = parsed.style ?: return null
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
