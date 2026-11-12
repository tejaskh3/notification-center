package com.distractionmanager.manager.capture

import android.app.Notification
import android.content.Context
import android.os.BadParcelableException
import android.os.Bundle

internal data class AndroidMessagingStyle(
    val style: Notification.MessagingStyle? = null,
    val incomplete: Boolean = false,
)

@Suppress("DEPRECATION") // Array lengths detect silently skipped message bundles on API 28 onward.
internal fun readAndroidMessagingStyle(
    context: Context,
    notification: Notification,
    extras: Bundle = notification.extras ?: Bundle.EMPTY,
): AndroidMessagingStyle =
    try {
        if (!extras.containsKey(Notification.EXTRA_MESSAGES) &&
            !extras.containsKey(Notification.EXTRA_HISTORIC_MESSAGES) &&
            extras.getString(Notification.EXTRA_TEMPLATE) != Notification.MessagingStyle::class.java.name
        ) {
            AndroidMessagingStyle()
        } else {
            val current = extras.getParcelableArray(Notification.EXTRA_MESSAGES)
            val history = extras.getParcelableArray(Notification.EXTRA_HISTORIC_MESSAGES)
            val style = Notification.Builder.recoverBuilder(context, notification.clone()).style as? Notification.MessagingStyle
            val incomplete =
                style == null ||
                    current.isNullOrEmpty() ||
                    style.messages.size != current.size ||
                    (extras.containsKey(Notification.EXTRA_HISTORIC_MESSAGES) && history == null) ||
                    style.historicMessages.size != (history?.size ?: 0)
            AndroidMessagingStyle(style, incomplete)
        }
    } catch (_: BadParcelableException) {
        AndroidMessagingStyle(incomplete = true)
    } catch (_: ClassCastException) {
        AndroidMessagingStyle(incomplete = true)
    } catch (_: IllegalArgumentException) {
        AndroidMessagingStyle(incomplete = true)
    }
