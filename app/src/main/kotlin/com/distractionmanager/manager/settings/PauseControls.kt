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
import androidx.lifecycle.compose.LifecycleEventEffect
import com.distractionmanager.manager.R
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
internal fun PauseControls() {
    val context = LocalContext.current.applicationContext
    val store = remember(context) { PauseStore(context) }
    val scope = rememberCoroutineScope()
    var deadline by remember(store) { mutableStateOf(store.activeUntil(Instant.now())) }
    var saving by remember { mutableStateOf(false) }
    var saveFailed by remember { mutableStateOf(false) }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        deadline = store.activeUntil(Instant.now())
    }
    LaunchedEffect(deadline) {
        val end = deadline ?: return@LaunchedEffect
        // Periodically sample wall time while visible so a clock edit cannot leave stale status.
        while (deadline == end) {
            val remaining = Duration.between(Instant.now(), end).toMillis()
            if (remaining <= 0) {
                deadline = null
            } else {
                delay(remaining.coerceAtMost(60_000))
            }
        }
    }

    fun save(update: () -> Boolean) {
        if (saving) return
        saving = true
        scope.launch {
            try {
                saveFailed = !withContext(Dispatchers.IO) { update() }
                deadline = store.activeUntil(Instant.now())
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
                        onClick = { save { store.activate(period, Instant.now(), ZoneId.systemDefault()) } },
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
                TextButton(onClick = { save { store.resume(Instant.now()) } }, enabled = !saving) {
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
