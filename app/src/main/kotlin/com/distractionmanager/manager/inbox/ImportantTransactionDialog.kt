package com.distractionmanager.manager.inbox

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.distractionmanager.domain.capture.normalizeCommerceTransactionPhrase
import com.distractionmanager.manager.R
import com.distractionmanager.manager.rules.AppSource
import kotlinx.coroutines.launch

@Composable
internal fun ImportantTransactionDialog(
    source: AppSource,
    preview: String,
    dismiss: () -> Unit,
    save: suspend (String) -> Boolean,
) {
    var text by remember(source, preview) { mutableStateOf(preview) }
    var saveFailed by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = { if (!saving) dismiss() },
        title = { Text(stringResource(R.string.inbox_mark_important)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(stringResource(R.string.inbox_important_scope, source.packageName, source.profileId))
                Text(stringResource(R.string.inbox_important_help))
                OutlinedTextField(
                    value = text,
                    onValueChange = {
                        text = it
                        saveFailed = false
                    },
                    label = { Text(stringResource(R.string.inbox_important_text)) },
                    enabled = !saving,
                    maxLines = 5,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (saveFailed) {
                    Text(
                        stringResource(R.string.inbox_important_failed),
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !saving && normalizeCommerceTransactionPhrase(text) != null,
                onClick = {
                    saving = true
                    saveFailed = false
                    scope.launch {
                        try {
                            if (save(text)) dismiss() else saveFailed = true
                        } finally {
                            saving = false
                        }
                    }
                },
            ) {
                Text(stringResource(if (saving) R.string.inbox_important_saving else R.string.inbox_important_save))
            }
        },
        dismissButton = {
            TextButton(onClick = dismiss, enabled = !saving) { Text(stringResource(R.string.inbox_cancel)) }
        },
    )
}
