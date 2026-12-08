package com.distractionmanager.manager.setup

import android.app.Notification
import android.content.pm.PackageManager
import android.database.SQLException
import android.os.Process
import android.os.SystemClock
import android.os.UserHandle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.distractionmanager.domain.capture.CountedNotificationKey
import com.distractionmanager.domain.capture.NotificationCountObservation
import com.distractionmanager.domain.capture.NotificationCountSource
import com.distractionmanager.manager.DistractionManagerApplication
import com.distractionmanager.manager.capture.NotificationCountSession
import com.distractionmanager.manager.capture.PostedNotificationMetadata
import com.distractionmanager.manager.capture.readMirroredNotification
import com.distractionmanager.manager.capture.saveMirroredNotification
import com.distractionmanager.manager.platform.sourceProfileId
import com.distractionmanager.manager.storage.NotificationCountWriteResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.time.LocalDate

class AccessStatusNotificationListener : NotificationListenerService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val managerApplication get() = application as DistractionManagerApplication
    private var listenerConnected = false
    private var session: Session? = null
    private var sessionJob: Job? = null
    private val recentContent =
        object : LinkedHashMap<String, Int>(MAX_RECENT_CONTENT, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Int>?) = size > MAX_RECENT_CONTENT
        }

    override fun onCreate() {
        super.onCreate()
        scope.launch {
            combine(managerApplication.setupStore.notificationCounts, managerApplication.resetStatus) { _, _ -> Unit }
                .collect { refreshSession() }
        }
    }

    override fun onListenerConnected() {
        listenerConnected = true
        connection.value = true
        stopSession()
        refreshSession()
        mirrorActiveNotifications()
    }

    override fun onListenerDisconnected() {
        recordInterruption(LocalDate.now())
        listenerConnected = false
        connection.value = false
        stopSession()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        enqueue(sbn, removed = false)
        mirror(sbn)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        enqueue(sbn, removed = true)
    }

    override fun onDestroy() {
        if (listenerConnected) recordInterruption(LocalDate.now())
        listenerConnected = false
        connection.value = false
        stopSession()
        scope.cancel()
        super.onDestroy()
    }

    private fun enqueue(
        posted: StatusBarNotification,
        removed: Boolean,
    ) {
        val current = session
        val identity = observationIdentity()
        if (identity == null || current == null || current.identity != identity) {
            // If the baseline must be rebuilt, the triggering callback has uncertain freshness.
            if (identity != null && !removed) recordInterruption(LocalDate.now())
            refreshSession(identity)
            return
        }
        val metadata = readNotificationCountMetadata(posted, packageName, current.profileId) ?: return
        val event = Event(metadata, removed, LocalDate.now(), SystemClock.elapsedRealtime())
        if (current.events.trySend(event).isFailure) {
            recordInterruption(event.localDate)
            stopSession()
        }
    }

    private fun refreshSession(identity: SessionIdentity? = observationIdentity()) {
        if (identity != null && session?.identity == identity) return
        stopSession()
        if (identity == null) return

        val profileId = sourceProfileId(this, Process.myUserHandle())
        val active =
            try {
                if (profileId == null) null else activeNotifications
            } catch (_: SecurityException) {
                null
            }
        if (profileId == null || active == null) {
            recordInterruption(LocalDate.now())
            return
        }
        val baseline = active.mapNotNull { readNotificationCountMetadata(it, packageName, profileId) }
        val tracker = NotificationCountSession(packageName, baseline, LocalDate.now(), SystemClock.elapsedRealtime())
        val current = Session(identity, profileId, Channel(capacity = MAX_PENDING_OBSERVATIONS))
        session = current
        counting.value = true
        sessionJob = scope.launch { consume(current, tracker) }
    }

    private suspend fun consume(
        current: Session,
        tracker: NotificationCountSession,
    ) {
        try {
            for (event in current.events) {
                if (!isCurrent(current)) return
                if (event.removed) {
                    tracker.removed(event.metadata, event.elapsedMillis)
                    continue
                }
                val increments = tracker.posted(event.metadata, event.localDate, event.elapsedMillis)
                if (increments.isEmpty()) continue

                val result =
                    managerApplication.withLocalDataWrite(current.identity.resetGeneration) {
                        if (!isCurrent(current)) return@withLocalDataWrite null
                        val store = managerApplication.notificationCountStore
                        val revision = store.revision()
                        if (!isCurrent(current)) return@withLocalDataWrite null
                        store.record(revision, increments)
                    }
                if (result != NotificationCountWriteResult.APPLIED) {
                    if (isCurrent(current)) recordInterruption(event.localDate)
                    return
                }
            }
        } catch (_: SQLException) {
            if (isCurrent(current)) recordInterruption(LocalDate.now())
            // Dropped observations are left unknown. Reconnect from the next active baseline.
        } finally {
            if (session === current) stopSession()
        }
    }

    private fun mirrorActiveNotifications() {
        val active =
            try {
                activeNotifications
            } catch (_: SecurityException) {
                null
            }
        active?.forEach(::mirror)
    }

    /** Saves a copy of the notification in the Inbox. The original stays in Android's shade. */
    private fun mirror(posted: StatusBarNotification) {
        if (!listenerConnected || !managerApplication.writesAllowed()) return
        if (!managerApplication.setupStore.saveAllNotifications.value) return
        if (posted.user != Process.myUserHandle()) return
        val mirrored = readMirroredNotification(posted, packageName) ?: return
        // Progress-like updates repost the same text under one key. Keep only changed content.
        val contentHash = (mirrored.title + '\u0000' + mirrored.text.orEmpty()).hashCode()
        if (recentContent.put(mirrored.key, contentHash) == contentHash) return
        val profileId = sourceProfileId(this, posted.user) ?: return
        val generation = managerApplication.resetGeneration
        val label = appLabel(mirrored.packageName)
        scope.launch(Dispatchers.IO) {
            try {
                managerApplication.withLocalDataWrite(generation) {
                    managerApplication.inboxStore.saveMirroredNotification(mirrored, profileId, label, System.currentTimeMillis())
                }
            } catch (_: SQLException) {
                // The original notification is untouched, so a failed copy loses nothing Android shows.
            }
        }
    }

    private fun appLabel(sourcePackage: String): String? =
        try {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(sourcePackage, 0)).toString()
        } catch (_: PackageManager.NameNotFoundException) {
            null
        }

    private fun recordInterruption(date: LocalDate) {
        if (managerApplication.writesAllowed()) managerApplication.setupStore.recordCountInterruption(date)
    }

    private fun stopSession() {
        val previous = session
        session = null
        counting.value = false
        previous?.events?.cancel()
        sessionJob?.cancel()
        sessionJob = null
    }

    private fun isCurrent(current: Session): Boolean = session === current && current.identity == observationIdentity()

    private fun observationIdentity(): SessionIdentity? {
        if (!listenerConnected || !managerApplication.writesAllowed()) return null
        val preference = managerApplication.setupStore.notificationCounts.value
        if (!preference.enabled) return null
        if (!hasNotificationListenerAccess()) return null
        return SessionIdentity(managerApplication.resetGeneration, preference.revision)
    }

    private data class SessionIdentity(
        val resetGeneration: Long,
        val optInRevision: Long,
    )

    private class Session(
        val identity: SessionIdentity,
        val profileId: Int,
        val events: Channel<Event>,
    )

    private data class Event(
        val metadata: PostedNotificationMetadata,
        val removed: Boolean,
        val localDate: LocalDate,
        val elapsedMillis: Long,
    )

    companion object {
        private const val MAX_PENDING_OBSERVATIONS = 64
        private const val MAX_RECENT_CONTENT = 256
        private val connection = MutableStateFlow(false)
        internal val connected = connection.asStateFlow()
        private val counting = MutableStateFlow(false)
        internal val countingActive = counting.asStateFlow()
    }
}

internal fun readNotificationCountMetadata(
    posted: StatusBarNotification,
    ownPackage: String,
    profileId: Int,
    currentUser: UserHandle = Process.myUserHandle(),
): PostedNotificationMetadata? {
    if (posted.user != currentUser || posted.packageName == ownPackage) return null
    val source = NotificationCountSource(posted.packageName, profileId.toLong())
    val key = CountedNotificationKey(source, posted.key)
    val summary = posted.notification.flags and Notification.FLAG_GROUP_SUMMARY != 0
    return PostedNotificationMetadata(NotificationCountObservation(key, isGroupSummary = summary), posted.postTime)
}
