package com.distractionmanager.manager.rules

import android.content.Context
import android.content.Intent
import android.os.Process
import com.distractionmanager.manager.platform.sourceProfileId
import com.distractionmanager.manager.storage.GroupRuleStore
import com.distractionmanager.manager.storage.InboxStore
import com.distractionmanager.manager.storage.VipRuleStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant

internal data class AppRuleOption(
    val source: AppSource,
    val label: String,
    val otherProfile: Boolean,
)

internal suspend fun loadAppRuleOptions(
    context: Context,
    inboxStore: InboxStore,
    ruleStore: AppRuleStore,
    vipRules: VipRuleStore? = null,
    groupRules: GroupRuleStore? = null,
): List<AppRuleOption> {
    val currentProfile = sourceProfileId(context, Process.myUserHandle())
    val labels = ruleStore.configuredSources().associateWithTo(mutableMapOf<AppSource, String?>()) { null }

    val chatSources = vipRules?.configuredSources().orEmpty() + groupRules?.configuredSources().orEmpty()
    chatSources.forEach { labels[AppSource(it.sourcePackage, it.profileId)] = null }

    inboxStore.observedSources(Instant.now()).forEach { source ->
        labels[AppSource(source.sourcePackage, source.profileId)] = source.sourceLabel?.takeIf(String::isNotBlank)
    }

    if (currentProfile != null) {
        withContext(Dispatchers.IO) {
            val packageManager = context.packageManager
            val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            packageManager.queryIntentActivities(launcher, 0).forEach { activity ->
                val source = AppSource(activity.activityInfo.packageName, currentProfile)
                labels[source] = activity.loadLabel(packageManager).toString().takeIf(String::isNotBlank)
            }
        }
    }

    return labels
        .filterKeys { it.packageName != context.packageName }
        .map { (source, label) -> AppRuleOption(source, label ?: source.packageName, source.profileId != currentProfile) }
        .sortedWith(
            compareBy(String.CASE_INSENSITIVE_ORDER, AppRuleOption::label).thenBy { it.source.packageName }.thenBy { it.source.profileId },
        )
}
