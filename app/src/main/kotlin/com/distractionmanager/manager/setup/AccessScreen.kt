package com.distractionmanager.manager.setup

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.distractionmanager.manager.R
import com.distractionmanager.manager.privacy.AggregateExportControls
import com.distractionmanager.manager.settings.DigestScheduleControls
import com.distractionmanager.manager.settings.InboxRetentionControls
import com.distractionmanager.manager.settings.PauseControls
import com.distractionmanager.manager.settings.PausePeriod
import com.distractionmanager.manager.settings.PauseStore
import com.distractionmanager.manager.settings.SavedDataControls
import kotlinx.coroutines.launch

private val lightColors =
    lightColorScheme(
        primary = Color(0xFF0B4F46),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFE3F2EF),
        onPrimaryContainer = Color(0xFF0A4F45),
        // Chips and the selected navigation item use the secondary container.
        secondaryContainer = Color(0xFFD3EEE8),
        onSecondaryContainer = Color(0xFF0A4F45),
        background = Color(0xFFFAF9F5),
        onBackground = Color(0xFF14161B),
        surface = Color.White,
        onSurface = Color(0xFF14161B),
    )
private val darkColors =
    darkColorScheme(
        primary = Color(0xFF9FE3D6),
        onPrimary = Color(0xFF073A33),
        primaryContainer = Color(0xFF0B4F46),
        onPrimaryContainer = Color(0xFFBFE6DF),
        secondaryContainer = Color(0xFF1E4A43),
        onSecondaryContainer = Color(0xFFBFE6DF),
    )

@Composable
internal fun ManagerTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) darkColors else lightColors, content = content)
}

@Composable
internal fun AccessScreen(
    notificationStatus: NotificationAccessStatus,
    notificationCountsEnabled: Boolean,
    setNotificationCountsEnabled: suspend (Boolean) -> Boolean,
    usageGranted: Boolean,
    manualSelected: Boolean,
    notificationSettingsUnavailable: Boolean,
    usageSettingsUnavailable: Boolean,
    openNotificationSettings: () -> Unit,
    reconnectNotificationListener: () -> Boolean,
    openAppInfo: () -> Boolean,
    openUsageSettings: () -> Unit,
    completeSetup: (chooseAppRules: Boolean) -> Unit,
    backToInbox: () -> Unit,
    openFocusSchedules: () -> Unit,
    openAppRules: () -> Unit,
    pauseStore: PauseStore,
    updatePause: suspend (PausePeriod?) -> Boolean,
    deleteAllData: () -> Unit,
    saveAllNotifications: Boolean,
    setSaveAllNotifications: (Boolean) -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
        contentColor = MaterialTheme.colorScheme.onBackground,
    ) {
        Box(
            modifier = Modifier.windowInsetsPadding(WindowInsets.safeDrawing),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                modifier =
                    Modifier
                        .widthIn(max = 560.dp)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(
                    stringResource(if (manualSelected) R.string.access_settings_title else R.string.setup_title),
                    modifier = Modifier.semantics { heading() },
                    style = MaterialTheme.typography.headlineLarge,
                )
                Text(stringResource(R.string.setup_intro), style = MaterialTheme.typography.bodyLarge)
                LocalPrivacyDisclosure()
                NotificationAccessCard(
                    notificationStatus,
                    notificationSettingsUnavailable,
                    openNotificationSettings,
                    reconnectNotificationListener,
                )
                UsageAccessCard(usageGranted, usageSettingsUnavailable, openUsageSettings)
                SafetyCoverageCard(openAppRules.takeIf { manualSelected })
                BatteryRecoveryGuide(Build.MANUFACTURER, openAppInfo)

                if (manualSelected) {
                    SaveAllNotificationsControl(saveAllNotifications, setSaveAllNotifications)
                    NotificationCountingControl(notificationCountsEnabled, setNotificationCountsEnabled)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = openFocusSchedules) { Text(stringResource(R.string.focus_title)) }
                        OutlinedButton(onClick = openAppRules) { Text(stringResource(R.string.app_rules_title)) }
                        TextButton(onClick = backToInbox) { Text(stringResource(R.string.setup_back_to_inbox)) }
                    }
                    PauseControls(pauseStore, updatePause)
                    InboxRetentionControls()
                    DigestScheduleControls()
                    SavedDataControls(deleteAllData)
                    AggregateExportControls()
                } else {
                    Text(stringResource(R.string.setup_app_rules_description))
                    Button(onClick = { completeSetup(false) }, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.setup_manual_action))
                    }
                    TextButton(onClick = { completeSetup(true) }, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.setup_choose_app_rules))
                    }
                }
            }
        }
    }
}

