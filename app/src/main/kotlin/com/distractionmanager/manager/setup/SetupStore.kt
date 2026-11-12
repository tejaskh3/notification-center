package com.distractionmanager.manager.setup

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.time.LocalDate

internal data class NotificationCountPreference(
    val enabled: Boolean,
    val revision: Long,
)

internal class SetupStore(
    context: Context,
) {
    private val preferences = context.getSharedPreferences("setup", Context.MODE_PRIVATE)
    private val mutableNotificationCounts =
        MutableStateFlow(NotificationCountPreference(preferences.getBoolean(COUNT_NOTIFICATIONS, false), 0))
    val notificationCounts = mutableNotificationCounts.asStateFlow()

    private val mutableLastCountInterruption =
        MutableStateFlow(preferences.getLong(LAST_COUNT_INTERRUPTION, Long.MIN_VALUE).takeUnless { it == Long.MIN_VALUE })
    val lastCountInterruption = mutableLastCountInterruption.asStateFlow()

    val isConfigured: Boolean
        get() = !resetPending && preferences.getBoolean(MANUAL_CHECKING, false)

    val resetPending: Boolean
        get() = preferences.getBoolean(RESET_PENDING, false)

    fun completeManualSetup() {
        preferences.edit().putBoolean(MANUAL_CHECKING, true).apply()
    }

    fun setNotificationCountsEnabled(enabled: Boolean) {
        if (!isConfigured || notificationCounts.value.enabled == enabled) return
        preferences.edit().putBoolean(COUNT_NOTIFICATIONS, enabled).apply()
        updateNotificationCounts(enabled)
    }

    fun recordCountInterruption(date: LocalDate) {
        val epochDay = date.toEpochDay()
        if (!isConfigured || !notificationCounts.value.enabled || lastCountInterruption.value == epochDay) return
        preferences.edit().putLong(LAST_COUNT_INTERRUPTION, epochDay).apply()
        mutableLastCountInterruption.value = epochDay
    }

    // Persist intent before clearing data in other stores, so a restart can finish deletion.
    fun beginReset(): Boolean {
        val saved =
            preferences
                .edit()
                .clear()
                .putBoolean(RESET_PENDING, true)
                .commit()
        if (saved) {
            updateNotificationCounts(false)
            mutableLastCountInterruption.value = null
        }
        return saved
    }

    private fun updateNotificationCounts(enabled: Boolean) {
        mutableNotificationCounts.update { NotificationCountPreference(enabled, Math.incrementExact(it.revision)) }
    }

    fun finishReset(): Boolean = preferences.edit().clear().commit()

    private companion object {
        const val MANUAL_CHECKING = "manual_checking"
        const val RESET_PENDING = "reset_pending"
        const val COUNT_NOTIFICATIONS = "count_notifications"
        const val LAST_COUNT_INTERRUPTION = "last_count_interruption"
    }
}
