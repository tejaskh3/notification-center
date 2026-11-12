package com.distractionmanager.manager.privacy

import android.content.ActivityNotFoundException
import android.database.SQLException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.distractionmanager.domain.capture.CaptureReason
import com.distractionmanager.manager.DistractionManagerApplication
import com.distractionmanager.manager.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate

@Composable
internal fun AggregateExportControls() {
    val context = LocalContext.current
    val app = context.applicationContext as DistractionManagerApplication
    val writer = remember(app) { AggregateExportWriter(app.contentResolver) }
    val scope = rememberCoroutineScope()
    val generation = app.resetGeneration

    fun canExport(): Boolean = generation == app.resetGeneration && app.writesAllowed()

    var preview by remember { mutableStateOf<AggregatePreview?>(null) }
    var pending by remember { mutableStateOf<ApprovedExport?>(null) }
    var includeRules by remember { mutableStateOf(false) }
    var inboxSnapshot by remember { mutableStateOf<List<ExportInboxItem>?>(null) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<Int?>(null) }

    val picker =
        rememberLauncherForActivityResult(AggregateExportDocument.Picker()) { destination ->
            val reviewed = pending
            pending = null
            if (destination == null || !canExport()) {
                busy = false
            } else if (reviewed == null) {
                status = R.string.aggregate_export_review_again
                busy = false
            } else {
                scope.launch {
                    try {
                        if (!canExport()) return@launch
                        status =
                            writer
                                .write(
                                    destination,
                                    reviewed.preview.startInclusive,
                                    reviewed.preview.endExclusive,
                                    reviewed.preview.days,
                                    reviewed.sections,
                                ).message()
                    } finally {
                        busy = false
                    }
                }
            }
        }

    Column {
        TextButton(enabled = !busy, onClick = {
            busy = true
            status = null
            includeRules = false
            inboxSnapshot = null
            scope.launch {
                try {
                    preview = loadAggregatePreview(app, LocalDate.now())
                } catch (_: SQLException) {
                    status = R.string.aggregate_export_load_failed
                } finally {
                    busy = false
                }
            }
        }) { Text(stringResource(R.string.aggregate_export_title)) }
        status?.let {
            Text(stringResource(it), modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        }
    }

    preview?.let { reviewed ->
        fun dismissPreview() {
            if (busy) return
            inboxSnapshot = null
            preview = null
        }

        fun selectInbox(checked: Boolean) {
            if (!checked) {
                inboxSnapshot = null
                return
            }
            busy = true
            scope.launch {
                try {
                    val metadata = loadInboxExport(app)
                    if (!canExport()) return@launch
                    inboxSnapshot = metadata
                    preview = reviewed.copy(inboxCount = metadata.size)
                } catch (_: SQLException) {
                    preview = null
                    status = R.string.aggregate_export_load_failed
                } finally {
                    busy = false
                }
            }
        }

        AlertDialog(
            onDismissRequest = ::dismissPreview,
            title = { Text(stringResource(R.string.aggregate_export_title)) },
            text = {
                Column(
                    modifier = Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(stringResource(R.string.aggregate_export_dates, reviewed.startInclusive, reviewed.endExclusive.minusDays(1)))
                    Text(stringResource(R.string.aggregate_export_preview, reviewed.days.size))
                    if (reviewed.days.values.any(DailyAggregate::notificationCountingInterrupted)) {
                        Text(stringResource(R.string.aggregate_export_interruption))
                    }
                    ExportSectionOption(
                        includeRules,
                        enabled = !busy,
                        { includeRules = it },
                        stringResource(R.string.aggregate_export_rules_option, reviewed.rules.size, reviewed.schedules.size),
                    )
                    ExportSectionOption(
                        inboxSnapshot != null,
                        enabled = !busy,
                        ::selectInbox,
                        stringResource(R.string.aggregate_export_inbox_option, reviewed.inboxCount),
                    )
                    if (busy) Text(stringResource(R.string.aggregate_export_loading_inbox))
                    Text(stringResource(R.string.aggregate_export_provider))
                }
            },
            confirmButton = {
                TextButton(enabled = !busy, onClick = {
                    if (!canExport()) return@TextButton
                    preview = null
                    pending =
                        ApprovedExport(
                            reviewed,
                            OptionalExportSections(
                                rules = reviewed.rules.takeIf { includeRules },
                                schedules = reviewed.schedules.takeIf { includeRules },
                                inbox = inboxSnapshot,
                            ),
                        )
                    inboxSnapshot = null
                    busy = true
                    try {
                        picker.launch("distraction-manager-aggregates.json")
                    } catch (_: ActivityNotFoundException) {
                        pending = null
                        busy = false
                        status = R.string.aggregate_export_destination_failed
                    } catch (_: SecurityException) {
                        pending = null
                        busy = false
                        status = R.string.aggregate_export_destination_failed
                    }
                }) { Text(stringResource(R.string.aggregate_export_choose_destination)) }
            },
            dismissButton = {
                TextButton(enabled = !busy, onClick = ::dismissPreview) { Text(stringResource(R.string.aggregate_export_cancel)) }
            },
        )
    }
}

@Composable
private fun ExportSectionOption(
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    text: String,
) {
    Row(
        modifier =
            Modifier
                .heightIn(
                    min = 48.dp,
                ).toggleable(checked, enabled = enabled, role = Role.Checkbox, onValueChange = onCheckedChange),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Checkbox(checked, onCheckedChange = null)
        Text(text)
    }
}

private data class ApprovedExport(
    val preview: AggregatePreview,
    val sections: OptionalExportSections,
)

private data class AggregatePreview(
    val startInclusive: LocalDate,
    val endExclusive: LocalDate,
    val days: Map<LocalDate, DailyAggregate>,
    val rules: List<ExportRule>,
    val schedules: List<ExportSchedule>,
    val inboxCount: Int,
)

private suspend fun loadAggregatePreview(
    app: DistractionManagerApplication,
    today: LocalDate,
): AggregatePreview {
    val rules =
        app.appRules
            .configuredSources()
            .map { source ->
                val rule = app.appRules.get(source)
                ExportRule(
                    packageName = source.packageName,
                    mode = rule.mode,
                    alwaysAllow = rule.alwaysAllow,
                    commerceEnabled = rule.commerceEnabled,
                    commerceCategory = rule.commerceCategory,
                    phoneNumberSendersEnabled = rule.phoneNumberSendersEnabled,
                )
            }.sortedBy(ExportRule::packageName)
    val schedules =
        app.focusSchedules.current().map { (window, sources, name) ->
            ExportSchedule(
                name,
                window.kind,
                window.startDays,
                window.startMinute,
                window.endMinute,
                window.enabled,
                sources.mapTo(mutableSetOf()) { it.packageName },
            )
        }
    val inboxCount = app.inboxStore.retainedCount(Instant.now())
    val firstDay = today.minusDays(29)
    val endExclusive = today.plusDays(1)
    val usage = app.usageStore.totals(firstDay, today)
    val notifications = app.notificationCountStore.snapshot(firstDay, endExclusive)
    val lastInterruption =
        app.setupStore.lastCountInterruption.value
            ?.let(LocalDate::ofEpochDay)
    val days = projectAggregateExportDays(usage, notifications.rows, lastInterruption)
    return AggregatePreview(firstDay, endExclusive, days, rules, schedules, inboxCount)
}

private suspend fun loadInboxExport(app: DistractionManagerApplication): List<ExportInboxItem> =
    withContext(Dispatchers.IO) {
        app.inboxStore.exportMetadata(Instant.now()).map { item ->
            ExportInboxItem(
                item.sourcePackage,
                Instant.ofEpochMilli(item.postedAtMillis),
                Instant.ofEpochMilli(item.savedAtMillis),
                item.readAtMillis?.let(Instant::ofEpochMilli),
                item.handledAtMillis?.let(Instant::ofEpochMilli),
                CaptureReason.entries.firstOrNull { it.name == item.reason },
            )
        }
    }

@StringRes
private fun AggregateExportWriteResult.message(): Int? =
    when (this) {
        AggregateExportWriteResult.CANCELLED -> null
        AggregateExportWriteResult.WRITTEN -> R.string.aggregate_export_success
        AggregateExportWriteResult.INVALID_AGGREGATES -> R.string.aggregate_export_load_failed
        AggregateExportWriteResult.DESTINATION_UNAVAILABLE -> R.string.aggregate_export_destination_failed
        AggregateExportWriteResult.POSSIBLY_INCOMPLETE -> R.string.aggregate_export_incomplete
    }
