package com.distractionmanager.manager.lock

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.distractionmanager.domain.lock.AppLockPolicy
import com.distractionmanager.domain.lock.AppLockWindow
import com.distractionmanager.domain.lock.ReelFeed
import com.distractionmanager.manager.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

internal data class LaunchableApp(
    val packageName: String,
    val label: String,
)

@Composable
internal fun AppLockRoute(
    store: AppLockStore,
    reels: ReelCountStore,
    resumeRevision: Int,
) {
    val context = LocalContext.current
    val policy by store.policy.collectAsStateWithLifecycle()
    val reelsToday by reels.today.collectAsStateWithLifecycle()
    val guardEnabled = remember(resumeRevision) { context.isAppGuardEnabled() }
    val weekTotal = remember(resumeRevision, reelsToday) { reels.recentTotals(7).sumOf { it.total } }
    var now by remember { mutableStateOf(LocalDateTime.now()) }
    LaunchedEffect(resumeRevision) {
        reels.refresh()
        while (true) {
            now = LocalDateTime.now()
            delay(CLOCK_TICK_MILLIS)
        }
    }
    val apps by produceState<List<LaunchableApp>?>(null, resumeRevision) { value = context.launchableApps() }
    var message by remember { mutableStateOf<Int?>(null) }
    val save: (AppLockPolicy) -> Unit = { next ->
        message =
            when (store.save(next)) {
                AppLockSaveResult.SAVED -> null
                AppLockSaveResult.REFUSED_WHILE_LOCKED -> R.string.lock_refused
                AppLockSaveResult.FAILED -> R.string.lock_save_failed
            }
    }
    AppLockScreen(
        policy = policy,
        now = now,
        guardEnabled = guardEnabled,
        apps = apps,
        reelsToday = reelsToday,
        reelsWeekTotal = weekTotal,
        message = message,
        dismissMessage = { message = null },
        openAccessibilitySettings = {
            runCatching { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        },
        save = save,
    )
}

@Composable
internal fun AppLockScreen(
    policy: AppLockPolicy,
    now: LocalDateTime,
    guardEnabled: Boolean,
    apps: List<LaunchableApp>?,
    reelsToday: ReelDay,
    reelsWeekTotal: Int,
    message: Int?,
    dismissMessage: () -> Unit,
    openAccessibilitySettings: () -> Unit,
    save: (AppLockPolicy) -> Unit,
) {
    var addingWindow by remember { mutableStateOf(false) }
    var editingWindow by remember { mutableStateOf<AppLockWindow?>(null) }
    var choosingApps by remember { mutableStateOf(false) }
    val timeFormat = remember { DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT) }
    val labels = remember(apps) { apps.orEmpty().associate { it.packageName to it.label } }
    val active = policy.isLockActive(now.toLocalTime())

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing),
            contentPadding = PaddingValues(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            item {
                Column(Modifier.widthIn(max = 560.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        stringResource(R.string.lock_title),
                        modifier = Modifier.semantics { heading() },
                        style = MaterialTheme.typography.headlineLarge,
                    )
                    Text(stringResource(R.string.lock_subtitle), style = MaterialTheme.typography.bodyMedium)
                }
            }
            if (message != null) {
                item {
                    LockCard(container = MaterialTheme.colorScheme.errorContainer) {
                        Text(stringResource(message), color = MaterialTheme.colorScheme.onErrorContainer)
                        TextButton(onClick = dismissMessage) { Text(stringResource(R.string.lock_done)) }
                    }
                }
            }
            item {
                if (guardEnabled) {
                    LockCard(container = MaterialTheme.colorScheme.primaryContainer) {
                        Text(
                            stringResource(R.string.lock_guard_on),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                        val status =
                            when {
                                !active -> stringResource(R.string.lock_inactive)
                                else ->
                                    policy.unlocksAt(now)?.let { stringResource(R.string.lock_active_until, it.format(timeFormat)) }
                                        ?: stringResource(R.string.lock_active_all_day)
                            }
                        Text(status, color = MaterialTheme.colorScheme.onPrimaryContainer)
                    }
                } else {
                    LockCard(container = MaterialTheme.colorScheme.errorContainer) {
                        Text(
                            stringResource(R.string.lock_guard_off_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                        Text(stringResource(R.string.lock_guard_off_body), color = MaterialTheme.colorScheme.onErrorContainer)
                        Button(onClick = openAccessibilitySettings) { Text(stringResource(R.string.lock_guard_open_settings)) }
                    }
                }
            }
            item {
                LockCard {
                    SectionTitle(stringResource(R.string.lock_hours))
                    if (policy.windows.isEmpty()) Text(stringResource(R.string.lock_no_hours))
                    policy.windows.forEach { window ->
                        Row(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .clip(MaterialTheme.shapes.medium)
                                    .background(MaterialTheme.colorScheme.secondaryContainer)
                                    .clickable(onClickLabel = stringResource(R.string.lock_edit_hours)) { editingWindow = window }
                                    .padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    stringResource(
                                        R.string.lock_window,
                                        window.startMinute.asTime().format(timeFormat),
                                        window.endMinute.asTime().format(timeFormat),
                                    ),
                                    style = MaterialTheme.typography.headlineSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                )
                                Text(
                                    stringResource(R.string.lock_tap_to_change),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                )
                            }
                            TextButton(
                                onClick = { save(policy.copy(windows = policy.windows - window)) },
                                enabled = !active,
                            ) { Text(stringResource(R.string.lock_remove)) }
                        }
                    }
                    Button(onClick = { addingWindow = true }) { Text(stringResource(R.string.lock_add_hours)) }
                }
            }
            item {
                LockCard {
                    SectionTitle(stringResource(R.string.lock_apps))
                    if (policy.lockedPackages.isEmpty()) Text(stringResource(R.string.lock_no_apps))
                    policy.lockedPackages.sortedBy { labels[it] ?: it }.forEach { packageName ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                labels[packageName] ?: packageName,
                                modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.titleMedium,
                            )
                            TextButton(
                                onClick = { save(policy.copy(lockedPackages = policy.lockedPackages - packageName)) },
                                enabled = !active,
                            ) { Text(stringResource(R.string.lock_remove)) }
                        }
                    }
                    OutlinedButton(
                        onClick = { choosingApps = true },
                        enabled = apps != null,
                    ) { Text(stringResource(R.string.lock_choose_apps)) }
                }
            }
            item {
                LockCard {
                    Row(
                        modifier =
                            Modifier.toggleable(
                                value = policy.strict,
                                role = Role.Switch,
                                onValueChange = { save(policy.copy(strict = it)) },
                            ),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Column(Modifier.weight(1f)) {
                            SectionTitle(stringResource(R.string.lock_strict_title))
                            Text(stringResource(R.string.lock_strict_body), style = MaterialTheme.typography.bodySmall)
                        }
                        Switch(checked = policy.strict, onCheckedChange = null)
                    }
                }
            }
            item { ReelCard(reelsToday, reelsWeekTotal) }
        }
    }

    editingWindow?.let { original ->
        AddWindowDialog(
            initial = original,
            dismiss = { editingWindow = null },
            add = { window ->
                editingWindow = null
                // An edit replaces the old hours. The store refuses it if it would loosen a running lock.
                if (window !=
                    original
                ) {
                    save(policy.copy(windows = (policy.windows - original + window).distinct().sortedBy { it.startMinute }))
                }
            },
        )
    }
    if (addingWindow) {
        AddWindowDialog(
            initial = null,
            dismiss = { addingWindow = false },
            add = { window ->
                addingWindow = false
                if (window !in policy.windows) save(policy.copy(windows = (policy.windows + window).sortedBy { it.startMinute }))
            },
        )
    }
    if (choosingApps && apps != null) {
        ChooseAppsDialog(
            apps = apps,
            selected = policy.lockedPackages,
            lockActive = active,
            dismiss = { choosingApps = false },
            done = { selection ->
                choosingApps = false
                save(policy.copy(lockedPackages = selection))
            },
        )
    }
}

