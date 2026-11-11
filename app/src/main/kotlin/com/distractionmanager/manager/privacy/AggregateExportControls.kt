package com.distractionmanager.manager.privacy

import android.content.ActivityNotFoundException
import android.database.sqlite.SQLiteException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import com.distractionmanager.manager.DistractionManagerApplication
import com.distractionmanager.manager.R
import com.distractionmanager.manager.storage.UsageStore
import kotlinx.coroutines.launch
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
    var pending by remember { mutableStateOf<AggregatePreview?>(null) }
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
                                .write(destination, reviewed.startInclusive, reviewed.endExclusive, reviewed.days)
                                .message()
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
            scope.launch {
                try {
                    preview = loadAggregatePreview(app.usageStore, LocalDate.now())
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
                Column {
                    Text(stringResource(R.string.aggregate_export_dates, reviewed.startInclusive, reviewed.endExclusive.minusDays(1)))
                    Text(stringResource(R.string.aggregate_export_preview, reviewed.days.size))
                    Text(stringResource(R.string.aggregate_export_provider))
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    preview = null
                    if (!canExport()) return@TextButton
                    pending = reviewed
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

private data class AggregatePreview(
    val startInclusive: LocalDate,
    val endExclusive: LocalDate,
    val days: Map<LocalDate, DailyAggregate>,
)

private suspend fun loadAggregatePreview(
    usage: UsageStore,
    today: LocalDate,
): AggregatePreview {
    val firstDay = today.minusDays(29)
    val totals = usage.totals(firstDay, today)
    val appsByDate = totals.apps.groupBy { it.hour.date }
    val observedDates =
        totals.coverage.keys
            .map { it.date }
            .toSet()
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
                screenOnMillis = null,
                unlockProxyCount = null,
                byPackage = apps,
            )
        }
    return AggregatePreview(firstDay, today.plusDays(1), days)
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
