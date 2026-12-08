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
        MutableStateFlow(NotificationCountPreference(!resetPending && preferences.getBoolean(COUNT_NOTIFICATIONS, false), 0))
    val notificationCounts = mutableNotificationCounts.asStateFlow()

    // Saving a copy of every notification is on by default once setup is complete.
    private val mutableSaveAllNotifications = MutableStateFlow(!resetPending && preferences.getBoolean(SAVE_ALL_NOTIFICATIONS, true))
    val saveAllNotifications = mutableSaveAllNotifications.asStateFlow()

    fun setSaveAllNotifications(enabled: Boolean): Boolean {
        if (!preferences.edit().putBoolean(SAVE_ALL_NOTIFICATIONS, enabled).commit()) return false
        mutableSaveAllNotifications.value = enabled
        return true
    }

    private val mutableLastCountInterruption =
        MutableStateFlow(
            preferences.getLong(LAST_COUNT_INTERRUPTION, Long.MIN_VALUE).takeUnless { resetPending || it == Long.MIN_VALUE },
        )
    val lastCountInterruption = mutableLastCountInterruption.asStateFlow()

    val isConfigured: Boolean
        get() = !resetPending && preferences.getBoolean(MANUAL_CHECKING, false)

    val resetPending: Boolean
        get() = preferences.getBoolean(RESET_PENDING, false)

    fun completeManualSetup() {
        preferences.edit().putBoolean(MANUAL_CHECKING, true).apply()
    }

    /** Call under the application write lock on an I/O dispatcher. */
    fun setNotificationCountsEnabled(enabled: Boolean): Boolean {
        if (!isConfigured) return false
        if (notificationCounts.value.enabled == enabled) return true
        val previous = preferences.all[COUNT_NOTIFICATIONS] as? Boolean
        if (!preferences.edit().putBoolean(COUNT_NOTIFICATIONS, enabled).commit()) {
            val restore = preferences.edit()
            if (previous == null) restore.remove(COUNT_NOTIFICATIONS) else restore.putBoolean(COUNT_NOTIFICATIONS, previous)
            restore.apply()
            return false
        }
        updateNotificationCounts(enabled)
        return true
    }

    fun recordCountInterruption(date: LocalDate) {
        val epochDay = date.toEpochDay()
        if (!isConfigured || !notificationCounts.value.enabled || lastCountInterruption.value == epochDay) return
        preferences.edit().putLong(LAST_COUNT_INTERRUPTION, epochDay).apply()
        mutableLastCountInterruption.value = epochDay
    }

    // Persist intent before clearing data in other stores, so a restart can finish deletion.
    fun beginReset(): Boolean {
        val wasPending = resetPending
        if (!preferences.edit().putBoolean(RESET_PENDING, true).commit()) {
            // A failed commit still changes SharedPreferences in memory.
            if (!wasPending) preferences.edit().remove(RESET_PENDING).apply()
            return false
        }
        updateNotificationCounts(false)
        mutableSaveAllNotifications.value = false
        mutableLastCountInterruption.value = null
        return true
    }

    private fun updateNotificationCounts(enabled: Boolean) {
        mutableNotificationCounts.update { NotificationCountPreference(enabled, Math.incrementExact(it.revision)) }
    }

    fun finishReset(): Boolean {
        if (preferences.edit().clear().commit()) {
            mutableSaveAllNotifications.value = true
            return true
        }
        preferences.edit().putBoolean(RESET_PENDING, true).apply()
        return false
    }

    private companion object {
        const val MANUAL_CHECKING = "manual_checking"
        const val RESET_PENDING = "reset_pending"
        const val COUNT_NOTIFICATIONS = "count_notifications"
        const val LAST_COUNT_INTERRUPTION = "last_count_interruption"
        const val SAVE_ALL_NOTIFICATIONS = "save_all_notifications"
    }
}
