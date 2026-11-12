package com.distractionmanager.manager.insights

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.SQLException
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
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
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.distractionmanager.manager.R
import com.distractionmanager.manager.storage.DailyNotificationCountRecord
import com.distractionmanager.manager.storage.NotificationCountStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

internal data class ObservedNotificationTotals(
    val observed: Long,
    val leftToAndroid: Long?,
    val confirmedHeld: Long?,
)

internal fun summarizeObservedNotifications(rows: List<DailyNotificationCountRecord>): ObservedNotificationTotals? {
    val observed = rows.sumOf(DailyNotificationCountRecord::observed)
    if (observed == 0L) return null
    return ObservedNotificationTotals(
        observed,
        rows.sumOf(DailyNotificationCountRecord::leftToAndroid).takeIf { it > 0 },
        rows.sumOf(DailyNotificationCountRecord::confirmedHeld).takeIf { it > 0 },
    )
}

private data class AppNotificationTotals(
    val packageName: String,
    val totals: ObservedNotificationTotals,
)

private fun summarizeNotificationsByApp(rows: List<DailyNotificationCountRecord>): List<AppNotificationTotals> =
    rows
        .groupBy(DailyNotificationCountRecord::sourcePackage)
        .mapNotNull { (packageName, appRows) ->
            summarizeObservedNotifications(appRows)?.let { AppNotificationTotals(packageName, it) }
        }.sortedWith(compareByDescending<AppNotificationTotals> { it.totals.observed }.thenBy { it.packageName })

private sealed interface NotificationDayState {
    data object Loading : NotificationDayState

    data object Unavailable : NotificationDayState

    data object Failed : NotificationDayState

    data class Observed(
        val totals: ObservedNotificationTotals,
        val apps: List<AppNotificationTotals>,
    ) : NotificationDayState
}

