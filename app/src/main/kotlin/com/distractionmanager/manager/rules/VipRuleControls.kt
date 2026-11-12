package com.distractionmanager.manager.rules

import android.database.SQLException
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.distractionmanager.manager.R
import com.distractionmanager.manager.storage.VipRuleRecord
import com.distractionmanager.manager.storage.VipRuleStore
import kotlinx.coroutines.launch

@Composable
internal fun VipRuleControls(
    source: AppSource,
    store: VipRuleStore,
    remove: suspend (Long) -> Boolean,
    onRemoved: () -> Unit,
) {
    var rules by remember(source, store) { mutableStateOf(emptyList<VipRuleRecord>()) }
    var failed by remember(source, store) { mutableStateOf(false) }
    var retry by remember(source, store) { mutableIntStateOf(0) }
    var removing by remember(source, store) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(source, store, retry) {
        try {
            rules = store.rules(source.packageName, source.profileId)
            failed = false
        } catch (_: SQLException) {
            failed = true
        }
    }
    if (rules.isEmpty() && !failed) return

    HorizontalDivider()
    Text(
        stringResource(R.string.app_rules_vips),
        modifier = Modifier.semantics { heading() },
        style = MaterialTheme.typography.titleMedium,
    )
    if (failed) {
        Text(stringResource(R.string.app_rules_vip_failed))
        TextButton(onClick = { retry++ }, enabled = !removing) { Text(stringResource(R.string.app_rules_vip_retry)) }
    }
    for (rule in rules) {
        val label = rule.senderLabel?.takeIf(String::isNotBlank) ?: stringResource(R.string.inbox_verified_sender)
        TextButton(
            enabled = !removing,
            onClick = {
                removing = true
                scope.launch {
                    try {
                        if (remove(rule.id)) {
                            rules = rules.filterNot { it.id == rule.id }
                            failed = false
                            onRemoved()
                        } else {
                            failed = true
                        }
                    } catch (_: SQLException) {
                        failed = true
                    } finally {
                        removing = false
                    }
                }
            },
        ) {
            Text(stringResource(R.string.app_rules_remove_vip, label))
        }
    }
}
