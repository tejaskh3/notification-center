package com.distractionmanager.manager.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.distractionmanager.manager.R
import com.distractionmanager.manager.platform.readAndroidClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
internal fun PauseControls(
    store: PauseStore,
    updatePause: suspend (PausePeriod?) -> Boolean,
    now: () -> Instant = Instant::now,
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current.applicationContext
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var deadline by remember(store) { mutableStateOf(store.activeUntil(now())) }
    var saving by remember { mutableStateOf(false) }
    var saveFailed by remember { mutableStateOf(false) }
    var refresh by remember { mutableIntStateOf(0) }

    LaunchedEffect(store, lifecycle, refresh) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                val reading = withContext(Dispatchers.IO) { readAndroidClock(context) }.copy(wallTime = now())
                val end = store.activeUntil(reading)
                deadline = end
                if (end == null) break
                delay(Duration.between(reading.wallTime, end).toMillis().coerceIn(1, 60_000))
            }
        }
    }

    fun save(period: PausePeriod?) {
        if (saving) return
        saving = true
        scope.launch {
            try {
                saveFailed = !updatePause(period)
                refresh++
            } finally {
                saving = false
            }
        }
    }

    OutlinedCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                stringResource(R.string.pause_title),
                modifier = Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleMedium,
            )
            Text(stringResource(R.string.pause_description))
            val activeDeadline = deadline
            if (activeDeadline == null) {
                for (period in PausePeriod.entries) {
                    val label =
                        when (period) {
                            PausePeriod.THIRTY_MINUTES -> R.string.pause_thirty_minutes
                            PausePeriod.ONE_HOUR -> R.string.pause_one_hour
                            PausePeriod.UNTIL_TOMORROW -> R.string.pause_until_tomorrow
                        }
                    TextButton(
                        onClick = { save(period) },
                        enabled = !saving,
                    ) {
                        Text(stringResource(label))
                    }
                }
            } else {
                val formatted =
                    DateTimeFormatter
                        .ofLocalizedDateTime(FormatStyle.SHORT)
                        .withZone(ZoneId.systemDefault())
                        .format(activeDeadline)
                Text(
                    stringResource(R.string.pause_ends_at, formatted),
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
                TextButton(onClick = { save(null) }, enabled = !saving) {
                    Text(stringResource(R.string.pause_resume))
                }
            }
            if (saveFailed) {
                Text(
                    stringResource(R.string.pause_save_failed),
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
        }
    }
}
