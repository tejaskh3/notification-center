package com.distractionmanager.manager

import android.app.AppOpsManager
import android.app.NotificationManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.distractionmanager.manager.setup.AccessScreen
import com.distractionmanager.manager.setup.AccessStatusNotificationListener
import com.distractionmanager.manager.setup.notificationAccessStatus

class MainActivity : ComponentActivity() {
    private val preferences by lazy { getSharedPreferences("setup", MODE_PRIVATE) }
    private var notificationGranted by mutableStateOf(false)
    private var usageGranted by mutableStateOf(false)
    private var manualSelected by mutableStateOf(false)
    private var notificationSettingsUnavailable by mutableStateOf(false)
    private var usageSettingsUnavailable by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        manualSelected = preferences.getBoolean(MANUAL_CHECKING_KEY, false)
        setContent {
            val connected by AccessStatusNotificationListener.connected.collectAsStateWithLifecycle()
            LaunchedEffect(connected) {
                refreshNotificationGrant()
            }
            AccessScreen(
                notificationStatus = notificationAccessStatus(notificationGranted, connected),
                usageGranted = usageGranted,
                manualSelected = manualSelected,
                notificationSettingsUnavailable = notificationSettingsUnavailable,
                usageSettingsUnavailable = usageSettingsUnavailable,
                openNotificationSettings = {
                    notificationSettingsUnavailable = !openSettings(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                },
                openUsageSettings = {
                    usageSettingsUnavailable = !openSettings(Settings.ACTION_USAGE_ACCESS_SETTINGS)
                },
                selectManual = {
                    preferences.edit().putBoolean(MANUAL_CHECKING_KEY, true).apply()
                    manualSelected = true
                },
            )
        }
    }

    override fun onResume() {
        super.onResume()
        refreshNotificationGrant()
        usageGranted = hasUsageAccess()
    }

    private fun refreshNotificationGrant() {
        val manager = getSystemService(NotificationManager::class.java)
        val component = ComponentName(this, AccessStatusNotificationListener::class.java)
        notificationGranted = manager?.isNotificationListenerAccessGranted(component) == true
    }

    @Suppress("DEPRECATION")
    private fun hasUsageAccess(): Boolean {
        val ops = getSystemService(AppOpsManager::class.java) ?: return false
        val operation = AppOpsManager.OPSTR_GET_USAGE_STATS
        val mode =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ops.unsafeCheckOpNoThrow(operation, Process.myUid(), packageName)
            } else {
                ops.checkOpNoThrow(operation, Process.myUid(), packageName)
            }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    private fun openSettings(action: String): Boolean =
        try {
            startActivity(Intent(action))
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: SecurityException) {
            false
        }

    private companion object {
        const val MANUAL_CHECKING_KEY = "manual_checking"
    }
}
