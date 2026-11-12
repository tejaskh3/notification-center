package com.distractionmanager.manager.capture

import android.app.Notification
import android.os.Bundle
import android.os.Process
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.distractionmanager.domain.capture.AllowKind
import com.distractionmanager.domain.capture.AllowMatch
import com.distractionmanager.domain.capture.CapturePolicyInput
import com.distractionmanager.domain.capture.DeliveryMode
import com.distractionmanager.domain.capture.DeliveryModeRule
import com.distractionmanager.domain.capture.SourceSafetyContext
import com.distractionmanager.manager.DistractionManagerApplication
import com.distractionmanager.manager.platform.sourceProfileId
import com.distractionmanager.manager.rules.AppSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.time.Instant
import java.util.UUID

/** Main-thread listener session, independent of the optional Insights counting opt-in. */
internal class MuteNotificationCapture(
    private val listener: NotificationListenerService,
    private val application: DistractionManagerApplication,
    private val scope: CoroutineScope,
) {
    private var connection: Any? = null
    private val baseline = mutableSetOf<String>()
    private val latest = mutableMapOf<String, Any>()
    private val observed = mutableMapOf<String, Snapshot>()
    private var pending = 0

    fun connected() {
        disconnected()
        val active =
            try {
                listener.activeNotifications
            } catch (_: SecurityException) {
                null
            } ?: return
        baseline.addAll(active.map { it.key })
        connection = Any()
    }

    fun disconnected() {
        connection = null
        baseline.clear()
        latest.clear()
        observed.clear()
    }

    fun removed(posted: StatusBarNotification) {
        // A removal is not proof that this listener was the actor. Never write confirmed holds.
        baseline.remove(posted.key)
        latest.remove(posted.key)
        observed.remove(posted.key)
    }

    fun posted(posted: StatusBarNotification) {
        val session = connection ?: return
        if (posted.key in baseline || !application.writesAllowed()) return
        if (posted.user != Process.myUserHandle() || posted.packageName == listener.packageName) return
        val snapshot =
            try {
                snapshot(posted)
            } catch (_: RuntimeException) {
                null
            }
        if (snapshot != null && observed[posted.key] == snapshot) return
        // Invalidate older work even when this replacement cannot be captured.
        val token = Any()
        latest[posted.key] = token
        observed.remove(posted.key)
        if (pending >= 64 || snapshot == null) return
        observed[posted.key] = snapshot
        val source = snapshot.observation.source
        if (application.appRules.get(AppSource(source.packageName, source.profileId)).mode != DeliveryMode.MUTE) return
        val resetGeneration = application.resetGeneration
        pending++
        scope.launch {
            try {
                application.withLocalDataWrite(resetGeneration) {
                    // No release adapter can establish a verified person identity yet. Do not
                    // override a saved person exception using a display-name guess.
                    if (application.vipRules.rules(source.packageName, source.profileId).isNotEmpty()) return@withLocalDataWrite
                    captureMute(
                        policy = { policy(snapshot) },
                        save = { input ->
                            application.inboxStore.saveObservedHold(
                                snapshot.observation,
                                UUID.randomUUID().mostSignificantBits,
                                Instant.now(),
                                snapshot.content,
                                input,
                            )
                        },
                        isCurrent = {
                            connection === session &&
                                latest[posted.key] === token &&
                                application.resetGeneration == resetGeneration &&
                                application.writesAllowed() &&
                                listener.getActiveNotifications(arrayOf(posted.key))?.singleOrNull()?.let { snapshot(it) } == snapshot
                        },
                        dismiss = { MuteNotificationDismissal.request(listener, posted.key) },
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // An unavailable rule store or platform read must leave the original alone.
            } finally {
                pending--
                if (latest[posted.key] === token) latest.remove(posted.key)
            }
        }
    }

    private fun policy(snapshot: Snapshot): CapturePolicyInput {
        val source = snapshot.observation.source
        val settings = application.appRules.get(AppSource(source.packageName, source.profileId))
        return CapturePolicyInput(
            safety = snapshot.observation.safety,
            paused = application.pauseStore.activeUntil(Instant.now()) != null,
            allow = if (settings.alwaysAllow) AllowMatch(0, AllowKind.EXPLICIT) else null,
            appRule = DeliveryModeRule(0, settings.mode),
        )
    }

    @Suppress("DEPRECATION") // Bundle message arrays are available throughout the supported API range.
    private fun snapshot(posted: StatusBarNotification): Snapshot? {
        val notification = posted.notification
        val nonDismissible = Notification.FLAG_ONGOING_EVENT or Notification.FLAG_NO_CLEAR or Notification.FLAG_FOREGROUND_SERVICE
        if (notification.flags and nonDismissible != 0) return null
        val source =
            ObservedAlertSource(
                posted.packageName,
                sourceProfileId(listener, posted.user) ?: return null,
            )
        val observation =
            normalizeObservedAlert(listener, posted, mapOf(source to SourceSafetyContext.NO_CREDIBLE_SAFETY_SIGNAL)) ?: return null
        val extras = notification.extras ?: return null
        val texts =
            listOf(Notification.EXTRA_TEXT, Notification.EXTRA_BIG_TEXT).mapNotNull { extras.getCharSequence(it)?.toString() } +
                extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES).orEmpty().map { it.toString() } +
                listOf(Notification.EXTRA_HISTORIC_MESSAGES, Notification.EXTRA_MESSAGES).flatMap { key ->
                    extras.getParcelableArray(key).orEmpty().map { message ->
                        (message as? Bundle)?.getCharSequence("text")?.toString() ?: return null
                    }
                }
        if (texts.none(String::isNotBlank)) return null
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: posted.packageName
        return Snapshot(
            observation,
            ObservedInboxContent(title, texts.distinct().joinToString("\n"), sourceLabel = posted.packageName),
            notification.`when`,
            notification.flags,
            notification.category,
            notification.channelId,
        )
    }

    private data class Snapshot(
        val observation: AndroidObservedAlert,
        val content: ObservedInboxContent,
        val sourceWhen: Long,
        val flags: Int,
        val category: String?,
        val channel: String?,
    )
}

/** The only allowed release listener cancellation call; retained by R8 for artifact inspection. */
internal object MuteNotificationDismissal {
    fun request(
        listener: NotificationListenerService,
        key: String,
    ) {
        // Android is key-based: a source update can still race this final request.
        listener.cancelNotification(key)
    }
}
