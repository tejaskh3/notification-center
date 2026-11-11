package com.distractionmanager.manager.insights

import android.database.sqlite.SQLiteException
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.distractionmanager.manager.R
import com.distractionmanager.manager.storage.UsageStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.Collator
import java.time.LocalDate

private sealed interface DisplayApps {
    data object Loading : DisplayApps

    data object Failed : DisplayApps

    data class Ready(
        val rows: List<DisplayAppRow>,
    ) : DisplayApps
}

private data class DisplayAppRow(
    val packageName: String,
    val label: String,
    val hidden: Boolean,
)

@Composable
internal fun InsightsDisplayRoute(
    usageStore: UsageStore,
    displayStore: InsightsDisplayStore,
    refreshRevision: Int,
    saveHidden: suspend (String, Boolean) -> Boolean,
    back: () -> Unit,
) {
    val packages = LocalContext.current.applicationContext.packageManager
    val scope = rememberCoroutineScope()
    var reload by remember { mutableIntStateOf(0) }
    var saving by remember { mutableStateOf(false) }
    var failedToSave by remember { mutableStateOf(false) }
    val data = remember(usageStore, displayStore) { mutableStateOf<DisplayApps>(DisplayApps.Loading) }

    LaunchedEffect(data, refreshRevision, reload) {
        data.value =
            try {
                withContext(Dispatchers.IO) {
                    val today = LocalDate.now()
                    val hidden = displayStore.hiddenPackages()
                    val observed = usageStore.observedPackages(today.minusDays(MONTH_USAGE_DAYS - 1L), today)
                    val collator = Collator.getInstance()
                    val rows =
                        (hidden + observed)
                            .map { packageName ->
                                DisplayAppRow(packageName, packages.labelFor(packageName), packageName in hidden)
                            }.sortedWith(compareBy(collator, DisplayAppRow::label).thenBy(DisplayAppRow::packageName))
                    DisplayApps.Ready(rows)
                }
            } catch (_: SQLiteException) {
                DisplayApps.Failed
            }
    }

    fun setHidden(
        row: DisplayAppRow,
        hidden: Boolean,
    ) {
        if (saving || hidden == row.hidden) return
        saving = true
        failedToSave = false
        scope.launch {
            try {
                if (saveHidden(row.packageName, hidden)) {
                    val ready = data.value as? DisplayApps.Ready
                    if (ready != null) {
                        data.value =
                            DisplayApps.Ready(
                                ready.rows.map { if (it.packageName == row.packageName) it.copy(hidden = hidden) else it },
                            )
                    }
                    reload++
                } else {
                    failedToSave = true
                }
            } finally {
                saving = false
            }
        }
    }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Box(modifier = Modifier.windowInsetsPadding(WindowInsets.safeDrawing), contentAlignment = Alignment.TopCenter) {
            LazyColumn(
                modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth(),
                contentPadding = PaddingValues(24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item {
                    TextButton(onClick = back) { Text(stringResource(R.string.insights_back_to_insights)) }
                    Text(
                        stringResource(R.string.insights_display_title),
                        modifier = Modifier.semantics { heading() },
                        style = MaterialTheme.typography.headlineLarge,
                    )
                    Text(stringResource(R.string.insights_display_description))
                }

                if (failedToSave) {
                    item { Text(stringResource(R.string.insights_display_save_failed), color = MaterialTheme.colorScheme.error) }
                }
                when (val apps = data.value) {
                    DisplayApps.Loading -> item { Text(stringResource(R.string.insights_loading)) }
                    DisplayApps.Failed ->
                        item {
                            Text(stringResource(R.string.insights_display_load_failed), color = MaterialTheme.colorScheme.error)
                            TextButton(onClick = { reload++ }) { Text(stringResource(R.string.inbox_refresh)) }
                        }
                    is DisplayApps.Ready -> {
                        if (apps.rows.isEmpty()) item { Text(stringResource(R.string.insights_display_empty)) }
                        items(apps.rows, key = DisplayAppRow::packageName) { row ->
                            Row(
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .toggleable(value = row.hidden, enabled = !saving, role = Role.Switch) { setHidden(row, it) }
                                        .padding(vertical = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(row.label, modifier = Modifier.weight(1f))
                                Switch(checked = row.hidden, onCheckedChange = null, enabled = !saving)
                            }
                        }
                    }
                }
            }
        }
    }
}