@Composable
private fun ReelCard(
    today: ReelDay,
    weekTotal: Int,
) {
    LockCard {
        Row(verticalAlignment = Alignment.Bottom) {
            SectionTitle(stringResource(R.string.lock_reels_title), Modifier.weight(1f))
            Text(today.total.toString(), style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
        }
        if (today.counts.isEmpty()) {
            Text(stringResource(R.string.lock_reels_none))
        } else {
            today.counts.entries.sortedByDescending { it.value }.forEach { (feed, count) ->
                Row {
                    Text(stringResource(feed.label), modifier = Modifier.weight(1f))
                    Text(count.toString(), fontWeight = FontWeight.SemiBold)
                }
            }
        }
        HorizontalDivider()
        Text(stringResource(R.string.lock_reels_week, weekTotal), style = MaterialTheme.typography.bodyMedium)
        Text(stringResource(R.string.lock_reels_body), style = MaterialTheme.typography.bodySmall)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddWindowDialog(
    initial: AppLockWindow?,
    dismiss: () -> Unit,
    add: (AppLockWindow) -> Unit,
) {
    var start by remember { mutableStateOf<Int?>(null) }
    val startPicker =
        rememberTimePickerState(initialHour = initial?.startMinute?.div(60) ?: 21, initialMinute = initial?.startMinute?.rem(60) ?: 0)
    val endPicker =
        rememberTimePickerState(initialHour = initial?.endMinute?.div(60) ?: 9, initialMinute = initial?.endMinute?.rem(60) ?: 0)
    val picking = if (start == null) startPicker else endPicker
    val sameTime = start != null && start == endPicker.hour * 60 + endPicker.minute
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(stringResource(if (start == null) R.string.lock_start_time else R.string.lock_end_time)) },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                TimePicker(state = picking)
                if (sameTime) Text(stringResource(R.string.lock_same_time), color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val first = start
                    if (first == null) {
                        start = startPicker.hour * 60 + startPicker.minute
                    } else {
                        add(AppLockWindow(first, endPicker.hour * 60 + endPicker.minute))
                    }
                },
                enabled = !sameTime,
            ) { Text(stringResource(if (start == null) R.string.lock_next else R.string.lock_save)) }
        },
        dismissButton = { TextButton(onClick = dismiss) { Text(stringResource(R.string.lock_cancel)) } },
    )
}

