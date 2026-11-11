package com.distractionmanager.manager.rules

import android.content.Context
import com.distractionmanager.domain.capture.DeliveryMode

internal data class AppSource(
    val packageName: String,
    val profileId: Int,
)

internal data class AppRuleSettings(
    val mode: DeliveryMode = DeliveryMode.INSTANT,
    val alwaysAllow: Boolean = false,
)

internal class AppRuleStore(
    context: Context,
) {
    private val preferences = context.getSharedPreferences("app_rules", Context.MODE_PRIVATE)

    fun get(source: AppSource): AppRuleSettings {
        val stored = preferences.getString(source.key(), null) ?: return AppRuleSettings()
        val mode = DeliveryMode.entries.firstOrNull { it.name == stored.substringBefore(':') } ?: DeliveryMode.INSTANT
        return AppRuleSettings(mode, alwaysAllow = stored.substringAfter(':', "") == "allow")
    }

    fun configuredSources(): Set<AppSource> =
        preferences.all.keys.mapNotNullTo(mutableSetOf()) { key ->
            val profileId = key.substringBefore(':').toIntOrNull() ?: return@mapNotNullTo null
            val packageName = key.substringAfter(':', "")
            packageName.takeIf(String::isNotEmpty)?.let { AppSource(it, profileId) }
        }

    fun save(
        source: AppSource,
        settings: AppRuleSettings,
    ) {
        val editor = preferences.edit()
        if (settings == AppRuleSettings()) {
            editor.remove(source.key())
        } else {
            val allow = if (settings.alwaysAllow) "allow" else ""
            editor.putString(source.key(), "${settings.mode.name}:$allow")
        }
        editor.apply()
    }

    /** Call on an I/O dispatcher during reset. */
    fun clear(): Boolean = preferences.edit().clear().commit()

    private fun AppSource.key() = "$profileId:$packageName"
}
