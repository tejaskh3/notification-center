package com.distractionmanager.manager.inbox

import android.database.SQLException
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Snackbar
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.distractionmanager.domain.capture.CaptureDisposition
import com.distractionmanager.domain.capture.CaptureReason
import com.distractionmanager.domain.capture.ChatGroupKey
import com.distractionmanager.domain.capture.ChatSource
import com.distractionmanager.manager.R
import com.distractionmanager.manager.capture.SAVED_COPY_REASON
import com.distractionmanager.manager.focus.InboxFocusPreview
import com.distractionmanager.manager.focus.InboxFocusStatusCard
import com.distractionmanager.manager.rules.AppSource
import com.distractionmanager.manager.storage.GroupRuleStore
import com.distractionmanager.manager.storage.INBOX_PAGE_SIZE
import com.distractionmanager.manager.storage.InboxEntry
import com.distractionmanager.manager.storage.InboxStore
import com.distractionmanager.manager.storage.InboxVerifiedSender
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

private enum class InboxSection(
    val title: Int,
) {
    ACTIVE(R.string.inbox_active),
    HISTORY(R.string.inbox_history),
    PHONE_NUMBER_SENDERS(R.string.inbox_phone_number_senders),
    ;

    val history: Boolean get() = this == HISTORY

    val phoneNumberSenders: Boolean?
        get() =
            when (this) {
                ACTIVE -> false
                HISTORY -> null
                PHONE_NUMBER_SENDERS -> true
            }
}

private enum class InboxView(
    val title: Int,
) {
    TIME(R.string.inbox_by_time),
    APP(R.string.inbox_by_app),
    PERSON(R.string.inbox_by_person),
}

private sealed interface InboxGroup {
    data class App(
        val source: AppSource,
    ) : InboxGroup

    data class Person(
        val source: AppSource,
        val sender: InboxVerifiedSender,
    ) : InboxGroup

    data object Other : InboxGroup
}

private fun List<InboxEntry>.groupFor(view: InboxView): Map<InboxGroup?, List<InboxEntry>> =
    when (view) {
        InboxView.TIME -> mapOf(null to this)
        InboxView.APP -> groupBy { InboxGroup.App(AppSource(it.sourcePackage, it.profileId)) }
        InboxView.PERSON ->
            groupBy { entry ->
                entry.verifiedSender?.let { InboxGroup.Person(AppSource(entry.sourcePackage, entry.profileId), it) }
                    ?: InboxGroup.Other
            }
    }

private data class InboxAppClearTarget(
    val source: AppSource,
    val section: InboxSection,
)

private data class GreetingClearTarget(
    val group: ChatGroupKey,
    val ids: List<Long>,
    val section: InboxSection,
)

private fun InboxEntry.greetingGroup(): ChatGroupKey? =
    greetingConversationId?.let { ChatGroupKey(ChatSource(sourcePackage, profileId.toLong()), it) }

private sealed interface InboxRows {
    data object Loading : InboxRows

    data object Failed : InboxRows

    data class Loaded(
        val entries: List<InboxEntry>,
        val hasMore: Boolean,
        val loadingMore: Boolean = false,
        val pageFailed: Boolean = false,
    ) : InboxRows
}

