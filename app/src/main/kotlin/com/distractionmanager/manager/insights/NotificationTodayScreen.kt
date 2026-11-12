package com.distractionmanager.manager.insights

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.SQLException
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.distractionmanager.manager.R
import com.distractionmanager.manager.storage.DailyNotificationCountRecord
import com.distractionmanager.manager.storage.NotificationCountStore
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import java.time.LocalDate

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

private sealed interface NotificationTodayState {
    data object Loading : NotificationTodayState

    data object Unavailable : NotificationTodayState

    data object Failed : NotificationTodayState

    data class Observed(
        val totals: ObservedNotificationTotals,
    ) : NotificationTodayState
}

@Composable
internal fun NotificationTodayRoute(
    store: NotificationCountStore,
    coverageInterrupted: Boolean,
) {
    val state = remember(store) { mutableStateOf<NotificationTodayState>(NotificationTodayState.Loading) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val context = LocalContext.current.applicationContext
    LaunchedEffect(state, lifecycle, context) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            store
                .observeDailyCounts(observeLocalDates(context))
                .catch { failure ->
                    if (failure !is SQLException) throw failure
                    state.value = NotificationTodayState.Failed
                }.collect { rows ->
                    val totals = summarizeObservedNotifications(rows)
                    state.value = if (totals == null) NotificationTodayState.Unavailable else NotificationTodayState.Observed(totals)
                }
        }
    }

    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            InsightsHeading(stringResource(R.string.insights_notifications_today))
            when (val current = state.value) {
                NotificationTodayState.Loading -> Text(stringResource(R.string.insights_notifications_loading))
                NotificationTodayState.Unavailable -> Text(stringResource(R.string.insights_notifications_unavailable))
                NotificationTodayState.Failed ->
                    Text(stringResource(R.string.insights_notifications_failed), color = MaterialTheme.colorScheme.error)
                is NotificationTodayState.Observed -> {
                    Text(stringResource(R.string.insights_notifications_observed, current.totals.observed))
                    current.totals.leftToAndroid?.let { Text(stringResource(R.string.insights_notifications_left_to_android, it)) }
                    current.totals.confirmedHeld?.let { Text(stringResource(R.string.insights_notifications_confirmed_held, it)) }
                }
            }
            if (coverageInterrupted) {
                Text(
                    stringResource(R.string.setup_notification_coverage_interrupted),
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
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
