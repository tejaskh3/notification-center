package com.distractionmanager.manager.share

import android.content.ActivityNotFoundException
import android.content.Intent
import android.database.SQLException
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Surface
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.distractionmanager.domain.share.WeeklyShareCard
import com.distractionmanager.manager.R
import com.distractionmanager.manager.insights.labelFor
import com.distractionmanager.manager.platform.configuredHttpsUrl
import com.distractionmanager.manager.storage.NotificationCountStore
import com.distractionmanager.manager.storage.UsageStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

private sealed interface WeeklyPreview {
    data object Loading : WeeklyPreview

    data object Failed : WeeklyPreview

    data class Ready(
        val card: WeeklyShareCard,
        val content: WeeklyShareCardContent,
    ) : WeeklyPreview
}

@Composable
internal fun WeeklyPreviewRoute(
    store: UsageStore,
    notificationCounts: NotificationCountStore,
    refreshRevision: Int,
    prepareShare: suspend (WeeklyShareCard) -> Intent?,
    backToInsights: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val url = configuredHttpsUrl(stringResource(R.string.weekly_share_download_url))
    var reload by remember { mutableIntStateOf(0) }
    var sharing by remember { mutableStateOf(false) }
    var shareMessage by remember { mutableStateOf<Int?>(null) }
    val preview = remember(store, notificationCounts, refreshRevision, reload) { mutableStateOf<WeeklyPreview>(WeeklyPreview.Loading) }
    LaunchedEffect(preview) {
        preview.value =
            try {
                withContext(Dispatchers.IO) {
                    val card = loadWeeklySummary(store, notificationCounts)
                    WeeklyPreview.Ready(card, formatWeeklyShareCard(context, card, context.packageManager::labelFor))
                }
            } catch (_: SQLException) {
                WeeklyPreview.Failed
            }
    }

    fun share(card: WeeklyShareCard) {
        if (sharing || url == null) return
        sharing = true
        shareMessage = null
        scope.launch {
            try {
                val chooser = prepareShare(card)
                if (chooser == null) {
                    shareMessage = R.string.weekly_preview_changed
                    reload++
                } else {
                    context.startActivity(chooser)
                }
            } catch (_: IOException) {
                shareMessage = R.string.weekly_preview_share_failed
            } catch (_: SQLException) {
                shareMessage = R.string.weekly_preview_share_failed
            } catch (_: ActivityNotFoundException) {
                shareMessage = R.string.weekly_preview_share_failed
            } catch (_: SecurityException) {
                shareMessage = R.string.weekly_preview_share_failed
            } catch (_: IllegalArgumentException) {
                shareMessage = R.string.weekly_preview_share_failed
            } finally {
                sharing = false
            }
        }
    }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Box(modifier = Modifier.windowInsetsPadding(WindowInsets.safeDrawing), contentAlignment = Alignment.TopCenter) {
            Column(
                modifier =
                    Modifier
                        .widthIn(max = 560.dp)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                TextButton(onClick = backToInsights) { Text(stringResource(R.string.insights_back_to_insights)) }
                Text(
                    stringResource(R.string.weekly_preview_title),
                    modifier = Modifier.semantics { heading() },
                    style = MaterialTheme.typography.headlineLarge,
                )
                when (val current = preview.value) {
                    WeeklyPreview.Loading -> Text(stringResource(R.string.weekly_preview_loading))
                    WeeklyPreview.Failed -> {
                        Text(stringResource(R.string.weekly_preview_load_failed), color = MaterialTheme.colorScheme.error)
                        TextButton(onClick = { reload++ }) { Text(stringResource(R.string.inbox_refresh)) }
                    }
                    is WeeklyPreview.Ready -> {
                        WeeklyPreviewCard(current.content, url)
                        Button(onClick = { share(current.card) }, enabled = url != null && !sharing) {
                            Text(stringResource(if (sharing) R.string.weekly_preview_preparing else R.string.weekly_preview_share))
                        }
                        if (url == null) Text(stringResource(R.string.weekly_preview_download_unset))
                    }
                }
                shareMessage?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
            }
        }
    }
}

@Composable
private fun WeeklyPreviewCard(
    content: WeeklyShareCardContent,
    url: String?,
) {
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleLarge)
            Text(content.dateRange)
            Text(stringResource(R.string.weekly_card_held_label), style = MaterialTheme.typography.titleMedium)
            Text(content.heldCount)
            content.heldCoverage?.let { Text(it) }
            if (content.leadingAppLabels.isNotEmpty() || content.additionalAppLabel != null) {
                Text(stringResource(R.string.weekly_card_top_apps_label), style = MaterialTheme.typography.titleMedium)
                content.leadingAppLabels.forEach { Text(it) }
                content.additionalAppLabel?.let { Text(it) }
            }
            Text(stringResource(R.string.weekly_card_screen_time_label), style = MaterialTheme.typography.titleMedium)
            Text(content.screenTime)
            content.screenTimeDetail?.let { Text(it) }
            url?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
        }
    }
}
