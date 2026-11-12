package com.distractionmanager.manager.rules

import android.database.SQLException
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.distractionmanager.domain.capture.DeliveryMode
import com.distractionmanager.manager.R
import com.distractionmanager.manager.storage.GroupRuleStore
import com.distractionmanager.manager.storage.VipRuleStore
import kotlinx.coroutines.launch
import java.time.Instant

@Composable
internal fun SavedVipRules(
    source: AppSource,
    store: VipRuleStore,
    remove: suspend (Long) -> Boolean,
    onRemoved: () -> Unit,
) {
    val context = LocalContext.current
    key(source, store) {
        SavedChatRuleControls(
            title = R.string.app_rules_vips,
            errorLabel = R.string.app_rules_vip_failed,
            retryLabel = R.string.app_rules_vip_retry,
            removeLabel = R.string.app_rules_remove_vip,
            load = {
                store.rules(source.packageName, source.profileId).map { rule ->
                    val label = rule.senderLabel?.takeIf(String::isNotBlank) ?: context.getString(R.string.inbox_verified_sender)
                    SavedChatRule(rule.id, label)
                }
            },
            remove = remove,
            onRemoved = onRemoved,
        )
    }
}

@Composable
internal fun SavedGroupRules(
    source: AppSource,
    store: GroupRuleStore,
    remove: suspend (Long) -> Boolean,
    onRemoved: () -> Unit,
) {
    val context = LocalContext.current
    key(source, store) {
        SavedChatRuleControls(
            title = R.string.app_rules_groups,
            errorLabel = R.string.app_rules_group_failed,
            retryLabel = R.string.app_rules_group_retry,
            removeLabel = R.string.app_rules_remove_group,
            load = {
                store.summaries(source.packageName, source.profileId, Instant.now()).map { rule ->
                    val mode =
                        when (rule.mode) {
                            DeliveryMode.INSTANT -> R.string.app_rules_instant
                            DeliveryMode.BATCH -> R.string.app_rules_batch
                            DeliveryMode.MUTE -> R.string.app_rules_mute
                        }
                    val label = context.getString(R.string.app_rules_group_label, rule.id, context.getString(mode))
                    val message = rule.observationTitle?.takeIf(String::isNotBlank)
                    SavedChatRule(rule.id, label, message?.let { context.getString(R.string.app_rules_group_observation, it) })
                }
            },
            remove = remove,
            onRemoved = onRemoved,
        )
    }
}

private data class SavedChatRule(
    val id: Long,
    val label: String,
    val detail: String? = null,
)

@Composable
private fun SavedChatRuleControls(
    title: Int,
    errorLabel: Int,
    retryLabel: Int,
    removeLabel: Int,
    load: suspend () -> List<SavedChatRule>,
    remove: suspend (Long) -> Boolean,
    onRemoved: () -> Unit,
) {
    var rules by remember { mutableStateOf(emptyList<SavedChatRule>()) }
    var failed by remember { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    var removing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(retry) {
        try {
            rules = load()
            failed = false
        } catch (_: SQLException) {
            failed = true
        }
    }
    if (rules.isEmpty() && !failed) return

    HorizontalDivider()
    Text(
        stringResource(title),
        modifier = Modifier.semantics { heading() },
        style = MaterialTheme.typography.titleMedium,
    )
    if (failed) {
        Text(stringResource(errorLabel))
        TextButton(onClick = { retry++ }, enabled = !removing) { Text(stringResource(retryLabel)) }
    }
    for (rule in rules) {
        rule.detail?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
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
            Text(stringResource(removeLabel, rule.label))
        }
    }
}
