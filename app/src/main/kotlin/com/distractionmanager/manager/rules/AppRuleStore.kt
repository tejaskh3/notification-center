package com.distractionmanager.manager.rules

import android.content.Context
import android.content.SharedPreferences
import com.distractionmanager.domain.capture.DeliveryMode
import com.distractionmanager.domain.capture.normalizeCommerceTransactionPhrase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException

internal data class AppSource(
    val packageName: String,
    val profileId: Int,
)

internal enum class CommerceCategory {
    SHOPPING,
    FOOD,
    FINTECH,
    TRAVEL,
}

internal data class AppRuleSettings(
    val mode: DeliveryMode = DeliveryMode.INSTANT,
    val alwaysAllow: Boolean = false,
    val commerceEnabled: Boolean = false,
    val commerceTransactions: Set<String> = emptySet(),
    val commerceCategory: CommerceCategory? = null,
    val phoneNumberSendersEnabled: Boolean = false,
)

internal class AppRuleStore(
    context: Context,
) {
    private val preferences = context.getSharedPreferences("app_rules", Context.MODE_PRIVATE)

    fun get(source: AppSource): AppRuleSettings {
        val fields = preferences.getString(source.key(), null).orEmpty().split(':', limit = 4)
        val category = preferences.getString(source.categoryKey(), null)
        val mode = DeliveryMode.entries.firstOrNull { it.name == fields.first() } ?: DeliveryMode.INSTANT
        return AppRuleSettings(
            mode = mode,
            alwaysAllow = fields.getOrNull(1) == "allow",
            commerceEnabled = fields.getOrNull(2) == "commerce",
            commerceTransactions = readCommerceTransactions(fields.getOrNull(3)),
            commerceCategory = CommerceCategory.entries.firstOrNull { it.name == category },
            phoneNumberSendersEnabled = preferences.getBoolean(source.phoneNumberSendersKey(), false),
        )
    }

    suspend fun alwaysAllow(source: AppSource): Boolean =
        withContext(Dispatchers.IO) {
            val current = get(source)
            current.alwaysAllow || commitRule(source, current.copy(alwaysAllow = true), current)
        }

    suspend fun addCommerceTransaction(
        source: AppSource,
        text: String,
    ): Boolean =
        withContext(Dispatchers.IO) {
            val phrase = normalizeCommerceTransactionPhrase(text) ?: return@withContext false
            val current = get(source)
            if (!current.commerceEnabled) return@withContext false
            commitRule(source, current.copy(commerceTransactions = current.commerceTransactions + phrase), current)
        }

    fun configuredSources(): Set<AppSource> =
        preferences.all.keys.mapNotNullTo(mutableSetOf()) { key ->
            val sourceKey = key.removePrefix(CATEGORY_PREFIX).removePrefix(PHONE_NUMBER_SENDERS_PREFIX)
            val profileId = sourceKey.substringBefore(':').toIntOrNull() ?: return@mapNotNullTo null
            val packageName = sourceKey.substringAfter(':', "")
            packageName.takeIf(String::isNotEmpty)?.let { AppSource(it, profileId) }
        }

    fun save(
        source: AppSource,
        settings: AppRuleSettings,
    ) = editRule(source, settings).apply()

    suspend fun saveDurably(
        source: AppSource,
        settings: AppRuleSettings,
    ): Boolean =
        withContext(Dispatchers.IO) {
            commitRule(source, settings, get(source))
        }

    private fun commitRule(
        source: AppSource,
        settings: AppRuleSettings,
        previous: AppRuleSettings,
    ): Boolean {
        if (editRule(source, settings).commit()) return true
        // SharedPreferences applies an edit in memory even when it cannot write it to disk.
        editRule(source, previous).apply()
        return false
    }

    private fun editRule(
        source: AppSource,
        settings: AppRuleSettings,
    ): SharedPreferences.Editor {
        val phrases = settings.commerceTransactions.mapNotNull(::normalizeCommerceTransactionPhrase).toSet()
        val editor = preferences.edit()
        val category = settings.commerceCategory
        if (category == null) editor.remove(source.categoryKey()) else editor.putString(source.categoryKey(), category.name)
        if (settings.phoneNumberSendersEnabled) {
            editor.putBoolean(source.phoneNumberSendersKey(), true)
        } else {
            editor.remove(source.phoneNumberSendersKey())
        }
        if (settings.copy(commerceTransactions = phrases, commerceCategory = null, phoneNumberSendersEnabled = false) ==
            AppRuleSettings()
        ) {
            editor.remove(source.key())
        } else {
            val allow = if (settings.alwaysAllow) "allow" else ""
            val commerce = if (settings.commerceEnabled) "commerce" else ""
            val suffix =
                when {
                    phrases.isNotEmpty() -> ":$commerce:${JSONArray(phrases.sorted())}"
                    commerce.isNotEmpty() -> ":$commerce"
                    else -> ""
                }
            editor.putString(source.key(), "${settings.mode.name}:$allow$suffix")
        }
        return editor
    }

    /** Call on an I/O dispatcher during reset. */
    fun clear(): Boolean = preferences.edit().clear().commit()

    private fun readCommerceTransactions(stored: String?): Set<String> {
        if (stored == null) return emptySet()
        return try {
            val phrases = JSONArray(stored)
            (0 until phrases.length()).mapNotNullTo(mutableSetOf()) { index ->
                (phrases.opt(index) as? String)?.let(::normalizeCommerceTransactionPhrase)
            }
        } catch (_: JSONException) {
            emptySet()
        }
    }

    private fun AppSource.key() = "$profileId:$packageName"

    private fun AppSource.categoryKey() = CATEGORY_PREFIX + key()

    private fun AppSource.phoneNumberSendersKey() = PHONE_NUMBER_SENDERS_PREFIX + key()

    private companion object {
        const val CATEGORY_PREFIX = "commerce_category:"
        const val PHONE_NUMBER_SENDERS_PREFIX = "phone_number_senders:"
    }
}
