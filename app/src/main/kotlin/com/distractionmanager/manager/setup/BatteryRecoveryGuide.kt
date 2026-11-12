package com.distractionmanager.manager.setup

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.distractionmanager.manager.R
import java.util.Locale

@Composable
internal fun BatteryRecoveryGuide(
    manufacturer: String,
    openAppInfo: () -> Boolean,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    var appInfoUnavailable by rememberSaveable { mutableStateOf(false) }
    OutlinedCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                stringResource(R.string.battery_recovery_title),
                modifier = Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleLarge,
            )
            TextButton(onClick = { expanded = !expanded }) {
                Text(stringResource(if (expanded) R.string.battery_recovery_hide else R.string.battery_recovery_show))
            }
            if (expanded) {
                Text(stringResource(R.string.battery_recovery_context))
                Text(stringResource(R.string.battery_recovery_app_steps))
                val manufacturerSteps =
                    when (manufacturer.trim().lowercase(Locale.ROOT)) {
                        "samsung" -> R.string.battery_recovery_samsung_steps
                        "xiaomi", "redmi", "poco" -> R.string.battery_recovery_xiaomi_steps
                        "vivo", "iqoo" -> R.string.battery_recovery_vivo_steps
                        "oppo" -> R.string.battery_recovery_oppo_steps
                        "realme" -> R.string.battery_recovery_realme_steps
                        else -> null
                    }
                manufacturerSteps?.let { Text(stringResource(it)) }
                Text(stringResource(R.string.battery_recovery_tradeoff))
                TextButton(onClick = { appInfoUnavailable = !openAppInfo() }) {
                    Text(stringResource(R.string.battery_recovery_open_app_info))
                }
                if (appInfoUnavailable) {
                    Text(
                        stringResource(R.string.battery_recovery_app_info_unavailable),
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
            }
        }
    }
}
