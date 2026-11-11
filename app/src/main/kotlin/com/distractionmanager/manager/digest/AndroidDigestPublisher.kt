package com.distractionmanager.manager.digest

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import com.distractionmanager.manager.MainActivity
import com.distractionmanager.manager.R
import com.distractionmanager.manager.storage.DigestClaimResult

internal const val ACTION_OPEN_DIGEST_INBOX = "com.distractionmanager.manager.action.OPEN_DIGEST_INBOX"
internal const val DIGEST_CHANNEL_ID = "scheduled_digests"
private const val DIGEST_NOTIFICATION_ID = 1
private const val DIGEST_TAG_PREFIX = "digest:"

internal enum class DigestPostingGate {
    ALLOWED,
    PERMISSION_DENIED,
    APP_NOTIFICATIONS_BLOCKED,
    CHANNEL_UNAVAILABLE,
    CHANNEL_BLOCKED,
    SERVICE_UNAVAILABLE,
}

internal sealed interface DigestPostResult {
    data object Requested : DigestPostResult

    data class Blocked(
        val gate: DigestPostingGate,
    ) : DigestPostResult

    data object RejectedAfterPreflight : DigestPostResult
}

internal class AndroidDigestPublisher(
    context: Context,
) {
    private val context = context.applicationContext
    private val manager get() = context.getSystemService(NotificationManager::class.java)

    /** Call only from explicit scheduled-digest setup. Posting and preflight never create a channel. */
    fun createChannelForOptIn() {
        manager?.createNotificationChannel(
            NotificationChannel(
                DIGEST_CHANNEL_ID,
                context.getString(R.string.digest_channel_name),
                NotificationManager.IMPORTANCE_DEFAULT,
            ),
        )
    }

    /** Check before claiming so known denial leaves every eligible item pending. */
    fun canPost(): DigestPostingGate = postingGate(manager)

    /**
     * Call once with the ready result of the durable slot claim. A request can race OS settings.
     * The opt-in integration will declare the permission. Until then the runtime gate denies
     * all API 33+ posting even if this standalone adapter is called directly.
     */
    @SuppressLint("MissingPermission", "NotificationPermission")
    fun post(claim: DigestClaimResult.Ready): DigestPostResult {
        require(claim.attemptId > 0 && claim.itemCount > 0) { "Posting requires a nonempty digest claim" }
        val notificationManager = manager ?: return DigestPostResult.Blocked(DigestPostingGate.SERVICE_UNAVAILABLE)
        val gate = postingGate(notificationManager)
        if (gate != DigestPostingGate.ALLOWED) return DigestPostResult.Blocked(gate)

        val summary = buildDigestSummary(context, claim.itemCount)
        return try {
            notificationManager.notify(digestNotificationTag(claim.attemptId), DIGEST_NOTIFICATION_ID, summary)
            DigestPostResult.Requested
        } catch (_: SecurityException) {
            DigestPostResult.RejectedAfterPreflight
        }
    }

    fun cancelSummaries() {
        val notificationManager = manager ?: return
        for (active in notificationManager.activeNotifications) {
            if (active.id == DIGEST_NOTIFICATION_ID &&
                active.notification.channelId == DIGEST_CHANNEL_ID &&
                active.tag?.startsWith(DIGEST_TAG_PREFIX) == true
            ) {
                notificationManager.cancel(active.tag, active.id)
            }
        }
    }

    private fun postingGate(manager: NotificationManager?): DigestPostingGate {
        if (manager == null) return DigestPostingGate.SERVICE_UNAVAILABLE
        val hasPermission =
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        return digestPostingGate(
            hasPermission,
            manager.areNotificationsEnabled(),
            manager.getNotificationChannel(DIGEST_CHANNEL_ID)?.importance,
        )
    }
}

internal fun digestPostingGate(
    hasPermission: Boolean,
    appNotificationsEnabled: Boolean,
    channelImportance: Int?,
): DigestPostingGate =
    when {
        !hasPermission -> DigestPostingGate.PERMISSION_DENIED
        !appNotificationsEnabled -> DigestPostingGate.APP_NOTIFICATIONS_BLOCKED
        channelImportance == null || channelImportance == NotificationManager.IMPORTANCE_UNSPECIFIED ->
            DigestPostingGate.CHANNEL_UNAVAILABLE
        channelImportance == NotificationManager.IMPORTANCE_NONE -> DigestPostingGate.CHANNEL_BLOCKED
        else -> DigestPostingGate.ALLOWED
    }

internal fun digestNotificationTag(attemptId: Long): String = "$DIGEST_TAG_PREFIX$attemptId"

internal fun digestInboxIntent(context: Context): Intent =
    Intent(context, MainActivity::class.java)
        .setAction(ACTION_OPEN_DIGEST_INBOX)
        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)

internal fun buildDigestSummary(
    context: Context,
    itemCount: Int,
): Notification {
    require(itemCount > 0) { "An empty digest has no summary" }
    val openInbox = PendingIntent.getActivity(context, 0, digestInboxIntent(context), PendingIntent.FLAG_IMMUTABLE)
    return Notification
        .Builder(context, DIGEST_CHANNEL_ID)
        .setSmallIcon(R.drawable.ic_digest)
        .setContentTitle(context.getString(R.string.digest_summary_title))
        .setContentText(context.resources.getQuantityString(R.plurals.digest_waiting_count, itemCount, itemCount))
        .setContentIntent(openInbox)
        .setAutoCancel(true)
        .setOnlyAlertOnce(true)
        .setVisibility(Notification.VISIBILITY_PRIVATE)
        .setShowWhen(false)
        .build()
}
