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
    val commerceEnabled: Boolean = false,
)

internal class AppRuleStore(
    context: Context,
) {
    private val preferences = context.getSharedPreferences("app_rules", Context.MODE_PRIVATE)

    fun get(source: AppSource): AppRuleSettings {
        val stored = preferences.getString(source.key(), null) ?: return AppRuleSettings()
        val fields = stored.split(':', limit = 3)
        val mode = DeliveryMode.entries.firstOrNull { it.name == fields.first() } ?: DeliveryMode.INSTANT
        return AppRuleSettings(
            mode = mode,
            alwaysAllow = fields.getOrNull(1) == "allow",
            commerceEnabled = fields.getOrNull(2) == "commerce",
        )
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
            val commerce = if (settings.commerceEnabled) ":commerce" else ""
            editor.putString(source.key(), "${settings.mode.name}:$allow$commerce")
        }
        editor.apply()
    }

    /** Call on an I/O dispatcher during reset. */
    fun clear(): Boolean = preferences.edit().clear().commit()

    private fun AppSource.key() = "$profileId:$packageName"
}
