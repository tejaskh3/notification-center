package com.distractionmanager.manager

import android.app.AppOpsManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.database.SQLException
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.distractionmanager.manager.digest.ACTION_OPEN_DIGEST_INBOX
import com.distractionmanager.manager.focus.FocusScheduleScreen
import com.distractionmanager.manager.focus.currentInboxFocusPreview
import com.distractionmanager.manager.inbox.InboxRoute
import com.distractionmanager.manager.insights.InsightsRoute
import com.distractionmanager.manager.lock.AppLockRoute
import com.distractionmanager.manager.lock.LockWidget
import com.distractionmanager.manager.maintenance.LocalMaintenanceSchedule
import com.distractionmanager.manager.rules.AppRulesScreen
import com.distractionmanager.manager.settings.LocalResetStatus
import com.distractionmanager.manager.settings.ResetDataStatusScreen
import com.distractionmanager.manager.setup.AccessScreen
import com.distractionmanager.manager.setup.AccessStatusNotificationListener
import com.distractionmanager.manager.setup.ManagerTheme
import com.distractionmanager.manager.setup.hasNotificationListenerAccess
import com.distractionmanager.manager.setup.notificationAccessStatus
import com.distractionmanager.manager.setup.requestNotificationListenerRecovery
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.time.Instant

private enum class MainTab(
    val label: Int,
    val icon: String,
) {
    INBOX(R.string.nav_inbox, "✉"),
    INSIGHTS(R.string.nav_insights, "📊"),
    LOCK(R.string.nav_lock, "🔒"),
    SETTINGS(R.string.nav_settings, "⚙"),
}