@Composable
internal fun InboxRoute(
    store: InboxStore,
    resumeRevision: Int,
    openAccessSettings: () -> Unit,
    openAppRules: () -> Unit,
    openSource: (InboxEntry) -> SourceHandoffResult,
    openInsights: () -> Unit,
    focusPreview: InboxFocusPreview? = null,
    openFocusSchedules: (() -> Unit)? = null,
    notificationCoverageInterrupted: Boolean = false,
    alwaysAllowApp: (suspend (AppSource) -> Boolean)? = null,
    saveVip: (suspend (Long) -> Boolean)? = null,
    groupRules: GroupRuleStore? = null,
    saveGroupRule: (suspend (Long, GroupRuleDraft) -> Boolean)? = null,
    commerceEnabled: (AppSource) -> Boolean = { false },
    saveCommerceTransaction: suspend (AppSource, String) -> Boolean = { _, _ -> false },
) {
    var section by rememberSaveable { mutableStateOf(InboxSection.ACTIVE) }
    var search by rememberSaveable { mutableStateOf("") }
    var view by rememberSaveable { mutableStateOf(InboxView.TIME) }
    var reload by remember { mutableIntStateOf(0) }
    var editing by remember { mutableStateOf(false) }
    var editError by remember { mutableStateOf<Int?>(null) }
    var pendingClear by rememberSaveable { mutableStateOf<Long?>(null) }
    var pendingAppClear by remember { mutableStateOf<InboxAppClearTarget?>(null) }
    var pendingGreetingClear by remember { mutableStateOf<GreetingClearTarget?>(null) }
    var pendingAlwaysAllow by remember { mutableStateOf<AppSource?>(null) }
    var pendingVip by remember { mutableStateOf<InboxEntry?>(null) }
    var pendingGroupRule by remember { mutableStateOf<InboxEntry?>(null) }
    var importantEntry by remember { mutableStateOf<InboxEntry?>(null) }
    val scope = rememberCoroutineScope()
    var unreadCount by remember(store) { mutableStateOf<Int?>(null) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(store, reload, resumeRevision, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            store
                .observeUnreadCount()
                .catch { failure ->
                    if (failure !is SQLException) throw failure
                    unreadCount = null
                }.collect { unreadCount = it }
        }
    }

    val query = search.trim()
    // An old request can only update the state allocated for its own inputs.
    val rows = remember(store, section, query, reload, resumeRevision) { mutableStateOf<InboxRows>(InboxRows.Loading) }
    val pageLoads = remember(rows) { Mutex() }
    val loadedLimit = remember(rows) { mutableIntStateOf(INBOX_PAGE_SIZE) }
    val history = section.history
    LaunchedEffect(rows, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            store
                .observeChanges()
                .catch { failure ->
                    if (failure !is SQLException) throw failure
                    rows.value = InboxRows.Failed
                }.collect {
                    pageLoads.withLock {
                        rows.value =
                            try {
                                val page =
                                    store.page(
                                        query,
                                        history,
                                        Instant.now(),
                                        pageSize = loadedLimit.intValue,
                                        phoneNumberSenders = section.phoneNumberSenders,
                                    )
                                val current = rows.value as? InboxRows.Loaded
                                InboxRows.Loaded(page.entries, page.hasMore, loadingMore = current?.loadingMore == true)
                            } catch (_: SQLException) {
                                InboxRows.Failed
                            }
                    }
                }
        }
    }

    fun loadMore() {
        val current = rows.value as? InboxRows.Loaded ?: return
        if (!current.hasMore || current.loadingMore) return
        rows.value = current.copy(loadingMore = true, pageFailed = false)
        scope.launch {
            pageLoads.withLock {
                // A commit may refresh the rows before this load acquires the lock.
                val latest = rows.value as? InboxRows.Loaded ?: return@withLock
                if (!latest.hasMore) {
                    rows.value = latest.copy(loadingMore = false)
                    return@withLock
                }
                rows.value =
                    try {
                        val page =
                            store.page(
                                query,
                                history,
                                Instant.now(),
                                after = latest.entries.last(),
                                phoneNumberSenders = section.phoneNumberSenders,
                            )
                        loadedLimit.intValue += INBOX_PAGE_SIZE
                        InboxRows.Loaded(latest.entries + page.entries, page.hasMore)
                    } catch (_: SQLException) {
                        latest.copy(loadingMore = false, pageFailed = true)
                    }
            }
        }
    }

    fun edit(action: suspend () -> Unit) {
        if (editing) return
        editing = true
        editError = null
        scope.launch {
            try {
                action()
            } catch (_: SQLException) {
                editError = R.string.inbox_edit_failed
            } finally {
                editing = false
            }
        }
    }

    val appContext = LocalContext.current.applicationContext
    val sourceIconPixels = with(LocalDensity.current) { 24.dp.roundToPx() }
    val sourceDirectory = remember(appContext, sourceIconPixels, resumeRevision) { InboxSourceDirectory(appContext, sourceIconPixels) }
    InboxContent(
        section = section,
        sourceDirectory = sourceDirectory,
        unreadCount = unreadCount,
        selectSection = { section = it },
        view = view,
        selectView = { view = it },
        search = search,
        onSearchChange = { search = it },
        rows = rows.value,
        loadMore = ::loadMore,
        editing = editing,
        editError = editError,
        dismissEditError = { editError = null },
        refresh = { reload++ },
        openAccessSettings = openAccessSettings,
        openAppRules = openAppRules,
        openItem = { id ->
            edit {
                editError =
                    when (openActiveInboxEntry(store, id, openSource = openSource)) {
                        InboxOpenResult.OPENED -> null
                        InboxOpenResult.UNAVAILABLE -> R.string.inbox_source_unavailable
                        InboxOpenResult.INACTIVE -> R.string.inbox_source_inactive
                    }
            }
        },
        openInsights = openInsights,
        focusPreview = focusPreview,
        openFocusSchedules = openFocusSchedules,
        notificationCoverageInterrupted = notificationCoverageInterrupted,
        markRead = { id -> edit { store.markRead(id, Instant.now()) } },
        requestClear = { pendingClear = it },
        requestClearApp = { pendingAppClear = InboxAppClearTarget(it, section) },
        requestClearGreetings = { group, ids -> pendingGreetingClear = GreetingClearTarget(group, ids, section) },
        requestAlwaysAllow = if (alwaysAllowApp != null) ({ pendingAlwaysAllow = it }) else null,
        requestVip = if (saveVip != null) ({ pendingVip = it }) else null,
        requestGroupRule = if (groupRules != null && saveGroupRule != null) ({ pendingGroupRule = it }) else null,
        commerceEnabled = commerceEnabled,
        requestImportant = { importantEntry = it },
    )

    importantEntry?.let { entry ->
        val source = AppSource(entry.sourcePackage, entry.profileId)
        ImportantTransactionDialog(
            source = source,
            preview = checkNotNull(entry.preview),
            dismiss = { importantEntry = null },
            save = { saveCommerceTransaction(source, it) },
        )
    }

    pendingClear?.let { id ->
        AlertDialog(
            onDismissRequest = { pendingClear = null },
            title = { Text(stringResource(R.string.inbox_clear_title)) },
            text = { Text(stringResource(R.string.inbox_clear_description)) },
            confirmButton = {
                TextButton(onClick = {
                    pendingClear = null
                    edit { store.clear(id) }
                }) {
                    Text(stringResource(R.string.inbox_clear))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingClear = null }) {
                    Text(stringResource(R.string.inbox_cancel))
                }
            },
        )
    }

    val groupEntry = pendingGroupRule
    if (groupEntry != null && groupRules != null && saveGroupRule != null) {
        GroupRuleDialog(
            entry = groupEntry,
            store = groupRules,
            dismiss = { pendingGroupRule = null },
            save = { draft -> saveGroupRule(groupEntry.id, draft) },
        )
    }

    pendingVip?.let { entry ->
        val label = entry.senderLabel?.takeIf(String::isNotBlank) ?: stringResource(R.string.inbox_verified_sender)
        AlertDialog(
            onDismissRequest = { pendingVip = null },
            title = { Text(stringResource(R.string.inbox_vip_title)) },
            text = {
                Text(stringResource(R.string.inbox_vip_description, label, entry.sourcePackage, entry.profileId))
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingVip = null
                    edit {
                        if (saveVip?.invoke(entry.id) != true) editError = R.string.inbox_vip_failed
                    }
                }) {
                    Text(stringResource(R.string.inbox_vip_save))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingVip = null }) { Text(stringResource(R.string.inbox_cancel)) }
            },
        )
    }

    pendingAlwaysAllow?.let { source ->
        AlertDialog(
            onDismissRequest = { pendingAlwaysAllow = null },
            title = { Text(stringResource(R.string.inbox_always_allow_title)) },
            text = {
                Text(stringResource(R.string.inbox_always_allow_description, source.packageName, source.profileId))
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingAlwaysAllow = null
                    edit {
                        if (alwaysAllowApp?.invoke(source) != true) editError = R.string.inbox_always_allow_failed
                    }
                }) {
                    Text(stringResource(R.string.app_rules_always_allow))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingAlwaysAllow = null }) {
                    Text(stringResource(R.string.inbox_cancel))
                }
            },
        )
    }

    pendingGreetingClear?.let { target ->
        val count = target.ids.size
        AlertDialog(
            onDismissRequest = { pendingGreetingClear = null },
            title = { Text(pluralStringResource(R.plurals.inbox_clear_greetings, count, count)) },
            text = { Text(stringResource(R.string.inbox_clear_greetings_description)) },
            confirmButton = {
                TextButton(onClick = {
                    pendingGreetingClear = null
                    edit { store.clearGreetings(target.ids, target.group, target.section.history) }
                }) {
                    Text(stringResource(R.string.inbox_clear))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingGreetingClear = null }) {
                    Text(stringResource(R.string.inbox_cancel))
                }
            },
        )
    }

    pendingAppClear?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingAppClear = null },
            title = { Text(stringResource(R.string.inbox_clear_app_title)) },
            text = {
                Text(
                    stringResource(
                        when (target.section) {
                            InboxSection.ACTIVE -> R.string.inbox_clear_app_active
                            InboxSection.HISTORY -> R.string.inbox_clear_app_history
                            InboxSection.PHONE_NUMBER_SENDERS -> R.string.inbox_clear_app_phone_number_senders
                        },
                        target.source.packageName,
                        target.source.profileId,
                    ),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingAppClear = null
                    edit {
                        store.clearApp(
                            target.source.packageName,
                            target.source.profileId,
                            target.section.history,
                            target.section.phoneNumberSenders,
                        )
                    }
                }) {
                    Text(stringResource(R.string.inbox_clear_app))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingAppClear = null }) {
                    Text(stringResource(R.string.inbox_cancel))
                }
            },
        )
    }
}