@Composable
internal fun NotificationTodayRoute(
    store: NotificationCountStore,
    coverageInterrupted: Boolean,
    lastCountInterruption: Long? = null,
) {
    val today = remember { mutableStateOf(LocalDate.now()) }
    val selectedDay = rememberSaveable { mutableStateOf<Long?>(null) }
    val choosingDate = rememberSaveable { mutableStateOf(false) }
    val expanded = rememberSaveable { mutableStateOf(false) }
    val day = selectedDay.value?.let(LocalDate::ofEpochDay)?.takeIf { it < today.value } ?: today.value
    val state = remember(store, day) { mutableStateOf<NotificationDayState>(NotificationDayState.Loading) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val context = LocalContext.current.applicationContext
    val locale = LocalConfiguration.current.locales[0]
    val formatter = remember(locale) { DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale) }
    LaunchedEffect(lifecycle, context) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            observeLocalDates(context).collect { today.value = it }
        }
    }
    LaunchedEffect(state, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            store
                .observeDailyCounts(day)
                .catch { failure ->
                    if (failure !is SQLException) throw failure
                    state.value = NotificationDayState.Failed
                }.collect { rows ->
                    val totals = summarizeObservedNotifications(rows)
                    state.value =
                        if (totals == null) {
                            NotificationDayState.Unavailable
                        } else {
                            NotificationDayState.Observed(totals, summarizeNotificationsByApp(rows))
                        }
                }
        }
    }

    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            InsightsHeading(
                if (day == today.value) {
                    stringResource(R.string.insights_notifications_today)
                } else {
                    stringResource(R.string.insights_notifications_on_date, day.format(formatter))
                },
            )
            TextButton(onClick = { choosingDate.value = true }) {
                Text(stringResource(R.string.insights_notifications_choose_date))
            }
            when (val current = state.value) {
                NotificationDayState.Loading -> Text(stringResource(R.string.insights_notifications_loading))
                NotificationDayState.Unavailable ->
                    Text(
                        stringResource(
                            if (day == today.value) {
                                R.string.insights_notifications_unavailable
                            } else {
                                R.string.insights_notifications_date_unavailable
                            },
                        ),
                    )
                NotificationDayState.Failed ->
                    Text(stringResource(R.string.insights_notifications_failed), color = MaterialTheme.colorScheme.error)
                is NotificationDayState.Observed -> {
                    NotificationTotalsText(current.totals)
                    val toggleLabel =
                        if (expanded.value) R.string.insights_notifications_hide_apps else R.string.insights_notifications_show_apps
                    TextButton(onClick = { expanded.value = !expanded.value }) {
                        Text(stringResource(toggleLabel))
                    }
                    if (expanded.value) NotificationAppBreakdown(current.apps)
                }
            }
            val coverageMessage =
                when {
                    coverageInterrupted && day == today.value -> R.string.setup_notification_coverage_interrupted
                    day.toEpochDay() == lastCountInterruption -> R.string.insights_notifications_interrupted_day
                    else -> null
                }
            coverageMessage?.let {
                Text(
                    stringResource(it),
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
    if (choosingDate.value) {
        NotificationDateDialog(
            store = store,
            today = today.value,
            formatter = formatter,
            onSelect = { date ->
                selectedDay.value = date
                choosingDate.value = false
            },
            onDismiss = { choosingDate.value = false },
        )
    }
}

@Composable
private fun NotificationDateDialog(
    store: NotificationCountStore,
    today: LocalDate,
    formatter: DateTimeFormatter,
    onSelect: (Long?) -> Unit,
    onDismiss: () -> Unit,
) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val dates =
        produceState<Result<List<Long>>?>(null, store, today, lifecycle) {
            value = null
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                store
                    .observePastDays(today)
                    .catch { failure ->
                        if (failure !is SQLException) throw failure
                        value = Result.failure(failure)
                    }.collect { value = Result.success(it) }
            }
        }
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = MaterialTheme.shapes.large) {
            Column(Modifier.fillMaxWidth().padding(16.dp)) {
                InsightsHeading(stringResource(R.string.insights_notifications_choose_date))
                TextButton(onClick = { onSelect(null) }) {
                    Text(stringResource(R.string.insights_today))
                }
                val available = dates.value?.getOrNull()
                when {
                    dates.value == null -> Text(stringResource(R.string.insights_notifications_loading))
                    available == null -> Text(stringResource(R.string.insights_notifications_failed))
                    available.isEmpty() -> Text(stringResource(R.string.insights_notifications_no_past_days))
                    else -> {
                        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 280.dp)) {
                            items(available, key = { it }) { epochDay ->
                                TextButton(onClick = { onSelect(epochDay) }) {
                                    Text(LocalDate.ofEpochDay(epochDay).format(formatter))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NotificationAppBreakdown(apps: List<AppNotificationTotals>) {
    val packages = LocalContext.current.applicationContext.packageManager
    val packageNames = apps.map(AppNotificationTotals::packageName).sorted()
    val labels = remember(packages, packageNames) { mutableStateOf(emptyMap<String, String>()) }
    LaunchedEffect(labels) {
        labels.value = withContext(Dispatchers.IO) { packageNames.associateWith(packages::labelFor) }
    }
    apps.forEach { app ->
        Column {
            InsightsHeading(labels.value[app.packageName] ?: app.packageName)
            NotificationTotalsText(app.totals)
        }
    }
}

@Composable
private fun NotificationTotalsText(totals: ObservedNotificationTotals) {
    Text(stringResource(R.string.insights_notifications_observed, totals.observed))
    totals.leftToAndroid?.let { Text(stringResource(R.string.insights_notifications_left_to_android, it)) }
    totals.confirmedHeld?.let { Text(stringResource(R.string.insights_notifications_confirmed_held, it)) }
}

private fun observeLocalDates(context: Context) =
    callbackFlow {
        val receiver =
            object : BroadcastReceiver() {
                override fun onReceive(
                    context: Context,
                    intent: Intent,
                ) {
                    trySend(LocalDate.now())
                }
            }
        val filter =
            IntentFilter(Intent.ACTION_DATE_CHANGED).apply {
                addAction(Intent.ACTION_TIME_CHANGED)
                addAction(Intent.ACTION_TIMEZONE_CHANGED)
            }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        trySend(LocalDate.now())
        awaitClose { context.unregisterReceiver(receiver) }
    }.distinctUntilChanged()
