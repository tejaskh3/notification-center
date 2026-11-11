package com.distractionmanager.manager.settings

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.distractionmanager.manager.DistractionManagerApplication
import com.distractionmanager.manager.R
import com.distractionmanager.manager.storage.DEFAULT_INBOX_RETENTION_DAYS
import kotlinx.coroutines.launch

internal class InboxRetention(
    context: Context,
) {
    private val preferences = context.getSharedPreferences("inbox_retention", Context.MODE_PRIVATE)

    fun days(): Int =
        preferences
            .getInt(RETENTION_DAYS, DEFAULT_INBOX_RETENTION_DAYS)
            .takeIf { it in RETENTION_OPTIONS } ?: DEFAULT_INBOX_RETENTION_DAYS

    fun select(days: Int) {
        require(days in RETENTION_OPTIONS)
        preferences.edit().putInt(RETENTION_DAYS, days).apply()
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
    Column {
        Text(stringResource(R.string.inbox_retention_title), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.inbox_retention_explanation))
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            RETENTION_OPTIONS.forEachIndexed { index, choice ->
                SegmentedButton(
                    selected = choice == days,
                    enabled = !saving,
                    onClick = {
                        if (!saving && choice != days) {
                            saving = true
                            scope.launch {
                                try {
                                    if (app.selectInboxRetention(generation, choice)) days = choice
                                } finally {
                                    saving = false
                                }
                            }
                        }
                    },
                    shape = SegmentedButtonDefaults.itemShape(index, RETENTION_OPTIONS.size),
                ) {
                    Text(stringResource(R.string.inbox_retention_days, choice))
                }
            }
        }
    }
}

private val RETENTION_OPTIONS = listOf(7, DEFAULT_INBOX_RETENTION_DAYS, 90)
private const val RETENTION_DAYS = "retention_days"