@Composable
private fun InboxContent(
    section: InboxSection,
    sourceDirectory: InboxSourceDirectory,
    unreadCount: Int?,
    selectSection: (InboxSection) -> Unit,
    view: InboxView,
    selectView: (InboxView) -> Unit,
    search: String,
    onSearchChange: (String) -> Unit,
    rows: InboxRows,
    loadMore: () -> Unit,
    editing: Boolean,
    editError: Int?,
    dismissEditError: () -> Unit,
    refresh: () -> Unit,
    openAccessSettings: () -> Unit,
    openAppRules: () -> Unit,
    openItem: (Long) -> Unit,
    openInsights: () -> Unit,
    focusPreview: InboxFocusPreview?,
    openFocusSchedules: (() -> Unit)?,
    notificationCoverageInterrupted: Boolean,
    markRead: (Long) -> Unit,
    requestClear: (Long) -> Unit,
    requestClearApp: (AppSource) -> Unit,
    requestClearGreetings: (ChatGroupKey, List<Long>) -> Unit,
    requestAlwaysAllow: ((AppSource) -> Unit)?,
    requestVip: ((InboxEntry) -> Unit)?,
    requestGroupRule: ((InboxEntry) -> Unit)?,
    commerceEnabled: (AppSource) -> Boolean,
    requestImportant: (InboxEntry) -> Unit,
) {
    var expandedGreetings by remember(section, view, search) { mutableStateOf(setOf<Pair<InboxGroup?, ChatGroupKey>>()) }
    val zone = ZoneId.systemDefault()
    val locale = Locale.getDefault()
    val timestamp =
        remember(zone, locale) {
            DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withLocale(locale).withZone(zone)
        }
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
        contentColor = MaterialTheme.colorScheme.onBackground,
    ) {
        Column(
            modifier = Modifier.windowInsetsPadding(WindowInsets.safeDrawing),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            LazyColumn(
                modifier = Modifier.weight(1f).widthIn(max = 560.dp).fillMaxWidth(),
                contentPadding = PaddingValues(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            stringResource(R.string.inbox_title),
                            modifier = Modifier.semantics { heading() },
                            style = MaterialTheme.typography.headlineLarge,
                        )
                        unreadCount?.let { count ->
                            Text(
                                pluralStringResource(R.plurals.inbox_unread_count, count, count),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = openAppRules) { Text(stringResource(R.string.app_rules_title)) }
                            TextButton(onClick = refresh, enabled = !editing) { Text(stringResource(R.string.inbox_refresh)) }
                        }
                        FlowRow(
                            modifier = Modifier.selectableGroup(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            InboxSection.entries.forEach { option ->
                                FilterChip(
                                    selected = section == option,
                                    onClick = { selectSection(option) },
                                    label = { Text(stringResource(option.title)) },
                                )
                            }
                        }
                        if (section == InboxSection.PHONE_NUMBER_SENDERS) {
                            Text(stringResource(R.string.inbox_phone_number_description), style = MaterialTheme.typography.bodySmall)
                        }
                        FlowRow(
                            modifier = Modifier.selectableGroup(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            InboxView.entries.forEach { option ->
                                FilterChip(
                                    selected = view == option,
                                    onClick = { selectView(option) },
                                    label = { Text(stringResource(option.title)) },
                                )
                            }
                        }
                        OutlinedTextField(
                            value = search,
                            onValueChange = onSearchChange,
                            label = { Text(stringResource(R.string.inbox_search)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }

                if (notificationCoverageInterrupted) {
                    item(key = "notification-coverage") {
                        Text(
                            stringResource(R.string.setup_notification_coverage_interrupted),
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        )
                    }
                }

                if (focusPreview != null) {
                    item(key = "focus-preview") { InboxFocusStatusCard(focusPreview, openFocusSchedules) }
                }

                when (rows) {
                    InboxRows.Loading -> item { Text(stringResource(R.string.inbox_loading)) }
                    InboxRows.Failed ->
                        item(key = "inbox-load-error") {
                            Column {
                                Text(
                                    stringResource(R.string.inbox_load_failed),
                                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                                    color = MaterialTheme.colorScheme.error,
                                )
                                TextButton(onClick = refresh, enabled = !editing) {
                                    Text(stringResource(R.string.inbox_retry_loading))
                                }
                            }
                        }
                    is InboxRows.Loaded -> {
                        if (rows.entries.isEmpty()) {
                            item { InboxEmpty(section, hasSearch = search.isNotBlank()) }
                        }
                        val groups = rows.entries.groupFor(view)
                        for ((group, entries) in groups) {
                            when (group) {
                                is InboxGroup.App -> {
                                    val source = group.source
                                    item(key = "app:${source.profileId}:${source.packageName}") {
                                        val label = entries.firstNotNullOfOrNull { it.sourceLabel?.takeIf(String::isNotBlank) }
                                        InboxAppHeader(source, label, !editing, clear = { requestClearApp(source) })
                                    }
                                }
                                is InboxGroup.Person -> {
                                    // Anchor the header to a row ID so LazyColumn state never contains a raw sender ID.
                                    item(key = "person:${entries.first().id}") {
                                        val label = entries.firstNotNullOfOrNull { it.senderLabel?.takeIf(String::isNotBlank) }
                                        Column {
                                            InboxGroupHeading(label ?: stringResource(R.string.inbox_verified_sender))
                                            Text(
                                                stringResource(
                                                    R.string.inbox_app_profile,
                                                    group.source.packageName,
                                                    group.source.profileId,
                                                ),
                                                style = MaterialTheme.typography.bodySmall,
                                            )
                                        }
                                    }
                                }
                                InboxGroup.Other ->
                                    item(key = "other-notifications") {
                                        InboxGroupHeading(stringResource(R.string.inbox_other_notifications))
                                    }
                                null -> Unit
                            }
                            inboxEntries(
                                entries = entries,
                                isExpanded = { (group to it) in expandedGreetings },
                                toggle = {
                                    val key = group to it
                                    expandedGreetings =
                                        if (key in expandedGreetings) expandedGreetings - key else expandedGreetings + key
                                },
                                clear = requestClearGreetings,
                                actionsEnabled = !editing,
                            ) { entry ->
                                val source = AppSource(entry.sourcePackage, entry.profileId)
                                InboxItem(
                                    entry = entry,
                                    source = source,
                                    sourceDirectory = sourceDirectory,
                                    formattedTime = timestamp.format(Instant.ofEpochMilli(entry.postedAtMillis)),
                                    canMarkRead = !section.history && entry.readAtMillis == null,
                                    actionsEnabled = !editing,
                                    open = if (!section.history) ({ openItem(entry.id) }) else null,
                                    markRead = { markRead(entry.id) },
                                    clear = { requestClear(entry.id) },
                                    alwaysAllow =
                                        requestAlwaysAllow?.takeIf { !section.history }?.let { request ->
                                            { request(source) }
                                        },
                                    addVip =
                                        requestVip?.takeIf { !section.history && entry.verifiedSender != null }?.let { request ->
                                            { request(entry) }
                                        },
                                    editGroupRule =
                                        requestGroupRule?.takeIf { !section.history && entry.verifiedGroup() != null }?.let { request ->
                                            { request(entry) }
                                        },
                                    markImportant =
                                        if (!entry.preview.isNullOrBlank() && commerceEnabled(source)) {
                                            { requestImportant(entry) }
                                        } else {
                                            null
                                        },
                                )
                            }
                        }
                        if (rows.hasMore) {
                            item(key = "more") {
                                if (rows.pageFailed) {
                                    Text(
                                        stringResource(R.string.inbox_load_more_failed),
                                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                }
                                TextButton(onClick = loadMore, enabled = !rows.loadingMore && !editing) {
                                    Text(stringResource(if (rows.loadingMore) R.string.inbox_loading else R.string.inbox_load_more))
                                }
                            }
                        }
                    }
                }
            }
            if (editError != null) {
                Snackbar(
                    modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    dismissAction = {
                        TextButton(onClick = dismissEditError) { Text(stringResource(R.string.inbox_dismiss_error)) }
                    },
                ) {
                    Text(stringResource(editError), modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                }
            }
        }
    }
}

private fun LazyListScope.inboxEntries(
    entries: List<InboxEntry>,
    isExpanded: (ChatGroupKey) -> Boolean,
    toggle: (ChatGroupKey) -> Unit,
    clear: (ChatGroupKey, List<Long>) -> Unit,
    actionsEnabled: Boolean,
    row: @Composable (InboxEntry) -> Unit,
) {
    val greetings = entries.mapNotNull { entry -> entry.greetingGroup()?.let { it to entry } }.groupBy({ it.first }, { it.second })
    for (entry in entries) {
        val group = entry.greetingGroup()
        if (group == null) {
            item(key = entry.id) { row(entry) }
            continue
        }
        val members = greetings.getValue(group)
        if (members.first().id != entry.id) continue
        val expanded = isExpanded(group)
        item(key = "greetings:${entry.id}") {
            val count = members.size
            val label = entry.sourceLabel?.takeIf(String::isNotBlank) ?: entry.sourcePackage
            OutlinedCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    InboxGroupHeading(pluralStringResource(R.plurals.inbox_greetings, count, count))
                    Text(
                        stringResource(R.string.inbox_app_profile, label, entry.profileId),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { toggle(group) }) {
                            Text(stringResource(if (expanded) R.string.inbox_hide_greetings else R.string.inbox_show_greetings))
                        }
                        TextButton(onClick = { clear(group, members.map(InboxEntry::id)) }, enabled = actionsEnabled) {
                            Text(pluralStringResource(R.plurals.inbox_clear_greetings, count, count))
                        }
                    }
                }
            }
        }
        if (expanded) {
            for (member in members) {
                item(key = member.id) { row(member) }
            }
        }
    }
}

@Composable
private fun InboxAppHeader(
    source: AppSource,
    label: String?,
    actionsEnabled: Boolean,
    clear: () -> Unit,
) {
    val scope = stringResource(R.string.inbox_app_profile, source.packageName, source.profileId)
    val displayName = label?.takeUnless { it == source.packageName }
    Column {
        InboxGroupHeading(displayName ?: scope)
        if (displayName != null) Text(scope, style = MaterialTheme.typography.bodySmall)
        TextButton(onClick = clear, enabled = actionsEnabled) {
            Text(stringResource(R.string.inbox_clear_app))
        }
    }
}

@Composable
private fun InboxGroupHeading(label: String) {
    Text(label, modifier = Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
}

@Composable
private fun InboxEmpty(
    section: InboxSection,
    hasSearch: Boolean,
) {
    val message =
        when {
            hasSearch -> R.string.inbox_no_results
            section.history -> R.string.inbox_empty_history
            section == InboxSection.PHONE_NUMBER_SENDERS -> R.string.inbox_empty_phone_number_senders
            else -> R.string.inbox_empty_active
        }
    Text(stringResource(message), style = MaterialTheme.typography.bodyLarge)
}

@Composable
private fun InboxHoldReason(entry: InboxEntry) {
    if (entry.reason.isBlank() || entry.reason == SAVED_COPY_REASON) return
    val reason =
        when (entry.reason) {
            CaptureReason.FOCUS_HOLD.name -> R.string.inbox_reason_focus
            CaptureReason.COMMERCE_PROMOTION.name -> R.string.inbox_reason_promotion
            CaptureReason.COMMERCE_UNCERTAIN_OVERLAP.name -> R.string.inbox_reason_uncertain_commerce
            CaptureReason.STRANGERS.name -> R.string.inbox_reason_phone_number
            CaptureReason.CHAT_MODE.name ->
                when (entry.ordinaryDisposition) {
                    CaptureDisposition.MUTE.name -> R.string.inbox_reason_group_mute
                    CaptureDisposition.BATCH.name -> R.string.inbox_reason_group_batch
                    else -> null
                }
            CaptureReason.APP_MODE.name ->
                when (entry.ordinaryDisposition) {
                    CaptureDisposition.MUTE.name -> R.string.inbox_reason_app_mute
                    CaptureDisposition.BATCH.name -> R.string.inbox_reason_app_batch
                    else -> null
                }
            else -> null
        }
    Text(if (reason == null) stringResource(R.string.inbox_held_reason, entry.reason) else stringResource(reason))
}

@Composable
private fun InboxItem(
    entry: InboxEntry,
    source: AppSource,
    sourceDirectory: InboxSourceDirectory,
    formattedTime: String,
    canMarkRead: Boolean,
    actionsEnabled: Boolean,
    open: (() -> Unit)?,
    markRead: () -> Unit,
    clear: () -> Unit,
    alwaysAllow: (() -> Unit)?,
    addVip: (() -> Unit)?,
    editGroupRule: (() -> Unit)?,
    markImportant: (() -> Unit)?,
) {
    val card = Modifier.fillMaxWidth()
    val modifier =
        if (open == null) {
            card
        } else {
            card.clickable(
                enabled = actionsEnabled,
                role = Role.Button,
                onClickLabel = stringResource(R.string.inbox_open_source),
                onClick = open,
            )
        }
    val unread = canMarkRead
    Card(
        modifier = modifier,
        colors =
            CardDefaults.cardColors(
                containerColor = if (unread) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.background,
            ),
        elevation = CardDefaults.cardElevation(defaultElevation = if (unread) 2.dp else 0.dp),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val identity by produceState(InboxSourceIdentity(), sourceDirectory, source) {
                value = InboxSourceIdentity()
                value = sourceDirectory.resolve(source)
            }
            val sourceLabel = entry.sourceLabel?.takeIf(String::isNotBlank) ?: identity.label ?: entry.sourcePackage
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                identity.icon?.let { bitmap ->
                    Image(
                        bitmap.asImageBitmap(),
                        contentDescription = null,
                        modifier = Modifier.size(28.dp).clip(MaterialTheme.shapes.small),
                    )
                }
                Text(
                    stringResource(R.string.inbox_source_and_time, sourceLabel, formattedTime),
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (unread) {
                    Text(
                        stringResource(R.string.inbox_unread),
                        modifier =
                            Modifier
                                .clip(MaterialTheme.shapes.small)
                                .background(MaterialTheme.colorScheme.primary)
                                .padding(horizontal = 8.dp, vertical = 2.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                }
            }
            Text(
                entry.title.ifBlank { stringResource(R.string.inbox_untitled) },
                style = MaterialTheme.typography.titleMedium,
                fontWeight = if (unread) FontWeight.SemiBold else FontWeight.Normal,
            )
            entry.preview?.takeIf(String::isNotBlank)?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, maxLines = 4, overflow = TextOverflow.Ellipsis)
            }
            InboxHoldReason(entry)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (canMarkRead) {
                    TextButton(onClick = markRead, enabled = actionsEnabled) {
                        Text(stringResource(R.string.inbox_mark_read))
                    }
                }
                TextButton(onClick = clear, enabled = actionsEnabled) {
                    Text(stringResource(R.string.inbox_clear))
                }
            }
            // Saved copies were never held, so Always allow has nothing to change for them.
            if (alwaysAllow != null && entry.reason != SAVED_COPY_REASON) {
                TextButton(onClick = alwaysAllow, enabled = actionsEnabled) {
                    Text(stringResource(R.string.inbox_always_allow_app))
                }
            }
            if (addVip != null) {
                TextButton(onClick = addVip, enabled = actionsEnabled) {
                    Text(stringResource(R.string.inbox_vip_title))
                }
            }
            if (editGroupRule != null) {
                TextButton(onClick = editGroupRule, enabled = actionsEnabled) {
                    Text(stringResource(R.string.inbox_edit_group_rule))
                }
            }
            if (markImportant != null) {
                TextButton(onClick = markImportant, enabled = actionsEnabled) {
                    Text(stringResource(R.string.inbox_mark_important))
                }
            }
        }
    }
}
