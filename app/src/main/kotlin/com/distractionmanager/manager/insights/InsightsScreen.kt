package com.distractionmanager.manager.insights

import android.content.pm.PackageManager
import android.database.sqlite.SQLiteException
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.distractionmanager.manager.R
import com.distractionmanager.manager.storage.UsageStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

internal sealed interface InsightsScreenData {
    data object Loading : InsightsScreenData

    data object Failed : InsightsScreenData

    data class Ready(
        val summary: InsightsToday,
        val appLabels: Map<String, String>,
    ) : InsightsScreenData
}

@Composable
internal fun InsightsRoute(
    store: UsageStore,
    refreshRevision: Int,
    usageGranted: Boolean,
    usageSettingsUnavailable: Boolean,
    openUsageSettings: () -> Unit,
    backToInbox: () -> Unit,
) {
    val packages = LocalContext.current.applicationContext.packageManager
    val data = remember(store, refreshRevision) { mutableStateOf<InsightsScreenData>(InsightsScreenData.Loading) }
    LaunchedEffect(data) {
        data.value =
            try {
                withContext(Dispatchers.IO) {
                    val now = Instant.ofEpochMilli(System.currentTimeMillis()).atZone(ZoneId.systemDefault())
                    val today = now.toLocalDate()
                    val summary = summarizeRecentUsage(store.totals(today.minusDays(RECENT_USAGE_DAYS - 1L), today), now)
                    val labels = summary.topApps.associate { it.packageName to packages.labelFor(it.packageName) }
                    InsightsScreenData.Ready(summary, labels)
                }
            } catch (_: SQLiteException) {
                InsightsScreenData.Failed
            }
    }
    InsightsScreen(data.value, usageGranted, usageSettingsUnavailable, openUsageSettings, backToInbox)
}

@Composable
internal fun InsightsScreen(
    data: InsightsScreenData,
    usageGranted: Boolean,
    usageSettingsUnavailable: Boolean,
    openUsageSettings: () -> Unit,
    backToInbox: () -> Unit,
) {
    val dateFormatter = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
        contentColor = MaterialTheme.colorScheme.onBackground,
    ) {
        Box(modifier = Modifier.windowInsetsPadding(WindowInsets.safeDrawing), contentAlignment = Alignment.TopCenter) {
            LazyColumn(
                modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth(),
                contentPadding = PaddingValues(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                item {
                    TextButton(onClick = backToInbox) { Text(stringResource(R.string.setup_back_to_inbox)) }
                    Text(
                        stringResource(R.string.insights_title),
                        modifier = Modifier.semantics { heading() },
                        style = MaterialTheme.typography.headlineLarge,
                    )
                }

                if (!usageGranted) {
                    item {
                        OutlinedCard(modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(16.dp)) {
                                Text(stringResource(R.string.insights_access_off), style = MaterialTheme.typography.titleMedium)
                                Text(stringResource(R.string.insights_access_explanation))
                                TextButton(onClick = openUsageSettings) {
                                    Text(stringResource(R.string.setup_usage_open_settings))
                                }
                                if (usageSettingsUnavailable) {
                                    Text(
                                        stringResource(R.string.setup_usage_settings_unavailable),
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                }
                            }
                        }
                    }
                }

                when (data) {
                    InsightsScreenData.Loading -> item { Text(stringResource(R.string.insights_loading)) }
                    InsightsScreenData.Failed -> item { Text(stringResource(R.string.insights_load_failed)) }
                    is InsightsScreenData.Ready -> {
                        item {
                            UsageDayCard(
                                title = stringResource(R.string.insights_today),
                                day = data.summary.today,
                                foreground = data.summary.foreground,
                                topApps = data.summary.topApps,
                                labels = data.appLabels,
                            )
                        }
                        item { InsightsHeading(stringResource(R.string.insights_recent_days)) }
                        items(data.summary.recentDays, key = { it.date.toEpochDay() }) { day ->
                            Text(
                                stringResource(
                                    R.string.insights_recent_coverage,
                                    dateFormatter.format(day.date),
                                    coverageLabel(day),
                                ),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun UsageDayCard(
    title: String,
    day: UsageDay,
    foreground: Duration,
    topApps: List<AppForeground>,
    labels: Map<String, String>,
) {
    OutlinedCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            InsightsHeading(title)
            if (day.coverage == null) {
                Text(stringResource(R.string.insights_no_observed_data))
            } else {
                Text(stringResource(R.string.insights_foreground_time, formatUsageDuration(foreground)))
                Text(coverageLabel(day))
                if (topApps.isNotEmpty()) {
                    InsightsHeading(stringResource(R.string.insights_top_apps))
                    topApps.forEach { app ->
                        Text(
                            stringResource(
                                R.string.insights_app_time,
                                labels[app.packageName] ?: app.packageName,
                                formatUsageDuration(app.duration),
                            ),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun coverageLabel(day: UsageDay): String {
    val coverage = day.coverage ?: return stringResource(R.string.insights_no_observed_data)
    val label = if (day.isPartial) R.string.insights_partial_coverage else R.string.insights_observed_coverage
    return stringResource(label, formatUsageDuration(coverage))
}

@Composable
private fun InsightsHeading(text: String) {
    Text(text, modifier = Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
}

@Composable
private fun formatUsageDuration(duration: Duration): String {
    val hours = duration.toHours().toInt()
    val minutes = (duration.toMinutes() % 60).toInt()
    val seconds = (duration.seconds % 60).toInt()
    return when {
        hours > 0 -> stringResource(R.string.insights_hours_minutes, hours, minutes)
        minutes > 0 -> pluralStringResource(R.plurals.insights_minutes, minutes, minutes)
        duration.isZero -> stringResource(R.string.insights_zero_time)
        seconds == 0 -> stringResource(R.string.insights_under_second)
        else -> pluralStringResource(R.plurals.insights_seconds, seconds, seconds)
    }
}

@Suppress("DEPRECATION") // The flags overload requires API 33.
private fun PackageManager.labelFor(packageName: String): String =
    try {
        getApplicationLabel(getApplicationInfo(packageName, 0)).toString().ifBlank { packageName }
    } catch (_: PackageManager.NameNotFoundException) {
        packageName
    }
