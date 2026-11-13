package com.distractionmanager.manager.settings

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.distractionmanager.manager.DistractionManagerApplication
import com.distractionmanager.manager.R
import com.distractionmanager.manager.storage.DEFAULT_INBOX_RETENTION_DAYS
import kotlinx.coroutines.launch

internal class InboxRetention(
    private val preferences: SharedPreferences,
) {
    constructor(context: Context) : this(context.getSharedPreferences("inbox_retention", Context.MODE_PRIVATE))

    fun days(): Int =
        preferences
            .getInt(RETENTION_DAYS, DEFAULT_INBOX_RETENTION_DAYS)
            .takeIf { it in RETENTION_OPTIONS } ?: DEFAULT_INBOX_RETENTION_DAYS

    fun select(days: Int): Boolean {
        require(days in RETENTION_OPTIONS)
        val previous = preferences.all[RETENTION_DAYS] as? Int
        if (preferences.edit().putInt(RETENTION_DAYS, days).commit()) return true

        // A failed commit can still update Android's in-memory preferences.
        val restore = preferences.edit()
        if (previous == null) restore.remove(RETENTION_DAYS) else restore.putInt(RETENTION_DAYS, previous)
        restore.apply()
        return false
    }
}

@Composable
internal fun InboxRetentionControls() {
    val app = LocalContext.current.applicationContext as DistractionManagerApplication
    val retention = app.inboxRetention
    val generation = app.resetGeneration
    val scope = rememberCoroutineScope()
    var days by remember(retention) { mutableIntStateOf(retention.days()) }
    var saving by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    Column {
        Text(stringResource(R.string.inbox_retention_title), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.inbox_retention_explanation))
        Column(modifier = Modifier.selectableGroup()) {
            for (choice in RETENTION_OPTIONS) {
                val selected = choice == days
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .selectable(
                                selected = selected,
                                enabled = !saving,
                                role = Role.RadioButton,
                                onClick = {
                                    if (!saving && !selected) {
                                        saving = true
                                        failed = false
                                        scope.launch {
                                            try {
                                                if (app.selectInboxRetention(generation, choice)) days = choice else failed = true
                                            } finally {
                                                saving = false
                                            }
                                        }
                                    }
                                },
                            ).padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = selected, onClick = null, enabled = !saving)
                    Text(stringResource(R.string.inbox_retention_days, choice))
                }
            }
        }
        if (failed) {
            Text(
                stringResource(R.string.inbox_retention_save_failed),
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

private val RETENTION_OPTIONS = listOf(7, DEFAULT_INBOX_RETENTION_DAYS, 90)
private const val RETENTION_DAYS = "retention_days"