@Composable
private fun ChooseAppsDialog(
    apps: List<LaunchableApp>,
    selected: Set<String>,
    lockActive: Boolean,
    dismiss: () -> Unit,
    done: (Set<String>) -> Unit,
) {
    var selection by remember { mutableStateOf(selected) }
    var query by remember { mutableStateOf("") }
    val visible = remember(apps, query) { apps.filter { query.isBlank() || it.label.contains(query, ignoreCase = true) } }
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(stringResource(R.string.lock_choose_apps)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text(stringResource(R.string.lock_search_apps)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    items(visible, key = { it.packageName }) { app ->
                        val checked = app.packageName in selection
                        // During a lock, already-locked apps stay locked.
                        val enabled = !(lockActive && app.packageName in selected)
                        Row(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .clickable(enabled = enabled) {
                                        selection = if (checked) selection - app.packageName else selection + app.packageName
                                    }.padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(checked = checked, onCheckedChange = null, enabled = enabled)
                            Spacer(Modifier.padding(4.dp))
                            Text(app.label)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { done(selection) }) { Text(stringResource(R.string.lock_done)) } },
        dismissButton = { TextButton(onClick = dismiss) { Text(stringResource(R.string.lock_cancel)) } },
    )
}

@Composable
private fun LockCard(
    container: Color = MaterialTheme.colorScheme.surface,
    content: @Composable () -> Unit,
) {
    Card(
        modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = container),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { content() }
    }
}

@Composable
private fun SectionTitle(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(text, modifier = modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
}

private val ReelFeed.label: Int
    get() =
        when (this) {
            ReelFeed.INSTAGRAM_REELS -> R.string.reel_feed_instagram
            ReelFeed.YOUTUBE_SHORTS -> R.string.reel_feed_youtube
            ReelFeed.FACEBOOK_REELS -> R.string.reel_feed_facebook
            ReelFeed.SNAPCHAT_SPOTLIGHT -> R.string.reel_feed_snapchat
            ReelFeed.TIKTOK -> R.string.reel_feed_tiktok
            ReelFeed.TIKTOK_LITE -> R.string.reel_feed_tiktok_lite
            ReelFeed.MOJ -> R.string.reel_feed_moj
            ReelFeed.JOSH -> R.string.reel_feed_josh
        }

private fun Int.asTime(): LocalTime = LocalTime.of(this / 60, this % 60)

private suspend fun Context.launchableApps(): List<LaunchableApp> =
    withContext(Dispatchers.IO) {
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val activities =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                packageManager.queryIntentActivities(launcher, PackageManager.ResolveInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                packageManager.queryIntentActivities(launcher, 0)
            }
        activities
            .map { it.activityInfo.packageName }
            .distinct()
            .filter { it != packageName }
            .map { LaunchableApp(it, appLabel(it)) }
            .sortedBy { it.label.lowercase() }
    }

private fun Context.appLabel(packageName: String): String =
    try {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(packageName, 0)).toString()
    } catch (_: PackageManager.NameNotFoundException) {
        packageName
    }

private const val CLOCK_TICK_MILLIS = 30_000L