@Composable
private fun SaveAllNotificationsControl(
    enabled: Boolean,
    save: (Boolean) -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .toggleable(value = enabled, role = Role.Switch, onValueChange = save),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(stringResource(R.string.settings_save_all_title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.settings_save_all_body), style = MaterialTheme.typography.bodySmall)
        }
        Switch(checked = enabled, onCheckedChange = null)
    }
}

@Composable
private fun NotificationCountingControl(
    enabled: Boolean,
    save: suspend (Boolean) -> Boolean,
) {
    val scope = rememberCoroutineScope()
    var saving by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .toggleable(value = enabled, enabled = !saving, role = Role.Switch) { requested ->
                    if (!saving) {
                        saving = true
                        failed = false
                        scope.launch {
                            try {
                                failed = !save(requested)
                            } finally {
                                saving = false
                            }
                        }
                    }
                },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(stringResource(R.string.setup_notification_counts), modifier = Modifier.weight(1f))
        Switch(checked = enabled, enabled = !saving, onCheckedChange = null)
    }
    if (failed) {
        Text(
            stringResource(R.string.setup_notification_counts_save_failed),
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            color = MaterialTheme.colorScheme.error,
        )
    }
}

@Composable
internal fun NotificationAccessCard(
    status: NotificationAccessStatus,
    settingsUnavailable: Boolean,
    openSettings: () -> Unit,
    reconnect: () -> Boolean,
) {
    var reconnectMessage by remember(status) { mutableStateOf<Int?>(null) }
    val statusText =
        when (status) {
            NotificationAccessStatus.OFF -> R.string.setup_notification_off
            NotificationAccessStatus.DISCONNECTED -> R.string.setup_notification_disconnected
            NotificationAccessStatus.CONNECTED -> R.string.setup_notification_connected
        }
    AccessCard(
        title = stringResource(R.string.setup_notification_title),
        status = stringResource(statusText),
        disclosure = stringResource(R.string.setup_notification_disclosure),
        action =
            stringResource(
                if (status == NotificationAccessStatus.OFF) {
                    R.string.setup_notification_open_settings
                } else {
                    R.string.setup_notification_manage
                },
            ),
        openSettings = openSettings,
        hint =
            when {
                settingsUnavailable -> stringResource(R.string.setup_notification_settings_unavailable)
                status == NotificationAccessStatus.DISCONNECTED -> stringResource(R.string.setup_notification_recovery)
                else -> null
            },
        extraActions = {
            if (status == NotificationAccessStatus.DISCONNECTED) {
                TextButton(onClick = {
                    reconnectMessage =
                        if (reconnect()) R.string.setup_notification_reconnect_requested else R.string.setup_notification_reconnect_failed
                }) {
                    Text(stringResource(R.string.setup_notification_reconnect))
                }
                reconnectMessage?.let {
                    Text(stringResource(it), modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                }
            }
        },
    )
}

@Composable
private fun UsageAccessCard(
    granted: Boolean,
    settingsUnavailable: Boolean,
    openSettings: () -> Unit,
) {
    AccessCard(
        title = stringResource(R.string.setup_usage_title),
        status = stringResource(if (granted) R.string.setup_usage_allowed else R.string.setup_usage_off),
        disclosure = stringResource(R.string.setup_usage_disclosure),
        action = stringResource(if (granted) R.string.setup_usage_manage else R.string.setup_usage_open_settings),
        openSettings = openSettings,
        hint = if (settingsUnavailable) stringResource(R.string.setup_usage_settings_unavailable) else null,
    )
}

@Composable
private fun AccessCard(
    title: String,
    status: String,
    disclosure: String,
    action: String,
    openSettings: () -> Unit,
    hint: String?,
    extraActions: @Composable () -> Unit = {},
) {
    OutlinedCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, modifier = Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                shape = MaterialTheme.shapes.small,
            ) {
                Text(
                    status,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.labelLarge,
                )
            }
            Text(disclosure, style = MaterialTheme.typography.bodyMedium)
            if (hint != null) Text(hint, style = MaterialTheme.typography.bodyMedium)
            TextButton(onClick = openSettings) { Text(action) }
            extraActions()
        }
    }
}
