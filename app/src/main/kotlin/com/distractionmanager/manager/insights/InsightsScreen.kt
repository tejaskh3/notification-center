package com.distractionmanager.manager.insights

import android.content.Intent
import android.content.pm.PackageManager
import android.database.SQLException
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.distractionmanager.domain.share.WeeklyShareCard
import com.distractionmanager.manager.R
import com.distractionmanager.manager.share.WeeklyPreviewRoute
import com.distractionmanager.manager.storage.NotificationCountStore
import com.distractionmanager.manager.storage.UsageStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

internal enum class InsightsPeriod(
    val title: Int,
    val days: Int,
) {
    TODAY(R.string.insights_today, RECENT_USAGE_DAYS),
    WEEK(R.string.insights_week, RECENT_USAGE_DAYS),
    MONTH(R.string.insights_month, MONTH_USAGE_DAYS),
}

private sealed interface InsightsScreenData {
    data object Loading : InsightsScreenData

    data object Failed : InsightsScreenData

    data class Ready(
        val summary: InsightsToday,
        val appLabels: Map<String, String>,
        val range: UsageTrendRange,
        val trends: UsageTrends?,
        val observation: ForegroundObservation?,
    ) : InsightsScreenData
}

@Composable
internal fun InsightsRoute(
    store: UsageStore,
    notificationCounts: NotificationCountStore,
    notificationCoverageInterrupted: Boolean,
    lastCountInterruption: Long? = null,
    prepareWeeklyShare: suspend (WeeklyShareCard) -> Intent?,
    displayStore: InsightsDisplayStore,
    saveHidden: suspend (String, Boolean) -> Boolean,
    refreshRevision: Int,
    usageGranted: Boolean,
    usageSettingsUnavailable: Boolean,
    openUsageSettings: () -> Unit,
    backToInbox: () -> Unit,
) {
    val packages = LocalContext.current.applicationContext.packageManager
    var period by rememberSaveable { mutableStateOf(InsightsPeriod.TODAY) }
    var appPackage by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedDay by rememberSaveable { mutableStateOf<Long?>(null) }
    var showingWeekly by rememberSaveable { mutableStateOf(false) }
    var showingDisplay by rememberSaveable { mutableStateOf(false) }
    if (showingWeekly) {
        BackHandler { showingWeekly = false }
        WeeklyPreviewRoute(store, notificationCounts, refreshRevision, prepareWeeklyShare, backToInsights = { showingWeekly = false })
        return
    }
    if (showingDisplay) {
        BackHandler { showingDisplay = false }
        InsightsDisplayRoute(store, displayStore, refreshRevision, saveHidden, back = { showingDisplay = false })
        return
    }
    var usageLoadAttempt by remember { mutableIntStateOf(0) }
    val data =
        remember(store, displayStore, refreshRevision, period, usageLoadAttempt) {
            mutableStateOf<InsightsScreenData>(InsightsScreenData.Loading)
        }
    LaunchedEffect(data) {
        data.value =
            try {
                withContext(Dispatchers.IO) {
                    val now = Instant.ofEpochMilli(System.currentTimeMillis()).atZone(ZoneId.systemDefault())
                    val today = now.toLocalDate()
                    val hidden = displayStore.hiddenPackages()
                    val totals = store.totals(today.minusDays(period.days - 1L), today).showingApps(hidden)
                    val summary = summarizeRecentUsage(totals, now)
                    val range = UsageTrendRange(totals, now, period.days)
                    val trends = if (period == InsightsPeriod.TODAY) null else range.trends()
                    val labels = (trends?.apps ?: summary.topApps).associate { it.packageName to packages.labelFor(it.packageName) }
                    val observation =
                        if (period == InsightsPeriod.TODAY) {
                            try {
                                val recent = store.totals(today.minusDays(2), today.minusDays(1), now.zone).showingApps(hidden)
                                compareRecentForeground(recent, now)
                            } catch (_: SQLException) {
                                null
                            }
                        } else {
                            null
                        }
                    InsightsScreenData.Ready(summary, labels, range, trends, observation)
                }
            } catch (_: SQLException) {
                InsightsScreenData.Failed
            }
    }
    val closeApp = {
        appPackage = null
        selectedDay = null
    }
    LaunchedEffect(data.value, appPackage) {
        val packageName = appPackage
        val ready = data.value as? InsightsScreenData.Ready
        if (packageName != null && ready?.range?.hasApp(packageName) == false) closeApp()
    }
    BackHandler(enabled = appPackage != null, onBack = closeApp)
    InsightsScreen(
        data = data.value,
        period = period,
        selectPeriod = { period = it },
        retryUsage = { usageLoadAttempt++ },
        appPackage = appPackage,
        selectedDay = selectedDay?.let(LocalDate::ofEpochDay),
        selectDay = { selectedDay = it.toEpochDay() },
        openApp = {
            appPackage = it
            selectedDay = null
        },
        closeApp = closeApp,
        openWeekly = { showingWeekly = true },
        openDisplay = { showingDisplay = true },
        notificationsToday = {
            NotificationTodayRoute(notificationCounts, notificationCoverageInterrupted, lastCountInterruption)
        },
        usageGranted = usageGranted,
        usageSettingsUnavailable = usageSettingsUnavailable,
        openUsageSettings = openUsageSettings,
        backToInbox = backToInbox,
    )
}

