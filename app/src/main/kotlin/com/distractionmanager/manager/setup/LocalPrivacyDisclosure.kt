package com.distractionmanager.manager.setup

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.distractionmanager.manager.R
import com.distractionmanager.manager.platform.configuredHttpsUrl

@Composable
internal fun LocalPrivacyDisclosure(policyUrl: String = stringResource(R.string.privacy_policy_url)) {
    var showing by rememberSaveable { mutableStateOf(false) }
    TextButton(onClick = { showing = true }) { Text(stringResource(R.string.local_privacy_title)) }
    if (showing) {
        val url = remember(policyUrl) { configuredHttpsUrl(policyUrl) }
        val uriHandler = LocalUriHandler.current
        var openFailed by rememberSaveable { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { showing = false },
            title = { Text(stringResource(R.string.local_privacy_title), modifier = Modifier.semantics { heading() }) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(stringResource(R.string.local_privacy_storage))
                    Text(stringResource(R.string.local_privacy_notifications))
                    Text(stringResource(R.string.local_privacy_usage))
                    Text(stringResource(R.string.local_privacy_sharing))
                    Text(stringResource(R.string.local_privacy_deletion))
                    if (url != null) {
                        TextButton(onClick = {
                            openFailed =
                                try {
                                    uriHandler.openUri(url)
                                    false
                                } catch (_: IllegalArgumentException) {
                                    true
                                } catch (_: SecurityException) {
                                    true
                                }
                        }) { Text(stringResource(R.string.local_privacy_open_policy)) }
                        if (openFailed) {
                            Text(
                                stringResource(R.string.local_privacy_open_failed),
                                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showing = false }) { Text(stringResource(R.string.local_privacy_close)) }
            },
        )
    }
}
