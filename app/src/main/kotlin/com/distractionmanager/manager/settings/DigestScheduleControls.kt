package com.distractionmanager.manager.settings

import android.app.TimePickerDialog
import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.distractionmanager.domain.digest.DigestSlotSchedule
import com.distractionmanager.manager.DistractionManagerApplication
import com.distractionmanager.manager.R
import kotlinx.coroutines.launch
import java.time.LocalTime
import java.time.format.DateTimeFormatter

@Composable
internal fun DigestScheduleControls() {
    val context = LocalContext.current
    val app = context.applicationContext as DistractionManagerApplication
    val store = app.digestScheduleStore
    val generation = app.resetGeneration
    val scope = rememberCoroutineScope()
    var schedule by remember(store) { mutableStateOf(store.read().schedule) }
    var saving by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }

    fun save(updated: DigestSlotSchedule) {
        if (saving || updated == schedule) return
        saving = true
        failed = false
        scope.launch {
            try {
                if (app.saveDigestSchedule(generation, updated)) schedule = updated else failed = true
            } finally {
                saving = false
            }
        }
    }

    val use24HourClock = DateFormat.is24HourFormat(context)
    val timePattern = if (use24HourClock) "HH:mm" else "h:mm a"
    val timeFormatter = remember(timePattern) { DateTimeFormatter.ofPattern(timePattern) }
    val title = stringResource(R.string.digest_schedule_title)
    OutlinedCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.digest_schedule_availability))
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .toggleable(
                            value = schedule.enabled,
                            enabled = !saving,
                            role = Role.Switch,
                            onValueChange = { save(schedule.copy(enabled = it)) },
                        ),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(R.string.digest_schedule_enable), modifier = Modifier.weight(1f))
                Switch(checked = schedule.enabled, onCheckedChange = null, enabled = !saving)
            }
            DigestSlotList(
                title = stringResource(R.string.digest_schedule_weekdays),
                minutes = schedule.weekdayMinutes,
                timeFormatter = timeFormatter,
                editable = !saving,
                update = { save(schedule.copy(weekdayMinutes = it)) },
            )
            DigestSlotList(
                title = stringResource(R.string.digest_schedule_weekends),
                minutes = schedule.weekendMinutes,
                timeFormatter = timeFormatter,
                editable = !saving,
                update = { save(schedule.copy(weekendMinutes = it)) },
            )
            if (failed) {
                Text(
                    stringResource(R.string.digest_schedule_save_failed),
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

@Composable
internal fun DigestSlotList(
    title: String,
    minutes: Set<Int>,
    timeFormatter: DateTimeFormatter,
    editable: Boolean,
    update: (Set<Int>) -> Unit,
) {
    val context = LocalContext.current
    val use24HourClock = DateFormat.is24HourFormat(context)
    var picking by remember { mutableStateOf(false) }
    val currentMinutes by rememberUpdatedState(minutes)
    val currentUpdate by rememberUpdatedState(update)
    val canEdit by rememberUpdatedState(editable)
    if (picking) {
        DisposableEffect(context, use24HourClock) {
            val now = LocalTime.now()
            val dialog =
                TimePickerDialog(
                    context,
                    { _, hour, minute ->
                        if (canEdit && currentMinutes.size < 4) currentUpdate(currentMinutes + (hour * 60 + minute))
                    },
                    now.hour,
                    now.minute,
                    use24HourClock,
                )
            dialog.setOnDismissListener { picking = false }
            dialog.show()
            onDispose {
                dialog.setOnDismissListener(null)
                dialog.dismiss()
            }
        }
    }
    Text(title, modifier = Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall)
    for (minute in minutes.sorted()) {
        val label = LocalTime.of(minute / 60, minute % 60).format(timeFormatter)
        TextButton(onClick = { update(minutes - minute) }, enabled = editable) {
            Text(stringResource(R.string.digest_schedule_remove_time, label, title))
        }
    }
    TextButton(
        onClick = { picking = true },
        enabled = editable && minutes.size < 4,
    ) {
        Text(stringResource(R.string.digest_schedule_add_time, title))
    }
}
