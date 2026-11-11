package com.distractionmanager.manager.setup

import android.content.Context

internal class SetupStore(
    context: Context,
) {
    private val preferences = context.getSharedPreferences("setup", Context.MODE_PRIVATE)

    val isConfigured: Boolean
        get() = !resetPending && preferences.getBoolean(MANUAL_CHECKING, false)

    val resetPending: Boolean
        get() = preferences.getBoolean(RESET_PENDING, false)

    fun completeManualSetup() {
        preferences.edit().putBoolean(MANUAL_CHECKING, true).apply()
    }

    // Persist intent before clearing data in other stores, so a restart can finish deletion.
    fun beginReset(): Boolean =
        preferences
            .edit()
            .clear()
            .putBoolean(RESET_PENDING, true)
            .commit()

    fun finishReset(): Boolean = preferences.edit().clear().commit()

    private companion object {
        const val MANUAL_CHECKING = "manual_checking"
        const val RESET_PENDING = "reset_pending"
    }
}
