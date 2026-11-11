package com.distractionmanager.manager.focus

import android.database.sqlite.SQLiteException
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.distractionmanager.domain.focus.FocusGate
import com.distractionmanager.domain.focus.FocusWindowKind
import com.distractionmanager.manager.R
import com.distractionmanager.manager.rules.AppRuleOption
import com.distractionmanager.manager.rules.AppRuleStore
import com.distractionmanager.manager.rules.AppSource
import com.distractionmanager.manager.rules.loadAppRuleOptions
import com.distractionmanager.manager.storage.FocusScheduleStore
import com.distractionmanager.manager.storage.InboxStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

internal data class InboxFocusPreview(
    val statuses: List<InboxFocusStatus>,
    val apps: Map<AppSource, AppRuleOption>,
    val zone: ZoneId,
)

@Composable
internal fun currentInboxFocusPreview(
    schedules: FocusScheduleStore,
    inbox: InboxStore,
    rules: AppRuleStore,
    resumeRevision: Int,
): InboxFocusPreview? {
    val context = LocalContext.current.applicationContext
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val preview by produceState<InboxFocusPreview?>(null, schedules, inbox, rules, resumeRevision, context, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            value = null
            val configured =
                try {
                    schedules.current().filter { it.window.enabled }
                } catch (_: SQLiteException) {
                    return@repeatOnLifecycle
                }
            if (configured.isEmpty()) return@repeatOnLifecycle
            val apps =
                try {
                    loadAppRuleOptions(context, inbox, rules).associateBy(AppRuleOption::source)
                } catch (_: SQLiteException) {
                    emptyMap()
                }
            while (true) {
                val now = Instant.now()
                val zone = ZoneId.systemDefault()
                val statuses = withContext(Dispatchers.Default) { inboxFocusStatus(configured, now, zone) }
                value = InboxFocusPreview(statuses, apps, zone)
                delay(60_000 - Math.floorMod(System.currentTimeMillis(), 60_000L))
            }
        }
    }
    return preview
}

@Composable
internal fun InboxFocusStatusCard(
    preview: InboxFocusPreview,
    openFocusSchedules: (() -> Unit)?,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    OutlinedCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                stringResource(R.string.inbox_focus_title),
                modifier = Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleMedium,
            )
            Text(stringResource(R.string.inbox_focus_preview), style = MaterialTheme.typography.bodyMedium)
            TextButton(onClick = { expanded = !expanded }) {
                Text(stringResource(if (expanded) R.string.inbox_focus_hide else R.string.inbox_focus_show))
            }
            val time = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT).withZone(preview.zone)
            if (expanded) {
                preview.statuses.forEach { status ->
                    InboxFocusSourceStatus(status, preview.apps[AppSource(status.source.packageName, status.source.profileId)], time)
                }
            } else {
                val activeApps = preview.statuses.count { it.activeWindows.isNotEmpty() }
                if (activeApps > 0) {
                    Text(pluralStringResource(R.plurals.inbox_focus_active_apps, activeApps, activeApps))
                }
                val next = preview.statuses.mapNotNull(InboxFocusStatus::nextOpening).minOrNull()
                if (next != null) {
                    Text(stringResource(R.string.inbox_focus_next_opening, time.format(next)))
                }
            }
            if (openFocusSchedules != null) {
                TextButton(onClick = openFocusSchedules) { Text(stringResource(R.string.inbox_focus_edit_schedules)) }
            }
        }
    }
}

@Composable
private fun InboxFocusSourceStatus(
    status: InboxFocusStatus,
    option: AppRuleOption?,
    time: DateTimeFormatter,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        val label = option?.label ?: status.source.packageName
        val title =
            if (option?.otherProfile != false) {
                stringResource(R.string.app_rules_other_profile, label, status.source.profileId)
            } else {
                label
            }
        Text(title, style = MaterialTheme.typography.titleSmall)
        Text(
            stringResource(
                when (status.gate) {
                    FocusGate.Open -> R.string.inbox_focus_open
                    is FocusGate.HoldWindow -> R.string.inbox_focus_hold
                    FocusGate.OutsideDeliveryWindows -> R.string.inbox_focus_outside_delivery
                },
            ),
            style = MaterialTheme.typography.bodyMedium,
        )
        for (schedule in status.activeWindows) {
            val name = schedule.name.ifBlank { stringResource(R.string.focus_unnamed) }
            val format =
                when (schedule.window.kind) {
                    FocusWindowKind.HOLD -> R.string.inbox_focus_hold_window
                    FocusWindowKind.DELIVERY -> R.string.inbox_focus_delivery_window
                }
            Text(stringResource(format, name), style = MaterialTheme.typography.bodySmall)
        }
        if (status.gate != FocusGate.Open) {
            val nextOpening = status.nextOpening
            Text(
                if (nextOpening == null) {
                    stringResource(R.string.inbox_focus_no_opening)
                } else {
                    stringResource(R.string.inbox_focus_next_opening, time.format(nextOpening))
                },
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}
