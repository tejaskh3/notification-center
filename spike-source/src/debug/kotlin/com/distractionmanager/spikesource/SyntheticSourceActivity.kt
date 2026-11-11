package com.distractionmanager.spikesource

import android.Manifest
import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.widget.Button
import android.widget.TextView

class SyntheticSourceActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private val delayedPost = Runnable { postTrial(requestPermission = false) }
    private lateinit var notifications: NotificationManager
    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_synthetic_source)
        status = findViewById(R.id.status)
        notifications = getSystemService(NotificationManager::class.java)
        createChannel()

        findViewById<Button>(R.id.post_now).setOnClickListener {
            handler.removeCallbacks(delayedPost)
            postTrial(requestPermission = true)
        }
        findViewById<Button>(R.id.post_later).setOnClickListener {
            handler.removeCallbacks(delayedPost)
            if (canPost(requestPermission = true)) {
                handler.postDelayed(delayedPost, LOCK_SCREEN_DELAY_MS)
                status.setText(R.string.scheduled)
            }
        }
        findViewById<Button>(R.id.clear_notification).setOnClickListener {
            handler.removeCallbacks(delayedPost)
            notifications.cancel(NOTIFICATION_ID)
            status.setText(R.string.cleared)
        }
        findViewById<Button>(R.id.channel_settings).setOnClickListener {
            startActivity(
                Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
                    .putExtra(Settings.EXTRA_CHANNEL_ID, CHANNEL_ID),
            )
        }
    }

    override fun onDestroy() {
        handler.removeCallbacks(delayedPost)
        super.onDestroy()
    }

    private fun createChannel() {
        val channel = NotificationChannel(CHANNEL_ID, getString(R.string.channel_name), NotificationManager.IMPORTANCE_HIGH)
        channel.enableVibration(true)
        channel.setSound(
            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION),
            AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).build(),
        )
        notifications.createNotificationChannel(channel)
    }

    private fun canPost(requestPermission: Boolean): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            status.setText(R.string.notification_permission_needed)
            if (requestPermission) {
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), POST_PERMISSION_REQUEST)
            }
            return false
        }
        if (!notifications.areNotificationsEnabled() ||
            notifications.getNotificationChannel(CHANNEL_ID).importance == NotificationManager.IMPORTANCE_NONE
        ) {
            status.setText(R.string.notification_blocked)
            return false
        }
        return true
    }

    private fun postTrial(requestPermission: Boolean) {
        if (!canPost(requestPermission)) return

        val trialId = SystemClock.elapsedRealtimeNanos().toString()
        val notification =
            Notification
                .Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_test_notification)
                .setContentTitle(getString(R.string.notification_title))
                .setContentText(getString(R.string.notification_body, trialId))
                .build()
        notifications.notify(NOTIFICATION_ID, notification)
        status.text = getString(R.string.posted, trialId)
    }

    private companion object {
        const val CHANNEL_ID = "audible_test"
        const val NOTIFICATION_ID = 1
        const val POST_PERMISSION_REQUEST = 1
        const val LOCK_SCREEN_DELAY_MS = 10_000L
    }
}
