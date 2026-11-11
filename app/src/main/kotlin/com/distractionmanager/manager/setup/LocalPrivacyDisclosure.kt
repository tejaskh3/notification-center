package com.distractionmanager.manager.setup

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.distractionmanager.manager.R

@Composable
internal fun LocalPrivacyDisclosure() {
    var showing by rememberSaveable { mutableStateOf(false) }
    TextButton(onClick = { showing = true }) { Text(stringResource(R.string.local_privacy_title)) }
    if (showing) {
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
                }
            },
            confirmButton = {
                TextButton(onClick = { showing = false }) { Text(stringResource(R.string.local_privacy_close)) }
            },
        )
    }
}
