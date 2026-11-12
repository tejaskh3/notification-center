package com.distractionmanager.manager.focus

import android.database.SQLException
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.distractionmanager.domain.digest.DigestClockReading
import com.distractionmanager.domain.digest.DigestSlotSchedule
import com.distractionmanager.domain.digest.planDigestOccurrences
import com.distractionmanager.domain.focus.FocusGate
import com.distractionmanager.domain.focus.FocusWindowKind
import com.distractionmanager.domain.focus.closedFocusDates
import com.distractionmanager.domain.focus.evaluateFocusGate
import com.distractionmanager.domain.focus.nextFocusOpening
import com.distractionmanager.manager.R
import com.distractionmanager.manager.platform.readAndroidClock
import com.distractionmanager.manager.rules.AppRuleOption
import com.distractionmanager.manager.rules.AppRuleStore
import com.distractionmanager.manager.rules.loadAppRuleOptions
import com.distractionmanager.manager.storage.FocusScheduleStore
import com.distractionmanager.manager.storage.FocusSource
import com.distractionmanager.manager.storage.InboxStore
import com.distractionmanager.manager.storage.ScheduledFocusWindow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.util.Locale

@Composable
internal fun FocusScheduleScreen(
    store: FocusScheduleStore,
    inboxStore: InboxStore,
    appRules: AppRuleStore,
    digestSchedule: DigestSlotSchedule,
    resumeRevision: Int,
    back: () -> Unit,
    saveSchedules: suspend (DigestClockReading, List<ScheduledFocusWindow>) -> Boolean,
) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var schedules by remember(store) { mutableStateOf<List<ScheduledFocusWindow>?>(null) }
    var options by remember { mutableStateOf<List<AppRuleOption>>(emptyList()) }
    var draft by rememberSaveable(stateSaver = FocusDraftSaver) { mutableStateOf<FocusDraft?>(null) }
    var filter by rememberSaveable { mutableStateOf("") }
    var loadFailed by remember { mutableStateOf(false) }
    var saveFailed by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }

    LaunchedEffect(store, resumeRevision, reload) {
        try {
            val loaded = store.current()
            if (!saving) schedules = loaded
            options = loadAppRuleOptions(context, inboxStore, appRules)
            loadFailed = false
        } catch (_: SQLException) {
            loadFailed = true
        }
    }

    fun persist(changed: List<ScheduledFocusWindow>) {
        if (saving) return
        saving = true
        saveFailed = false
        scope.launch {
            try {
                val clock = withContext(Dispatchers.IO) { readAndroidClock(context) }
                if (saveSchedules(clock, changed)) {
                    schedules = changed
                    draft = null
                } else {
                    saveFailed = true
                }
            } catch (_: SQLException) {
                saveFailed = true
            } finally {
                saving = false
            }
        }
    }

    val saved = schedules
    val current = draft
    BackHandler(enabled = current != null || saving) {
        if (!saving) draft = null
    }
    Surface(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.windowInsetsPadding(WindowInsets.safeDrawing),
            contentPadding = PaddingValues(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                TextButton(onClick = if (current == null) back else ({ draft = null }), enabled = !saving) {
                    Text(stringResource(if (current == null) R.string.focus_back else R.string.focus_cancel))
                }
                Text(
                    stringResource(if (current == null) R.string.focus_title else R.string.focus_editor),
                    modifier = Modifier.semantics { heading() },
                    style = MaterialTheme.typography.headlineMedium,
                )
                if (loadFailed) {
                    Text(
                        stringResource(R.string.focus_load_failed),
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        color = MaterialTheme.colorScheme.error,
                    )
                    TextButton(enabled = !saving, onClick = {
                        loadFailed = false
                        reload++
                    }) { Text(stringResource(R.string.focus_retry)) }
                }
                if (saveFailed) {
                    Text(
                        stringResource(R.string.focus_error),
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
            if (saved == null) return@LazyColumn
            if (current == null) {
                item {
                    Text(stringResource(R.string.focus_explanation))
                    Button(enabled = !saving, onClick = {
                        filter = ""
                        val id = maxOf(System.currentTimeMillis(), (saved.maxOfOrNull { it.window.scheduleId } ?: 0) + 1)
                        draft = FocusDraft(id)
                    }) {
                        Text(stringResource(R.string.focus_add))
                    }
                }
                items(saved, key = { it.window.scheduleId }) { schedule ->
                    val name = schedule.name.ifBlank { stringResource(R.string.focus_unnamed) }
                    Column {
                        Text(name, modifier = Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                        Text(
                            stringResource(
                                if (schedule.window.kind == FocusWindowKind.HOLD) R.string.focus_hold else R.string.focus_delivery,
                            ),
                        )
                        Text(
                            stringResource(
                                R.string.focus_summary,
                                clockText(schedule.window.startMinute),
                                clockText(schedule.window.endMinute),
                            ),
                        )
                        val startDays = schedule.window.startDays
                        Text(
                            if (startDays.size == DayOfWeek.entries.size) {
                                stringResource(R.string.focus_starts_every_day)
                            } else {
                                val days = startDays.sorted().joinToString(", ") { it.getDisplayName(TextStyle.FULL, Locale.getDefault()) }
                                stringResource(R.string.focus_starts_on_days, days)
                            },
                        )
                        if (!schedule.window.enabled) Text(stringResource(R.string.focus_disabled))
                        Row {
                            val editLabel = stringResource(R.string.focus_edit_named, name)
                            TextButton(
                                modifier = Modifier.semantics { contentDescription = editLabel },
                                enabled = !saving,
                                onClick = {
                                    filter = ""
                                    draft = schedule.toDraft()
                                },
                            ) {
                                Text(stringResource(R.string.focus_edit), modifier = Modifier.clearAndSetSemantics {})
                            }
                            val enabled = schedule.window.enabled
                            val toggleLabel =
                                stringResource(if (enabled) R.string.focus_disable_named else R.string.focus_enable_named, name)
                            TextButton(
                                modifier = Modifier.semantics { contentDescription = toggleLabel },
                                enabled = !saving,
                                onClick = {
                                    val revised = schedule.copy(window = schedule.window.copy(enabled = !enabled))
                                    persist(saved.map { if (it == schedule) revised else it })
                                },
                            ) {
                                Text(
                                    stringResource(if (enabled) R.string.focus_disable else R.string.focus_enable),
                                    modifier = Modifier.clearAndSetSemantics {},
                                )
                            }
                        }
                    }
                }
                item {
                    FocusOpeningSummary(saved, options, digestSchedule)
                }
            } else {
                item {
                    FocusScheduleFields(current, enabled = !saving, update = { draft = it })
                    val validation = current.validate()
                    val completed = (validation as? FocusDraftValidation.Ready)?.schedule
                    if (validation is FocusDraftValidation.Issue) {
                        Text(
                            stringResource(
                                when (validation) {
                                    FocusDraftValidation.Issue.NAME -> R.string.focus_name_required
                                    FocusDraftValidation.Issue.DAYS -> R.string.focus_days_required
                                    FocusDraftValidation.Issue.START -> R.string.focus_start_invalid
                                    FocusDraftValidation.Issue.END -> R.string.focus_end_invalid
                                    FocusDraftValidation.Issue.SAME_TIME -> R.string.focus_times_must_differ
                                    FocusDraftValidation.Issue.APPS -> R.string.focus_apps_required
                                },
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    Row {
                        Button(enabled = completed != null && !saving, onClick = {
                            val schedule = requireNotNull(completed)
                            val existing = saved.any { it.window.scheduleId == current.id }
                            val updated = saved.map { if (it.window.scheduleId == current.id) schedule else it }
                            persist(if (existing) updated else saved + schedule)
                        }) {
                            Text(stringResource(R.string.focus_save))
                        }
                        if (saved.any { it.window.scheduleId == current.id }) {
                            TextButton(onClick = { persist(saved.filterNot { it.window.scheduleId == current.id }) }, enabled = !saving) {
                                Text(stringResource(R.string.focus_delete))
                            }
                        }
                    }
                    Text(stringResource(R.string.focus_sources))
                    OutlinedTextField(
                        value = filter,
                        enabled = !saving,
                        onValueChange = { filter = it },
                        label = { Text(stringResource(R.string.focus_search_apps)) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )
                }
                val available =
                    (
                        options.map { FocusSource(it.source.packageName, it.source.profileId) to it.label } +
                            current.sources.map { it to it.packageName }
                    ).distinctBy { it.first }
                        .filter { (source, label) ->
                            label.contains(filter.trim(), ignoreCase = true) ||
                                source.packageName.contains(filter.trim(), ignoreCase = true)
                        }
                items(available, key = { (source) -> "${source.profileId}:${source.packageName}" }) { (source, label) ->
                    FilterChip(
                        selected = source in current.sources,
                        enabled = !saving,
                        onClick = {
                            draft =
                                current.copy(
                                    sources =
                                        if (source in
                                            current.sources
                                        ) {
                                            current.sources - source
                                        } else {
                                            current.sources + source
                                        },
                                )
                        },
                        label = {
                            val option =
                                options.firstOrNull {
                                    it.source.packageName == source.packageName &&
                                        it.source.profileId == source.profileId
                                }
                            Text(if (option?.otherProfile == true) stringResource(R.string.focus_other_profile, label) else label)
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun FocusOpeningSummary(
    schedules: List<ScheduledFocusWindow>,
    options: List<AppRuleOption>,
    digestSchedule: DigestSlotSchedule,
) {
    val now = Instant.now()
    val zone = ZoneId.systemDefault()
    val format = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT).withZone(zone)
    val dayFormat = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
    val today = now.atZone(zone).toLocalDate()
    val weekEnd = now.atZone(zone).plusDays(7).toInstant()
    val digestSlots =
        planDigestOccurrences(digestSchedule, today.minusDays(1)..today.plusDays(7), zone)
            .filter { it.nominalAt > now && it.nominalAt <= weekEnd }
    val enabled = schedules.filter { it.window.enabled }
    enabled.flatMap { it.sources }.distinct().forEach { source ->
        val windows = enabled.filter { source in it.sources }.map { it.window }
        val next = nextFocusOpening(windows, now, zone)
        val label = options.firstOrNull { it.source.packageName == source.packageName && it.source.profileId == source.profileId }?.label
        if (next != null) {
            Text(stringResource(R.string.focus_next_opening, label ?: source.packageName, format.format(next)))
        } else if (evaluateFocusGate(windows, now, zone) != FocusGate.Open) {
            Text(stringResource(R.string.focus_no_opening, label ?: source.packageName))
        }
        val closed = closedFocusDates(windows, today..today.plusDays(6), zone)
        if (closed.isNotEmpty()) {
            val dates = closed.joinToString(" · ", transform = dayFormat::format)
            Text(stringResource(R.string.focus_closed_dates, label ?: source.packageName, dates))
        }
        if (digestSlots.isNotEmpty() && digestSlots.none { evaluateFocusGate(windows, it.nominalAt, zone) == FocusGate.Open }) {
            Text(stringResource(R.string.focus_no_open_digest_slots, label ?: source.packageName))
        }
    }
}
