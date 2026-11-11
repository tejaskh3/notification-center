package com.distractionmanager.manager.insights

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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.distractionmanager.manager.R
import com.distractionmanager.manager.storage.DailyNotificationCountRecord
import com.distractionmanager.manager.storage.NotificationCountStore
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
    refreshRevision: Int,
    coverageInterrupted: Boolean,
) {
    val state = remember(store, refreshRevision) { mutableStateOf<NotificationTodayState>(NotificationTodayState.Loading) }
    LaunchedEffect(state) {
        state.value =
            try {
                val today = LocalDate.now()
                val totals = summarizeObservedNotifications(store.snapshot(today, today.plusDays(1)).rows)
                if (totals == null) NotificationTodayState.Unavailable else NotificationTodayState.Observed(totals)
            } catch (_: SQLException) {
                NotificationTodayState.Failed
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
