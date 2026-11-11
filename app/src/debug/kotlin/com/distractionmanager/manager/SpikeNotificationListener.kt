package com.distractionmanager.manager

import android.app.Notification
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

class SpikeNotificationListener : NotificationListenerService() {
    private val main = Handler(Looper.getMainLooper())
    private val worker = ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS, ArrayBlockingQueue(16))
    private var connection: Any? = null

    override fun onListenerConnected() {
        connection = Any()
        Log.i(TAG, "listener_connected")
    }

    override fun onListenerDisconnected() {
        connection = null
        Log.i(TAG, "listener_disconnected")
    }

    override fun onNotificationPosted(notification: StatusBarNotification) {
        val connectedSession = connection ?: return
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
    }

    override fun onDestroy() {
        connection = null
        worker.shutdownNow()
        super.onDestroy()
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
            mark("cancel_requested", trial.id)
            cancelNotification(key)
        } catch (_: SecurityException) {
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

    private companion object {
        const val TAG = "CaptureSpike"
        const val SOURCE_CHANNEL = "audible_test"
        const val SOURCE_NOTIFICATION_ID = 1
        const val SOURCE_PACKAGE = "com.distractionmanager.spikesource"
        val TRIAL_BODY = Regex("Test trial ([0-9]{1,19})")
    }
}
