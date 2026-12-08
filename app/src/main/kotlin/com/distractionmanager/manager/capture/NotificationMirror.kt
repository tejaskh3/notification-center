package com.distractionmanager.manager.capture

import android.app.Notification
import android.os.BadParcelableException
import android.os.Bundle
import android.service.notification.StatusBarNotification
import com.distractionmanager.domain.capture.CaptureDisposition
import com.distractionmanager.manager.storage.InboxEntry
import com.distractionmanager.manager.storage.InboxStore

/** Reason stored on Inbox rows that are copies. Android still shows and owns the original alert. */
internal const val SAVED_COPY_REASON = "SAVED_COPY"

internal data class MirroredNotification(
    val packageName: String,
    val key: String,
    val postedAtMillis: Long,
    val title: String,
    val text: String?,
)

/**
 * Reads what a person would see in the shade. Ongoing, foreground-service, progress and group
 * summary notifications are skipped: they are status, not messages, and would flood the Inbox.
 */
internal fun readMirroredNotification(
    posted: StatusBarNotification,
    ownPackage: String,
): MirroredNotification? {
    if (posted.packageName == ownPackage) return null
    val notification = posted.notification ?: return null
    val flags = notification.flags
    if (flags and (Notification.FLAG_ONGOING_EVENT or Notification.FLAG_FOREGROUND_SERVICE or Notification.FLAG_GROUP_SUMMARY) != 0) {
        return null
    }
    if (notification.category in SKIPPED_CATEGORIES) return null
    val extras = notification.extras ?: return null
    val title =
        try {
            extras.text(Notification.EXTRA_TITLE_BIG) ?: extras.text(Notification.EXTRA_TITLE)
                ?: extras.text(Notification.EXTRA_CONVERSATION_TITLE)
        } catch (_: BadParcelableException) {
            return null
        }
    val body =
        try {
            extras.text(Notification.EXTRA_BIG_TEXT)
                ?: extras.text(Notification.EXTRA_TEXT)
                ?: extras.lines()
        } catch (_: BadParcelableException) {
            return null
        }
    if (title.isNullOrBlank() && body.isNullOrBlank()) return null
    return MirroredNotification(
        packageName = posted.packageName,
        key = posted.key,
        postedAtMillis = posted.postTime,
        title = title?.takeIf(String::isNotBlank) ?: body.orEmpty().take(MAX_TITLE_LENGTH),
        text = body?.takeIf { it.isNotBlank() && it != title },
    )
}

/** Saves one copy per Android post. A repost with the same key and post time is ignored by the Inbox. */
internal suspend fun InboxStore.saveMirroredNotification(
    mirrored: MirroredNotification,
    profileId: Int,
    sourceLabel: String?,
    savedAtMillis: Long,
): Long? =
    save(
        InboxEntry(
            sourcePackage = mirrored.packageName,
            profileId = profileId,
            sourceKey = mirrored.key,
            generation = mirrored.postedAtMillis,
            postedAtMillis = mirrored.postedAtMillis,
            savedAtMillis = savedAtMillis,
            title = mirrored.title,
            preview = mirrored.text,
            reason = SAVED_COPY_REASON,
            ordinaryDisposition = CaptureDisposition.INSTANT.name,
            sourceLabel = sourceLabel,
        ),
    )

@Suppress("DEPRECATION") // Typed getters log and return null for the wrong type; this treats it as missing.
private fun Bundle.text(key: String): String? = (get(key) as? CharSequence)?.toString()?.trim()?.takeIf(String::isNotEmpty)

@Suppress("DEPRECATION")
private fun Bundle.lines(): String? =
    (get(Notification.EXTRA_TEXT_LINES) as? Array<*>)
        ?.filterIsInstance<CharSequence>()
        ?.joinToString("\n")
        ?.trim()
        ?.takeIf(String::isNotEmpty)

private const val MAX_TITLE_LENGTH = 80

private val SKIPPED_CATEGORIES =
    setOf(
        Notification.CATEGORY_PROGRESS,
        Notification.CATEGORY_SERVICE,
        Notification.CATEGORY_TRANSPORT,
        Notification.CATEGORY_SYSTEM,
    )
