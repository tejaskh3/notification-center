package com.distractionmanager.manager.focus

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.distractionmanager.domain.focus.FocusWindowKind
import com.distractionmanager.manager.R
import java.time.DayOfWeek
import java.time.format.TextStyle
import java.util.Locale

@Composable
internal fun FocusScheduleFields(
    current: FocusDraft,
    enabled: Boolean,
    update: (FocusDraft) -> Unit,
) {
    OutlinedTextField(
        value = current.name,
        enabled = enabled,
        onValueChange = { update(current.copy(name = it.take(80))) },
        label = { Text(stringResource(R.string.focus_name)) },
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
    )
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val sleep = stringResource(R.string.focus_sleep)
        val work = stringResource(R.string.focus_work)
        val study = stringResource(R.string.focus_study)
        TextButton(enabled = enabled, onClick = {
            update(current.copy(name = sleep, start = "22:00", end = "07:00", days = DayOfWeek.entries.toSet()))
        }) { Text(sleep) }
        TextButton(enabled = enabled, onClick = {
            update(current.copy(name = work, start = "09:00", end = "17:00", days = weekdays))
        }) { Text(work) }
        TextButton(enabled = enabled, onClick = {
            update(current.copy(name = study, start = "18:00", end = "20:00", days = weekdays))
        }) { Text(study) }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FocusWindowKind.entries.forEach { kind ->
            FilterChip(
                selected = kind == current.kind,
                enabled = enabled,
                onClick = { update(current.copy(kind = kind)) },
                label = {
                    Text(stringResource(if (kind == FocusWindowKind.HOLD) R.string.focus_hold else R.string.focus_delivery))
                },
            )
        }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        DayOfWeek.entries.forEach { day ->
            FilterChip(
                selected = day in current.days,
                enabled = enabled,
                onClick = {
                    update(current.copy(days = if (day in current.days) current.days - day else current.days + day))
                },
                label = { Text(day.getDisplayName(TextStyle.SHORT, Locale.getDefault())) },
            )
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = current.start,
            enabled = enabled,
            onValueChange = { update(current.copy(start = it.take(5))) },
            label = { Text(stringResource(R.string.focus_start)) },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
        )
        OutlinedTextField(
            value = current.end,
            enabled = enabled,
            onValueChange = { update(current.copy(end = it.take(5))) },
            label = { Text(stringResource(R.string.focus_end)) },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
        )
    }
}

private val weekdays = DayOfWeek.entries.take(5).toSet()