class MainActivity : ComponentActivity() {
    private val managerApplication get() = application as DistractionManagerApplication
    private val inboxStore get() = managerApplication.inboxStore
    private var localRefreshJob: Job? = null
    private var showingFocus by mutableStateOf(false)
    private var showingRules by mutableStateOf(false)
    private var showingAccess by mutableStateOf(true)
    private var tab by mutableStateOf(MainTab.INBOX)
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
        manualSelected = managerApplication.setupStore.isConfigured
        showingAccess = !manualSelected || savedInstanceState?.getBoolean(SHOWING_ACCESS_KEY) == true
        showingFocus = manualSelected && savedInstanceState?.getBoolean(SHOWING_FOCUS_KEY) == true
        showingRules = manualSelected && savedInstanceState?.getBoolean(SHOWING_RULES_KEY) == true
        tab = MainTab.entries.getOrNull(savedInstanceState?.getInt(TAB_KEY) ?: 0)?.takeIf { manualSelected } ?: MainTab.INBOX
        if (showingAccess && manualSelected) {
            showingAccess = false
            tab = MainTab.SETTINGS
        }
        if (savedInstanceState == null) {
            openInboxFromDigest(intent)
            openLockFromWidget(intent)
        }
        setContent {
            val inboxState = rememberSaveableStateHolder()
            val connected by AccessStatusNotificationListener.connected.collectAsStateWithLifecycle()
            val countingActive by AccessStatusNotificationListener.countingActive.collectAsStateWithLifecycle()
            val notificationCounts by managerApplication.setupStore.notificationCounts.collectAsStateWithLifecycle()
            val lastCountInterruption by managerApplication.setupStore.lastCountInterruption.collectAsStateWithLifecycle()
            val notificationCoverageInterrupted = notificationCounts.enabled && (!notificationGranted || !countingActive)
            LaunchedEffect(connected) { refreshNotificationGrant() }
            val resetStatus by managerApplication.resetStatus.collectAsStateWithLifecycle()
            LaunchedEffect(resetStatus) {
                when (resetStatus) {
                    LocalResetStatus.PENDING -> beginReset()
                    LocalResetStatus.COMPLETE -> {
                        inboxState.removeState("inbox")
                        manualSelected = false
                        showingRules = false
                        showingFocus = false
                        tab = MainTab.INBOX
                        showingAccess = true
                        notificationSettingsUnavailable = false
                        usageSettingsUnavailable = false
                        managerApplication.acknowledgeReset()
                    }
                    else -> Unit
                }
            }
            val saveAllNotifications by managerApplication.setupStore.saveAllNotifications.collectAsStateWithLifecycle()
            val accessScreen: @Composable () -> Unit = {
                val generation = managerApplication.resetGeneration
                AccessScreen(
                    notificationStatus = notificationAccessStatus(notificationGranted, connected),
                    notificationCountsEnabled = notificationCounts.enabled,
                    setNotificationCountsEnabled = { enabled -> managerApplication.setNotificationCountsEnabled(generation, enabled) },
                    usageGranted = usageGranted,
                    manualSelected = manualSelected,
                    notificationSettingsUnavailable = notificationSettingsUnavailable,
                    usageSettingsUnavailable = usageSettingsUnavailable,
                    openNotificationSettings = {
                        notificationSettingsUnavailable = !openSettings(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                    },
                    reconnectNotificationListener = ::reconnectNotificationListener,
                    openAppInfo = {
                        openSettings(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))
                    },
                    openUsageSettings = {
                        usageSettingsUnavailable = !openSettings(Settings.ACTION_USAGE_ACCESS_SETTINGS)
                    },
                    completeSetup = { chooseAppRules ->
                        managerApplication.setupStore.completeManualSetup()
                        manualSelected = true
                        showingAccess = false
                        tab = MainTab.INBOX
                        showingRules = chooseAppRules
                        refreshLocalData()
                    },
                    backToInbox = {
                        showingAccess = false
                        tab = MainTab.INBOX
                    },
                    openFocusSchedules = { showingFocus = true },
                    openAppRules = { showingRules = true },
                    pauseStore = managerApplication.pauseStore,
                    updatePause = { period -> managerApplication.updatePause(generation, period) },
                    deleteAllData = ::beginReset,
                    saveAllNotifications = saveAllNotifications,
                    setSaveAllNotifications = { enabled ->
                        if (managerApplication.writesAllowed()) managerApplication.setupStore.setSaveAllNotifications(enabled)
                    },
                )
            }
            ManagerTheme {
                if (resetStatus != LocalResetStatus.IDLE) {
                    ResetDataStatusScreen(resetStatus == LocalResetStatus.FAILED, retry = ::beginReset)
                } else if (showingAccess || !manualSelected) {
                    accessScreen()
                } else if (showingFocus) {
                    BackHandler { showingFocus = false }
                    val generation = managerApplication.resetGeneration
                    FocusScheduleScreen(
                        store = managerApplication.focusSchedules,
                        inboxStore = inboxStore,
                        appRules = managerApplication.appRules,
                        digestSchedule = managerApplication.digestScheduleStore.read().schedule,
                        resumeRevision = resumeRevision,
                        back = { showingFocus = false },
                        saveSchedules = { reading, schedules -> managerApplication.saveFocusSchedules(generation, reading, schedules) },
                    )
                } else if (showingRules) {
                    BackHandler { showingRules = false }
                    val generation = managerApplication.resetGeneration
                    AppRulesScreen(
                        inboxStore,
                        managerApplication.appRules,
                        resumeRevision,
                        saveRule = { source, settings ->
                            managerApplication.withLocalDataWrite(generation) {
                                managerApplication.appRules.saveDurably(source, settings)
                            } ?: false
                        },
                        vipRules = managerApplication.vipRules,
                        groupRules = managerApplication.groupRules,
                        removeGroupRule = { source, id ->
                            managerApplication.withLocalDataWrite(generation) {
                                managerApplication.groupRules.remove(id, source.packageName, source.profileId)
                                true
                            } ?: false
                        },
                        removeVip = { source, id ->
                            managerApplication.withLocalDataWrite(generation) {
                                managerApplication.vipRules.remove(id, source.packageName, source.profileId)
                                true
                            } ?: false
                        },
                        backToInbox = { showingRules = false },
                    )
                } else {
                    BackHandler(enabled = tab != MainTab.INBOX) { tab = MainTab.INBOX }
                    Scaffold(
                        bottomBar = {
                            NavigationBar {
                                MainTab.entries.forEach { option ->
                                    NavigationBarItem(
                                        selected = tab == option,
                                        onClick = { tab = option },
                                        icon = { Text(option.icon, style = MaterialTheme.typography.titleLarge) },
                                        label = { Text(stringResource(option.label)) },
                                    )
                                }
                            }
                        },
                    ) { padding ->
                        Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding)) {
                            when (tab) {
                                MainTab.INBOX -> {
                                    val generation = managerApplication.resetGeneration
                                    inboxState.SaveableStateProvider("inbox") {
                                        InboxRoute(
                                            store = inboxStore,
                                            resumeRevision = resumeRevision,
                                            openAccessSettings = { tab = MainTab.SETTINGS },
                                            openSource = { entry -> managerApplication.sourceLauncher.open(this@MainActivity, entry) },
                                            openAppRules = { showingRules = true },
                                            openFocusSchedules = { showingFocus = true },
                                            openInsights = { tab = MainTab.INSIGHTS },
                                            alwaysAllowApp = { source ->
                                                managerApplication.withLocalDataWrite(generation) {
                                                    managerApplication.appRules.alwaysAllow(source)
                                                } ?: false
                                            },
                                            saveVip = { id ->
                                                managerApplication.withLocalDataWrite(generation) {
                                                    managerApplication.vipRules.allowFromActiveEntry(id, Instant.now())
                                                } ?: false
                                            },
                                            groupRules = managerApplication.groupRules,
                                            saveGroupRule = { id, draft ->
                                                managerApplication.withLocalDataWrite(generation) {
                                                    managerApplication.groupRules.saveFromActiveEntry(
                                                        id,
                                                        Instant.now(),
                                                        draft.mode,
                                                        draft.exceptions,
                                                        draft.urgentPhrases,
                                                        draft.mentionFallbackName,
                                                    ) != null
                                                } ?: false
                                            },
                                            commerceEnabled = { managerApplication.appRules.get(it).commerceEnabled },
                                            saveCommerceTransaction = { source, text ->
                                                managerApplication.withLocalDataWrite(generation) {
                                                    managerApplication.appRules.addCommerceTransaction(source, text)
                                                } ?: false
                                            },
                                            notificationCoverageInterrupted = notificationCoverageInterrupted,
                                            focusPreview =
                                                currentInboxFocusPreview(
                                                    managerApplication.focusSchedules,
                                                    inboxStore,
                                                    managerApplication.appRules,
                                                    resumeRevision,
                                                ),
                                        )
                                    }
                                }
                                MainTab.INSIGHTS -> {
                                    val generation = managerApplication.resetGeneration
                                    InsightsRoute(
                                        store = managerApplication.usageStore,
                                        notificationCounts = managerApplication.notificationCountStore,
                                        notificationCoverageInterrupted = notificationCoverageInterrupted,
                                        lastCountInterruption = lastCountInterruption,
                                        prepareWeeklyShare = managerApplication::prepareWeeklyPreviewShare,
                                        displayStore = managerApplication.insightsDisplay,
                                        saveHidden = {
                                            packageName,
                                            hidden,
                                            ->
                                            managerApplication.setInsightsAppHidden(generation, packageName, hidden)
                                        },
                                        refreshRevision = usageRevision,
                                        usageGranted = usageGranted,
                                        usageSettingsUnavailable = usageSettingsUnavailable,
                                        openUsageSettings = {
                                            usageSettingsUnavailable = !openSettings(Settings.ACTION_USAGE_ACCESS_SETTINGS)
                                        },
                                        backToInbox = { tab = MainTab.INBOX },
                                    )
                                }
                                MainTab.LOCK ->
                                    AppLockRoute(
                                        store = managerApplication.appLockStore,
                                        reels = managerApplication.reelCountStore,
                                        resumeRevision = resumeRevision,
                                    )
                                MainTab.SETTINGS -> accessScreen()
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openInboxFromDigest(intent)
        openLockFromWidget(intent)
    }

    private fun openLockFromWidget(intent: Intent?) {
        if (intent?.action != ACTION_OPEN_LOCK || !managerApplication.writesAllowed()) return
        showingAccess = false
        showingFocus = false
        showingRules = false
        tab = MainTab.LOCK
    }

    private fun openInboxFromDigest(intent: Intent?) {
        if (intent?.action != ACTION_OPEN_DIGEST_INBOX || !managerApplication.writesAllowed()) return
        showingAccess = false
        showingFocus = false
        showingRules = false
        tab = MainTab.INBOX
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean(SHOWING_ACCESS_KEY, showingAccess)
        outState.putBoolean(SHOWING_FOCUS_KEY, showingFocus)
        outState.putBoolean(SHOWING_RULES_KEY, showingRules)
        outState.putInt(TAB_KEY, tab.ordinal)
        super.onSaveInstanceState(outState)
    }

    override fun onResume() {
        super.onResume()
        refreshNotificationGrant()
        if (managerApplication.writesAllowed() && notificationGranted) requestNotificationListenerRecovery()
        usageGranted = hasUsageAccess()
        resumeRevision++
        refreshLocalData()
    }

    private fun beginReset() {
        localRefreshJob?.cancel()
        lifecycleScope.launch(start = CoroutineStart.UNDISPATCHED) { managerApplication.deleteAllData() }
    }

    private fun refreshLocalData() {
        if (!managerApplication.writesAllowed()) return
        LocalMaintenanceSchedule.ensureScheduled(this)
        managerApplication.reelCountStore.prune(REEL_HISTORY_DAYS)
        LockWidget.refresh(this)
        val generation = managerApplication.resetGeneration
        localRefreshJob?.cancel()
        localRefreshJob =
            lifecycleScope.launch {
                try {
                    managerApplication.refreshDigestWork(generation)
                    managerApplication.maintainLocalData(generation)
                } catch (_: SQLException) {
                    // A failed maintenance pass can retry on resume or through periodic work.
                } finally {
                    usageRevision++
                }
            }
    }

    private fun reconnectNotificationListener(): Boolean {
        val requested = requestNotificationListenerRecovery()
        refreshNotificationGrant()
        return requested
    }

    private fun refreshNotificationGrant() {
        notificationGranted = hasNotificationListenerAccess()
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

    private fun openSettings(
        action: String,
        data: Uri? = null,
    ): Boolean =
        try {
            startActivity(Intent(action, data))
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: SecurityException) {
            false
        }

    internal companion object {
        const val ACTION_OPEN_LOCK = "com.distractionmanager.manager.OPEN_LOCK"
        private const val SHOWING_FOCUS_KEY = "showing_focus"
        private const val SHOWING_RULES_KEY = "showing_rules"
        private const val SHOWING_ACCESS_KEY = "showing_access"
        private const val TAB_KEY = "tab"
        private const val REEL_HISTORY_DAYS = 90L
    }
}
