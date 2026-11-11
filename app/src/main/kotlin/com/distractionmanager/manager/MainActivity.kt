package com.distractionmanager.manager

import android.app.AppOpsManager
import android.app.NotificationManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.database.sqlite.SQLiteException
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.distractionmanager.manager.digest.ACTION_OPEN_DIGEST_INBOX
import com.distractionmanager.manager.focus.FocusScheduleScreen
import com.distractionmanager.manager.inbox.InboxRoute
import com.distractionmanager.manager.insights.InsightsRoute
import com.distractionmanager.manager.rules.AppRuleStore
import com.distractionmanager.manager.rules.AppRulesScreen
import com.distractionmanager.manager.setup.AccessScreen
import com.distractionmanager.manager.setup.AccessStatusNotificationListener
import com.distractionmanager.manager.setup.ManagerTheme
import com.distractionmanager.manager.setup.notificationAccessStatus
import com.distractionmanager.manager.storage.DigestClockStore
import com.distractionmanager.manager.storage.FocusScheduleStore
import com.distractionmanager.manager.storage.InboxStore
import kotlinx.coroutines.launch
import java.time.Duration

class MainActivity : ComponentActivity() {
    private val preferences by lazy { getSharedPreferences("setup", MODE_PRIVATE) }
    private val managerApplication get() = application as DistractionManagerApplication
    private val inboxStore by lazy { InboxStore(managerApplication.database.inboxDao()) }
    private val appRules by lazy { AppRuleStore(applicationContext) }
    private val focusSchedules by lazy {
        val database = (application as DistractionManagerApplication).database
        FocusScheduleStore(database, DigestClockStore(database, Duration.ofSeconds(2)))
    }
    private var showingFocus by mutableStateOf(false)
    private var showingRules by mutableStateOf(false)
    private var showingAccess by mutableStateOf(true)
    private var showingInsights by mutableStateOf(false)
    private var resumeRevision by mutableIntStateOf(0)
    private var usageRevision by mutableIntStateOf(0)
    private var notificationGranted by mutableStateOf(false)
    private var usageGranted by mutableStateOf(false)
    private var manualSelected by mutableStateOf(false)
    private var notificationSettingsUnavailable by mutableStateOf(false)
    private var usageSettingsUnavailable by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        manualSelected = preferences.getBoolean(MANUAL_CHECKING_KEY, false)
        showingAccess = savedInstanceState?.getBoolean(SHOWING_ACCESS_KEY, !manualSelected) ?: !manualSelected
        showingFocus = savedInstanceState?.getBoolean(SHOWING_FOCUS_KEY) ?: false
        showingRules = savedInstanceState?.getBoolean(SHOWING_RULES_KEY) ?: false
        showingInsights = savedInstanceState?.getBoolean(SHOWING_INSIGHTS_KEY) == true
        if (savedInstanceState == null) openInboxFromDigest(intent)
        setContent {
            val inboxState = rememberSaveableStateHolder()
            ManagerTheme {
                if (showingAccess) {
                    val connected by AccessStatusNotificationListener.connected.collectAsStateWithLifecycle()
                    LaunchedEffect(connected) {
                        refreshNotificationGrant()
                    }
                    BackHandler(enabled = manualSelected) { showingAccess = false }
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
                            showingAccess = false
                        },
                        backToInbox = { showingAccess = false },
                        openFocusSchedules = {
                            showingAccess = false
                            showingFocus = true
                        },
                        deleteSavedData = managerApplication::deleteSavedData,
                    )
                } else if (showingFocus) {
                    BackHandler { showingFocus = false }
                    FocusScheduleScreen(focusSchedules, inboxStore, appRules, resumeRevision, back = { showingFocus = false })
                } else if (showingRules) {
                    BackHandler { showingRules = false }
                    AppRulesScreen(inboxStore, appRules, resumeRevision, backToInbox = { showingRules = false })
                } else if (showingInsights) {
                    BackHandler { showingInsights = false }
                    InsightsRoute(
                        store = managerApplication.usageStore,
                        refreshRevision = usageRevision,
                        usageGranted = usageGranted,
                        usageSettingsUnavailable = usageSettingsUnavailable,
                        openUsageSettings = {
                            usageSettingsUnavailable = !openSettings(Settings.ACTION_USAGE_ACCESS_SETTINGS)
                        },
                        backToInbox = { showingInsights = false },
                    )
                } else {
                    inboxState.SaveableStateProvider("inbox") {
                        InboxRoute(
                            store = inboxStore,
                            resumeRevision = resumeRevision,
                            openAccessSettings = { showingAccess = true },
                            openSource = { entry -> managerApplication.sourceLauncher.open(this@MainActivity, entry) },
                            openAppRules = { showingRules = true },
                            openInsights = { showingInsights = true },
                        )
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openInboxFromDigest(intent)
    }

    private fun openInboxFromDigest(intent: Intent?) {
        if (intent?.action != ACTION_OPEN_DIGEST_INBOX || !manualSelected) return
        showingAccess = false
        showingFocus = false
        showingRules = false
        showingInsights = false
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean(SHOWING_ACCESS_KEY, showingAccess)
        outState.putBoolean(SHOWING_FOCUS_KEY, showingFocus)
        outState.putBoolean(SHOWING_RULES_KEY, showingRules)
        outState.putBoolean(SHOWING_INSIGHTS_KEY, showingInsights)
        super.onSaveInstanceState(outState)
    }

    override fun onResume() {
        super.onResume()
        refreshNotificationGrant()
        usageGranted = hasUsageAccess()
        resumeRevision++
        lifecycleScope.launch {
            try {
                managerApplication.usageCollector.refresh()
            } catch (_: SQLiteException) {
                // Usage is optional. A failed refresh must not prevent opening the inbox.
            } finally {
                usageRevision++
            }
        }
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
        const val SHOWING_FOCUS_KEY = "showing_focus"
        const val SHOWING_RULES_KEY = "showing_rules"
        const val SHOWING_ACCESS_KEY = "showing_access"
        const val SHOWING_INSIGHTS_KEY = "showing_insights"
    }
}
