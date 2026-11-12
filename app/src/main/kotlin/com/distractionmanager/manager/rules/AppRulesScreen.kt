package com.distractionmanager.manager.rules

import android.database.SQLException
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.distractionmanager.domain.capture.DeliveryMode
import com.distractionmanager.domain.capture.normalizeCommerceTransactionPhrase
import com.distractionmanager.manager.R
import com.distractionmanager.manager.storage.GroupRuleStore
import com.distractionmanager.manager.storage.InboxStore
import com.distractionmanager.manager.storage.VipRuleStore
import kotlinx.coroutines.launch

@Composable
internal fun AppRulesScreen(
    inboxStore: InboxStore,
    ruleStore: AppRuleStore,
    resumeRevision: Int,
    saveRule: suspend (AppSource, AppRuleSettings) -> Boolean = ruleStore::saveDurably,
    vipRules: VipRuleStore? = null,
    removeVip: (suspend (AppSource, Long) -> Boolean)? = null,
    groupRules: GroupRuleStore? = null,
    removeGroupRule: (suspend (AppSource, Long) -> Boolean)? = null,
    phoneNumberSenderRoutingVerified: (AppSource) -> Boolean = { false },
    backToInbox: () -> Unit,
) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var options by remember { mutableStateOf<List<AppRuleOption>?>(null) }
    var loadFailed by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var saveFailed by remember { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    var search by rememberSaveable { mutableStateOf("") }
    var selectedPackage by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedProfile by rememberSaveable { mutableIntStateOf(0) }
    var draftMode by rememberSaveable { mutableStateOf(DeliveryMode.INSTANT) }
    var draftAllow by rememberSaveable { mutableStateOf(false) }
    var draftCommerce by rememberSaveable { mutableStateOf(false) }
    var draftPhoneNumberSenders by rememberSaveable { mutableStateOf(false) }
    var draftCategory by rememberSaveable { mutableStateOf<CommerceCategory?>(null) }
    var draftTransactions by rememberSaveable { mutableStateOf("") }

    LaunchedEffect(context, inboxStore, ruleStore, vipRules, groupRules, retry, resumeRevision) {
        loadFailed = false
        try {
            options = loadAppRuleOptions(context, inboxStore, ruleStore, vipRules, groupRules)
        } catch (_: SQLException) {
            loadFailed = true
        }
    }

    val selected = options?.firstOrNull { it.source.packageName == selectedPackage && it.source.profileId == selectedProfile }
    val leaveEditor = {
        selectedPackage = null
        saveFailed = false
    }
    BackHandler(enabled = selected != null) { if (!saving) leaveEditor() }
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Box(modifier = Modifier.windowInsetsPadding(WindowInsets.safeDrawing), contentAlignment = Alignment.TopCenter) {
            LazyColumn(
                modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth(),
                contentPadding = PaddingValues(24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (selected != null) {
                    item(key = "editor") {
                        val showPhoneNumberSenders = phoneNumberSenderRoutingVerified(selected.source)
                        AppRuleEditor(
                            option = selected,
                            mode = draftMode,
                            alwaysAllow = draftAllow,
                            commerceEnabled = draftCommerce,
                            phoneNumberSendersEnabled = draftPhoneNumberSenders.takeIf { showPhoneNumberSenders },
                            choosePhoneNumberSenders = { draftPhoneNumberSenders = it },
                            category = draftCategory,
                            transactionText = draftTransactions,
                            saving = saving,
                            saveFailed = saveFailed,
                            chooseMode = { draftMode = it },
                            chooseAlwaysAllow = { draftAllow = it },
                            chooseCommerce = { draftCommerce = it },
                            chooseCategory = { draftCategory = it },
                            changeTransactionText = { draftTransactions = it },
                            goBack = leaveEditor,
                            savedChatRules = {
                                val source = selected.source
                                if (vipRules != null && removeVip != null) {
                                    SavedVipRules(source, vipRules, { removeVip(source, it) }, onRemoved = { retry++ })
                                }
                                if (groupRules != null && removeGroupRule != null) {
                                    SavedGroupRules(source, groupRules, { removeGroupRule(source, it) }, onRemoved = { retry++ })
                                }
                            },
                            save = { transactions ->
                                if (!saving) {
                                    saving = true
                                    saveFailed = false
                                    val settings =
                                        AppRuleSettings(
                                            mode = draftMode,
                                            alwaysAllow = draftAllow,
                                            commerceEnabled = draftCommerce,
                                            commerceTransactions = transactions,
                                            commerceCategory = draftCategory,
                                            phoneNumberSendersEnabled =
                                                if (showPhoneNumberSenders) {
                                                    draftPhoneNumberSenders
                                                } else {
                                                    ruleStore.get(selected.source).phoneNumberSendersEnabled
                                                },
                                        )
                                    scope.launch {
                                        try {
                                            if (saveRule(selected.source, settings)) {
                                                leaveEditor()
                                                retry++
                                            } else {
                                                saveFailed = true
                                            }
                                        } catch (_: SQLException) {
                                            saveFailed = true
                                        } finally {
                                            saving = false
                                        }
                                    }
                                }
                            },
                        )
                    }
                } else {
                    item(key = "header") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = backToInbox) { Text(stringResource(R.string.app_rules_back_inbox)) }
                            RulesHeading(stringResource(R.string.app_rules_title))
                            Text(stringResource(R.string.app_rules_delivery_status))
                            OutlinedTextField(
                                value = search,
                                onValueChange = { search = it },
                                label = { Text(stringResource(R.string.app_rules_search)) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                    val available = options
                    when {
                        loadFailed ->
                            item {
                                Text(stringResource(R.string.app_rules_load_failed))
                                TextButton(onClick = { retry++ }) { Text(stringResource(R.string.app_rules_retry)) }
                            }
                        available == null -> item { Text(stringResource(R.string.app_rules_loading)) }
                        available.isEmpty() -> item { Text(stringResource(R.string.app_rules_empty)) }
                        else -> {
                            val query = search.trim()
                            val matches =
                                available.filter {
                                    it.label.contains(query, ignoreCase = true) || it.source.packageName.contains(query, ignoreCase = true)
                                }
                            if (matches.isEmpty()) {
                                item { Text(stringResource(R.string.app_rules_no_matches)) }
                            }
                            items(matches, key = { "${it.source.profileId}:${it.source.packageName}" }) { option ->
                                TextButton(
                                    modifier = Modifier.fillMaxWidth(),
                                    onClick = {
                                        val settings = ruleStore.get(option.source)
                                        draftMode = settings.mode
                                        draftAllow = settings.alwaysAllow
                                        draftCommerce = settings.commerceEnabled
                                        draftPhoneNumberSenders = settings.phoneNumberSendersEnabled
                                        draftCategory = settings.commerceCategory
                                        draftTransactions = settings.commerceTransactions.sorted().joinToString("\n")
                                        selectedProfile = option.source.profileId
                                        selectedPackage = option.source.packageName
                                    },
                                ) {
                                    AppRuleLabel(option, modifier = Modifier.fillMaxWidth())
                                }
                                HorizontalDivider()
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AppRuleEditor(
    option: AppRuleOption,
    mode: DeliveryMode,
    alwaysAllow: Boolean,
    commerceEnabled: Boolean,
    phoneNumberSendersEnabled: Boolean?,
    choosePhoneNumberSenders: (Boolean) -> Unit,
    category: CommerceCategory?,
    transactionText: String,
    saving: Boolean,
    saveFailed: Boolean,
    chooseMode: (DeliveryMode) -> Unit,
    chooseAlwaysAllow: (Boolean) -> Unit,
    chooseCommerce: (Boolean) -> Unit,
    chooseCategory: (CommerceCategory?) -> Unit,
    changeTransactionText: (String) -> Unit,
    goBack: () -> Unit,
    savedChatRules: @Composable () -> Unit,
    save: (Set<String>) -> Unit,
) {
    val lines = transactionText.lines().filter(String::isNotBlank)
    val transactions = lines.mapNotNull(::normalizeCommerceTransactionPhrase)
    val invalidPhrases = transactions.size != lines.size
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        TextButton(onClick = goBack, enabled = !saving) { Text(stringResource(R.string.app_rules_back_picker)) }
        RulesHeading(option.label)
        if (option.label != option.source.packageName || option.otherProfile) {
            Text(appRuleSubtitle(option))
        }
        Column(modifier = Modifier.selectableGroup()) {
            DeliveryMode.entries.forEach { choice ->
                val (title, explanation) =
                    when (choice) {
                        DeliveryMode.INSTANT -> R.string.app_rules_instant to R.string.app_rules_instant_description
                        DeliveryMode.BATCH -> R.string.app_rules_batch to R.string.app_rules_batch_description
                        DeliveryMode.MUTE -> R.string.app_rules_mute to R.string.app_rules_mute_description
                    }
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .selectable(
                                selected = mode == choice,
                                enabled = !saving,
                                onClick = { chooseMode(choice) },
                                role = Role.RadioButton,
                            ).padding(vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = mode == choice, onClick = null, enabled = !saving)
                    Column {
                        Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(explanation), style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
        HorizontalDivider()
        AppRuleSwitch(
            title = R.string.app_rules_always_allow,
            description = R.string.app_rules_always_allow_description,
            checked = alwaysAllow,
            enabled = !saving,
            onChange = chooseAlwaysAllow,
        )
        HorizontalDivider()
        if (phoneNumberSendersEnabled != null) {
            AppRuleSwitch(
                title = R.string.app_rules_phone_number_senders,
                description = R.string.app_rules_phone_number_senders_description,
                checked = phoneNumberSendersEnabled,
                enabled = !saving,
                onChange = choosePhoneNumberSenders,
            )
            HorizontalDivider()
        }
        CommerceCategoryPicker(category, suggestedCommerceCategory(option.source.packageName), !saving, chooseCategory)
        AppRuleSwitch(
            title = R.string.app_rules_commerce,
            description = R.string.app_rules_commerce_description,
            checked = commerceEnabled,
            enabled = !saving,
            onChange = chooseCommerce,
        )
        if (commerceEnabled || transactionText.isNotBlank()) {
            OutlinedTextField(
                value = transactionText,
                enabled = !saving,
                onValueChange = changeTransactionText,
                label = { Text(stringResource(R.string.app_rules_transaction_phrases)) },
                supportingText = {
                    Text(
                        stringResource(if (invalidPhrases) R.string.app_rules_transaction_invalid else R.string.app_rules_transaction_help),
                    )
                },
                isError = invalidPhrases,
                minLines = 2,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (saveFailed) {
            Text(
                stringResource(R.string.app_rules_save_failed),
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                color = MaterialTheme.colorScheme.error,
            )
        }
        Button(onClick = { save(transactions.toSet()) }, enabled = !invalidPhrases && !saving) {
            Text(stringResource(R.string.app_rules_save))
        }
        savedChatRules()
    }
}

@Composable
private fun CommerceCategoryPicker(
    category: CommerceCategory?,
    suggestion: CommerceCategory?,
    enabled: Boolean,
    chooseCategory: (CommerceCategory?) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    if (category == null && suggestion != null) {
        Text(
            stringResource(R.string.app_rules_commerce_category_suggestion, stringResource(suggestion.label)),
            style = MaterialTheme.typography.bodyMedium,
        )
    }
    Box {
        val selection = stringResource(category?.label ?: R.string.app_rules_commerce_no_category)
        TextButton(onClick = { expanded = true }, enabled = enabled) {
            Text(stringResource(R.string.app_rules_commerce_category, selection))
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.app_rules_commerce_no_category)) },
                onClick = {
                    chooseCategory(null)
                    expanded = false
                },
            )
            CommerceCategory.entries.forEach { option ->
                DropdownMenuItem(
                    text = { Text(stringResource(option.label)) },
                    onClick = {
                        chooseCategory(option)
                        expanded = false
                    },
                )
            }
        }
    }
}

private fun suggestedCommerceCategory(packageName: String): CommerceCategory? =
    when (packageName) {
        "in.amazon.mShop.android.shopping", "com.flipkart.android", "com.myntra.android" -> CommerceCategory.SHOPPING
        "in.swiggy.android", "com.application.zomato" -> CommerceCategory.FOOD
        "com.phonepe.app", "net.one97.paytm" -> CommerceCategory.FINTECH
        "com.makemytrip" -> CommerceCategory.TRAVEL
        else -> null
    }

private val CommerceCategory.label: Int
    @StringRes get() =
        when (this) {
            CommerceCategory.SHOPPING -> R.string.app_rules_commerce_shopping
            CommerceCategory.FOOD -> R.string.app_rules_commerce_food
            CommerceCategory.FINTECH -> R.string.app_rules_commerce_fintech
            CommerceCategory.TRAVEL -> R.string.app_rules_commerce_travel
        }

@Composable
private fun AppRuleSwitch(
    @StringRes title: Int,
    @StringRes description: Int,
    checked: Boolean,
    enabled: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onChange),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(description), style = MaterialTheme.typography.bodyMedium)
        }
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}

@Composable
private fun RulesHeading(title: String) {
    Text(title, modifier = Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineLarge)
}

@Composable
private fun AppRuleLabel(
    option: AppRuleOption,
    modifier: Modifier = Modifier,
) {
    Column(modifier) {
        Text(option.label, style = MaterialTheme.typography.titleMedium)
        if (option.label != option.source.packageName || option.otherProfile) {
            Text(appRuleSubtitle(option), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun appRuleSubtitle(option: AppRuleOption): String =
    if (option.otherProfile) {
        stringResource(R.string.app_rules_other_profile, option.source.packageName, option.source.profileId)
    } else {
        option.source.packageName
    }
