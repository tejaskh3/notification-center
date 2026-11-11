package com.distractionmanager.manager.privacy

import android.content.ActivityNotFoundException
import android.database.sqlite.SQLiteException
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
import kotlinx.coroutines.launch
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
    var includeInbox by remember { mutableStateOf(false) }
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
            includeInbox = false
            scope.launch {
                try {
                    preview = loadAggregatePreview(app, LocalDate.now())
                } catch (_: SQLiteException) {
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
        AlertDialog(
            onDismissRequest = { preview = null },
            title = { Text(stringResource(R.string.aggregate_export_title)) },
            text = {
                Column(
                    modifier = Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(stringResource(R.string.aggregate_export_dates, reviewed.startInclusive, reviewed.endExclusive.minusDays(1)))
                    Text(stringResource(R.string.aggregate_export_preview, reviewed.days.size))
                    ExportSectionOption(
                        includeRules,
                        { includeRules = it },
                        stringResource(R.string.aggregate_export_rules_option, reviewed.rules.size, reviewed.schedules.size),
                    )
                    ExportSectionOption(
                        includeInbox,
                        { includeInbox = it },
                        stringResource(R.string.aggregate_export_inbox_option, reviewed.inbox.size),
                    )
                    Text(stringResource(R.string.aggregate_export_provider))
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    preview = null
                    if (!canExport()) return@TextButton
                    pending =
                        ApprovedExport(
                            reviewed,
                            OptionalExportSections(
                                rules = reviewed.rules.takeIf { includeRules },
                                schedules = reviewed.schedules.takeIf { includeRules },
                                inbox = reviewed.inbox.takeIf { includeInbox },
                            ),
                        )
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
                TextButton(onClick = { preview = null }) { Text(stringResource(R.string.aggregate_export_cancel)) }
            },
        )
    }
}

@Composable
private fun ExportSectionOption(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    text: String,
) {
    Row(
        modifier = Modifier.heightIn(min = 48.dp).toggleable(checked, role = Role.Checkbox, onValueChange = onCheckedChange),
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
    val inbox: List<ExportInboxItem>,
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
                ExportRule(source.packageName, rule.mode, rule.alwaysAllow, rule.commerceEnabled)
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
    val inbox =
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
    val firstDay = today.minusDays(29)
    val totals = app.usageStore.totals(firstDay, today)
    val appsByDate = totals.apps.groupBy { it.hour.date }
    val observedDates =
        totals.coverage.keys
            .map { it.date }
            .toSet() + totals.device.keys
    val days =
        observedDates.associateWith { date ->
            val apps =
                appsByDate[date].orEmpty().groupBy { it.packageName }.mapValues { (_, hours) ->
                    AppDailyAggregate(hours.sumOf { it.foreground.toMillis() }, notifications = null)
                }
            DailyAggregate(
                notificationCoverage = AggregateCoverage.UNAVAILABLE,
                usageCoverage = AggregateCoverage.PARTIAL,
                notifications = null,
                screenOnMillis =
                    totals.device[date]
                        ?.takeUnless { it.screenStateCoverage.isZero }
                        ?.interactiveTime
                        ?.toMillis(),
                unlockProxyCount = totals.device[date]?.takeUnless { it.eventCoverage.isZero }?.observedUnlocks,
                byPackage = apps,
            )
        }
    return AggregatePreview(firstDay, today.plusDays(1), days, rules, schedules, inbox)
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
