package com.distractionmanager.manager.inbox

import android.database.SQLException
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.distractionmanager.domain.capture.DeliveryMode
import com.distractionmanager.domain.capture.GroupBatchException
import com.distractionmanager.manager.R
import com.distractionmanager.manager.storage.GroupRuleStore
import com.distractionmanager.manager.storage.InboxEntry
import kotlinx.coroutines.launch

@Composable
internal fun GroupRuleDialog(
    entry: InboxEntry,
    store: GroupRuleStore,
    dismiss: () -> Unit,
    save: suspend (DeliveryMode, Set<GroupBatchException>) -> Boolean,
) {
    val group = entry.verifiedGroup() ?: return
    var mode by remember(entry.id) { mutableStateOf<DeliveryMode?>(null) }
    var exceptions by remember(entry.id) { mutableStateOf(emptySet<GroupBatchException>()) }
    var loading by remember(entry.id) { mutableStateOf(true) }
    var saving by remember(entry.id) { mutableStateOf(false) }
    var error by remember(entry.id) { mutableStateOf<Int?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(entry.id, store) {
        try {
            val saved = store.ruleFor(group)?.captureRule()
            mode = saved?.mode?.mode
            exceptions = saved?.enabledBatchExceptions.orEmpty()
            loading = false
        } catch (_: SQLException) {
            error = R.string.inbox_group_rule_load_failed
        }
    }
    AlertDialog(
        onDismissRequest = { if (!saving) dismiss() },
        title = { Text(stringResource(R.string.inbox_edit_group_rule)) },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(stringResource(R.string.inbox_group_rule_context, entry.title))
                if (!loading) {
                    Column(modifier = Modifier.selectableGroup()) {
                        for (choice in DeliveryMode.entries) {
                            val title =
                                when (choice) {
                                    DeliveryMode.INSTANT -> R.string.app_rules_instant
                                    DeliveryMode.BATCH -> R.string.app_rules_batch
                                    DeliveryMode.MUTE -> R.string.app_rules_mute
                                }
                            Row(
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .selectable(mode == choice, enabled = !saving, role = Role.RadioButton) { mode = choice }
                                        .padding(vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                RadioButton(selected = mode == choice, onClick = null)
                                Text(stringResource(title))
                            }
                        }
                    }
                    if (mode == DeliveryMode.BATCH) {
                        for (exception in GroupBatchException.entries) {
                            val title =
                                when (exception) {
                                    GroupBatchException.MENTION -> R.string.inbox_group_rule_mentions
                                    GroupBatchException.URGENT_WORD -> R.string.inbox_group_rule_urgent
                                }
                            val checked = exception in exceptions
                            Row(
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .toggleable(checked, enabled = !saving, role = Role.Checkbox) {
                                            exceptions = if (it) exceptions + exception else exceptions - exception
                                        }.padding(vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Checkbox(checked, onCheckedChange = null)
                                Text(stringResource(title))
                            }
                        }
                    }
                }
                error?.let { Text(stringResource(it)) }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !loading && !saving && mode != null,
                onClick = {
                    val chosenMode = checkNotNull(mode)
                    val chosenExceptions = if (chosenMode == DeliveryMode.BATCH) exceptions else emptySet()
                    saving = true
                    error = null
                    scope.launch {
                        try {
                            if (save(chosenMode, chosenExceptions)) dismiss() else error = R.string.inbox_group_rule_failed
                        } catch (_: SQLException) {
                            error = R.string.inbox_group_rule_failed
                        } finally {
                            saving = false
                        }
                    }
                },
            ) {
                Text(stringResource(R.string.app_rules_save))
            }
        },
        dismissButton = {
            TextButton(onClick = dismiss, enabled = !saving) { Text(stringResource(R.string.inbox_cancel)) }
        },
    )
}
