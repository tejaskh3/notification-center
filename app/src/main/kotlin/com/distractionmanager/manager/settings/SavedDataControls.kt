package com.distractionmanager.manager.settings

import android.database.sqlite.SQLiteException
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import com.distractionmanager.manager.R
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch

@Composable
internal fun SavedDataControls(deleteSavedData: suspend () -> Boolean) {
    var confirming by rememberSaveable { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var result by rememberSaveable { mutableStateOf<Int?>(null) }
    val scope = rememberCoroutineScope()

    TextButton(
        onClick = { confirming = true },
        enabled = !deleting,
        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
    ) {
        Text(stringResource(R.string.delete_saved_data))
    }
    if (deleting) {
        Text(stringResource(R.string.deleting_saved_data))
    }
    result?.let {
        Text(stringResource(it), modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
    }

    if (confirming) {
        AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text(stringResource(R.string.delete_saved_data_title)) },
            text = { Text(stringResource(R.string.delete_saved_data_scope)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirming = false
                        deleting = true
                        result = null
                        scope.launch(start = CoroutineStart.UNDISPATCHED) {
                            result =
                                try {
                                    if (deleteSavedData()) R.string.saved_data_deleted else R.string.saved_data_cache_failed
                                } catch (_: SQLiteException) {
                                    R.string.saved_data_delete_failed
                                } finally {
                                    deleting = false
                                }
                        }
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) {
                    Text(stringResource(R.string.delete_saved_data_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirming = false }) { Text(stringResource(R.string.delete_saved_data_cancel)) }
            },
        )
    }
}
