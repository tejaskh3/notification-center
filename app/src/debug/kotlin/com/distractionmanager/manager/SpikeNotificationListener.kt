package com.distractionmanager.manager

import android.app.Notification
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import com.distractionmanager.domain.capture.RemovalReason
import com.distractionmanager.domain.capture.classifyRemovalEvidence
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

class SpikeNotificationListener : NotificationListenerService() {
    private val main = Handler(Looper.getMainLooper())
    private val worker = ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS, ArrayBlockingQueue(16))
    private var connection: Any? = null
    private var pendingCancellation: PendingCancellation? = null
    private var firstChatFixture: Notification? = null

    override fun onListenerConnected() {
        connection = Any()
        pendingCancellation = null
        firstChatFixture = null
        Log.i(TAG, "listener_connected")
    }

    override fun onListenerDisconnected() {
        connection = null
        pendingCancellation = null
        firstChatFixture = null
        Log.i(TAG, "listener_disconnected")
    }

    override fun onNotificationPosted(notification: StatusBarNotification) {
        val connectedSession = connection ?: return
        if (observeChatFixture(notification)) return
        val trial = notification.syntheticTrial() ?: return
        val key = notification.key
        val mode = currentMode()
        mark("callback", trial.id)
        try {
            worker.execute {
                val saved =
                    captureTrial(
                        trial,
                        mode,
                        save = { item, rollback ->
                            SpikeStore(applicationContext).use { it.save(item, rollback) }
                        },
                        saved = {
                            mark("commit", trial.id)
                            main.postDelayed(
                                {
                                    if (connection === connectedSession && currentMode() == mode) {
                                        cancelIfCurrent(key, trial)
                                    }
                                },
                                mode.cancellationDelayMillis,
                            )
                        },
                    )
                if (!saved) mark("left_to_android", trial.id)
            }
        } catch (_: RejectedExecutionException) {
            mark("left_to_android", trial.id)
        }
    }

    override fun onNotificationRemoved(
        notification: StatusBarNotification,
        rankingMap: RankingMap,
        reason: Int,
    ) {
        val trial = notification.syntheticTrial() ?: return
        mark("removed_reason_$reason", trial.id)
        val request = pendingCancellation
        val sameAlert = request?.key == notification.key && request.trial == trial
        val matchingRequest =
            request?.takeIf { sameAlert && SystemClock.elapsedRealtime() - it.requestedAt <= CORRELATION_WINDOW_MS }
        if (sameAlert) pendingCancellation = null
        val removalReason =
            if (reason == REASON_LISTENER_CANCEL) RemovalReason.SINGLE_LISTENER_DISMISSAL else RemovalReason.OTHER
        val evidence = classifyRemovalEvidence(removalReason, trial.id, matchingRequest?.trial?.id)
        mark("removal_evidence_${evidence.name}", trial.id)
    }

    override fun onDestroy() {
        connection = null
        pendingCancellation = null
        firstChatFixture = null
        worker.shutdownNow()
        super.onDestroy()
    }

    private fun observeChatFixture(posted: StatusBarNotification): Boolean {
        if (posted.packageName != SOURCE_PACKAGE || posted.user != Process.myUserHandle()) return false
        val notification = posted.notification
        if (notification.channelId != SOURCE_CHANNEL || posted.id != CHAT_NOTIFICATION_ID) return false
        when (notification.extras.getInt(CHAT_STEP_EXTRA, 0)) {
            1 -> {
                val shape = readAndroidChatFixtureShape(this, notification)
                firstChatFixture = notification.takeIf { shape != null }
                if (shape != null) Log.i(TAG, "chat_fixture_first $shape")
            }
            2 -> {
                val first = firstChatFixture
                firstChatFixture = null
                val comparison = first?.let { compareAndroidChatFixtures(this, it, notification) }
                if (comparison != null) Log.i(TAG, "chat_fixture_comparison $comparison")
            }
        }
        return true
    }

    private fun cancelIfCurrent(
        key: String,
        trial: SyntheticTrial,
    ) {
        try {
            val current = getActiveNotifications(arrayOf(key))?.singleOrNull()
            if (current?.syntheticTrial() != trial) {
                mark("cancel_skipped_stale", trial.id)
                return
            }

            // Android cancellation is key-based. A source update can still race this final request.
            pendingCancellation = PendingCancellation(key, trial, SystemClock.elapsedRealtime())
            mark("cancel_requested", trial.id)
            cancelNotification(key)
        } catch (_: SecurityException) {
            if (pendingCancellation?.trial == trial) pendingCancellation = null
            mark("cancel_unavailable", trial.id)
        }
    }

    private fun currentMode(): SpikeMode {
        val name = spikePreferences().getString(MODE_KEY, null)
        return SpikeMode.entries.firstOrNull { it.name == name } ?: SpikeMode.INSTANT
    }

    private fun StatusBarNotification.syntheticTrial(): SyntheticTrial? {
        if (packageName != SOURCE_PACKAGE || user != Process.myUserHandle()) return null
        if (notification.channelId != SOURCE_CHANNEL || id != SOURCE_NOTIFICATION_ID) return null
        val body = notification.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString() ?: return null
        val trialId =
            TRIAL_BODY
                .matchEntire(body)
                ?.groupValues
                ?.get(1)
                ?.toLongOrNull() ?: return null
        return SyntheticTrial(trialId, postTime)
    }

    private fun mark(
        event: String,
        trialId: Long,
    ) {
        Log.i(TAG, "$event trial=$trialId monotonicNs=${SystemClock.elapsedRealtimeNanos()}")
    }

    private data class PendingCancellation(
        val key: String,
        val trial: SyntheticTrial,
        val requestedAt: Long,
    )

    private companion object {
        const val TAG = "CaptureSpike"
        const val CORRELATION_WINDOW_MS = 5_000L
        const val SOURCE_CHANNEL = "audible_test"
        const val SOURCE_NOTIFICATION_ID = 1
        const val CHAT_NOTIFICATION_ID = 2
        const val CHAT_STEP_EXTRA = "com.distractionmanager.spikesource.CHAT_STEP"
        const val SOURCE_PACKAGE = "com.distractionmanager.spikesource"
        val TRIAL_BODY = Regex("Test trial ([0-9]{1,19})")
    }
}