@Composable
private fun InsightsScreen(
    data: InsightsScreenData,
    period: InsightsPeriod,
    selectPeriod: (InsightsPeriod) -> Unit,
    retryUsage: () -> Unit,
    appPackage: String?,
    selectedDay: LocalDate?,
    selectDay: (LocalDate) -> Unit,
    openApp: (String) -> Unit,
    closeApp: () -> Unit,
    openWeekly: () -> Unit,
    openDisplay: () -> Unit,
    notificationsToday: @Composable () -> Unit,
    usageGranted: Boolean,
    usageSettingsUnavailable: Boolean,
    openUsageSettings: () -> Unit,
    backToInbox: () -> Unit,
) {
    val dateFormatter = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
    val overviewScroll = rememberLazyListState()
    val detailScroll = key(appPackage) { rememberLazyListState() }
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
        contentColor = MaterialTheme.colorScheme.onBackground,
    ) {
        Box(modifier = Modifier.windowInsetsPadding(WindowInsets.safeDrawing), contentAlignment = Alignment.TopCenter) {
            LazyColumn(
                state = if (appPackage == null) overviewScroll else detailScroll,
                modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth(),
                contentPadding = PaddingValues(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                item {
                    if (appPackage == null) {
                        TextButton(onClick = backToInbox) { Text(stringResource(R.string.setup_back_to_inbox)) }
                        Text(
                            stringResource(R.string.insights_title),
                            modifier = Modifier.semantics { heading() },
                            style = MaterialTheme.typography.headlineLarge,
                        )
                        TextButton(onClick = openWeekly) { Text(stringResource(R.string.weekly_preview_title)) }
                        InsightsPeriodControls(period, selectPeriod)
                        TextButton(onClick = openDisplay) { Text(stringResource(R.string.insights_display_title)) }
                    } else {
                        TextButton(onClick = closeApp) { Text(stringResource(R.string.insights_back_to_insights)) }
                    }
                }

                if (!usageGranted && appPackage == null) {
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

                if (period == InsightsPeriod.TODAY && appPackage == null) {
                    item(key = "notifications-today") { notificationsToday() }
                }

                when (data) {
                    InsightsScreenData.Loading -> item { Text(stringResource(R.string.insights_loading)) }
                    InsightsScreenData.Failed ->
                        item {
                            Column {
                                Text(
                                    stringResource(R.string.insights_load_failed),
                                    color = MaterialTheme.colorScheme.error,
                                )
                                TextButton(onClick = retryUsage) {
                                    Text(stringResource(R.string.insights_retry_loading))
                                }
                            }
                        }
                    is InsightsScreenData.Ready ->
                        when {
                            appPackage != null ->
                                appDetailItems(
                                    data.range,
                                    appPackage,
                                    data.appLabels[appPackage] ?: appPackage,
                                    selectedDay,
                                    selectDay,
                                )
                            data.trends != null ->
                                trendItems(
                                    data.trends,
                                    period.days,
                                    data.appLabels,
                                    openApp,
                                )
                            else -> {
                                item {
                                    UsageDayCard(
                                        summary = data.summary,
                                        labels = data.appLabels,
                                        openApp = openApp,
                                    )
                                }
                                data.observation?.let { observation ->
                                    item { ForegroundObservationText(observation, dateFormatter) }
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
}

@Composable
internal fun InsightsPeriodControls(
    period: InsightsPeriod,
    selectPeriod: (InsightsPeriod) -> Unit,
) {
    FlowRow(
        modifier = Modifier.selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        for (option in InsightsPeriod.entries) {
            val selected = period == option
            Row(
                modifier =
                    Modifier
                        .heightIn(min = 48.dp)
                        .widthIn(min = 48.dp)
                        .selectable(selected = selected, role = Role.RadioButton, onClick = { selectPeriod(option) })
                        .padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = selected, onClick = null)
                Text(stringResource(option.title), style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@Composable
private fun ForegroundObservationText(
    observation: ForegroundObservation,
    dates: DateTimeFormatter,
) {
    val label = if (observation.change.isNegative) R.string.insights_foreground_lower else R.string.insights_foreground_higher
    Text(
        stringResource(
            label,
            formatUsageDuration(observation.change.abs()),
            dates.format(observation.recentDate),
            dates.format(observation.previousDate),
        ),
    )
}

@Composable
private fun UsageDayCard(
    summary: InsightsToday,
    labels: Map<String, String>,
    openApp: (String) -> Unit,
) {
    OutlinedCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            InsightsHeading(stringResource(R.string.insights_today))
            TodayDeviceMetrics(summary.device)
            if (summary.today.coverage == null) {
                Text(stringResource(R.string.insights_no_observed_data))
            } else {
                Text(stringResource(R.string.insights_foreground_time, formatUsageDuration(summary.foreground)))
                Text(coverageLabel(summary.today))
                if (summary.topApps.isNotEmpty()) {
                    InsightsHeading(stringResource(R.string.insights_top_apps))
                    summary.topApps.forEach { app ->
                        UsageAppLink(app, labels[app.packageName] ?: app.packageName, openApp)
                    }
                }
            }
        }
    }
}

@Composable
private fun TodayDeviceMetrics(device: TodayDeviceUsage?) {
    val screenOn = device?.screenOn
    val observedUnlocks = device?.observedUnlocks
    val screenLabel =
        if (screenOn == null) {
            stringResource(R.string.insights_screen_on_unavailable)
        } else {
            stringResource(R.string.insights_screen_on, formatUsageDuration(screenOn))
        }
    val unlocksLabel =
        if (observedUnlocks == null) {
            stringResource(R.string.insights_unlocks_unavailable)
        } else {
            stringResource(R.string.insights_observed_unlocks, observedUnlocks)
        }
    Text(if (screenOn != null && device.screenPartial) stringResource(R.string.insights_partial_metric, screenLabel) else screenLabel)
    Text(
        if (observedUnlocks != null && device.unlocksPartial) {
            stringResource(R.string.insights_partial_metric, unlocksLabel)
        } else {
            unlocksLabel
        },
    )
}

@Composable
private fun coverageLabel(day: UsageDay): String {
    val coverage = day.coverage ?: return stringResource(R.string.insights_no_observed_data)
    val label = if (day.isPartial) R.string.insights_partial_coverage else R.string.insights_observed_coverage
    return stringResource(label, formatUsageDuration(coverage))
}

@Composable
internal fun InsightsHeading(text: String) {
    Text(text, modifier = Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
}

@Composable
internal fun formatUsageDuration(duration: Duration): String {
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
internal fun PackageManager.labelFor(packageName: String): String =
    try {
        getApplicationLabel(getApplicationInfo(packageName, 0)).toString().ifBlank { packageName }
    } catch (_: PackageManager.NameNotFoundException) {
        packageName
    }
