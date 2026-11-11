package com.distractionmanager.manager.insights

import android.content.Context
import android.content.SharedPreferences
import com.distractionmanager.manager.storage.UsageHourTotals

internal class InsightsDisplayStore(
    private val preferences: SharedPreferences,
) {
    constructor(context: Context) : this(context.getSharedPreferences("insights_display", Context.MODE_PRIVATE))

    fun hiddenPackages(): Set<String> = preferences.getStringSet(HIDDEN_PACKAGES, emptySet()).orEmpty().toSet()

    /** Call from an I/O context with the app's reset lock held. */
    fun setHidden(
        packageName: String,
        hidden: Boolean,
    ): Boolean {
        require(packageName.isNotBlank())
        val current = hiddenPackages()
        val updated = if (hidden) current + packageName else current - packageName
        if (updated == current) return true

        if (preferences.edit().putStringSet(HIDDEN_PACKAGES, updated).commit()) return true
        // A failed disk write may already have updated SharedPreferences in memory.
        preferences.edit().putStringSet(HIDDEN_PACKAGES, current).apply()
        return false
    }

    fun clear(): Boolean = preferences.edit().clear().commit()

    private companion object {
        const val HIDDEN_PACKAGES = "hidden_packages"
    }
}

internal fun UsageHourTotals.showingApps(hiddenPackages: Set<String>): UsageHourTotals =
    if (hiddenPackages.isEmpty()) this else copy(apps = apps.filterNot { it.packageName in hiddenPackages })
