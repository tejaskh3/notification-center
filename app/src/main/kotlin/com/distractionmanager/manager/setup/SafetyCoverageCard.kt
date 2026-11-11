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
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.distractionmanager.manager.R

@Composable
internal fun SafetyCoverageCard(openAppRules: (() -> Unit)?) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    OutlinedCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                stringResource(R.string.safety_coverage_title),
                modifier = Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleLarge,
            )
            TextButton(onClick = { expanded = !expanded }) {
                Text(stringResource(if (expanded) R.string.safety_coverage_hide else R.string.safety_coverage_show))
            }
            if (expanded) {
                Text(stringResource(R.string.safety_coverage_status))
                for (category in safetyCategories) {
                    Text(stringResource(category))
                }
                Text(stringResource(R.string.safety_coverage_policy))
                if (openAppRules != null) {
                    TextButton(onClick = openAppRules) {
                        Text(stringResource(R.string.safety_coverage_app_rules))
                    }
                }
            }
        }
    }
}

private val safetyCategories =
    listOf(
        R.string.safety_coverage_calls_alarms,
        R.string.safety_coverage_verification,
        R.string.safety_coverage_payments_security,
        R.string.safety_coverage_rides_navigation,
    )
