package com.distractionmanager.manager.lock

import android.content.Context
import com.distractionmanager.domain.lock.AppLockPolicy
import com.distractionmanager.domain.lock.AppLockWindow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.LocalTime

internal enum class AppLockSaveResult {
    SAVED,

    /** The lock is running and the change would loosen it. */
    REFUSED_WHILE_LOCKED,
    FAILED,
}

/** Local lock settings. The accessibility service reads [policy] on every window change. */
internal class AppLockStore(
    private val context: Context,
) {
    private val preferences = context.getSharedPreferences("app_lock", Context.MODE_PRIVATE)
    private val mutablePolicy = MutableStateFlow(read())
    val policy: StateFlow<AppLockPolicy> = mutablePolicy.asStateFlow()

    fun save(
        next: AppLockPolicy,
        now: LocalTime = LocalTime.now(),
    ): AppLockSaveResult {
        if (!policy.value.allowsChange(next, now)) return AppLockSaveResult.REFUSED_WHILE_LOCKED
        val committed =
            preferences
                .edit()
                .putStringSet(LOCKED_PACKAGES, next.lockedPackages)
                .putStringSet(WINDOWS, next.windows.map(AppLockWindow::encode).toSet())
                .putBoolean(STRICT, next.strict)
                .commit()
        if (!committed) return AppLockSaveResult.FAILED
        mutablePolicy.value = next
        LockWidget.refresh(context)
        return AppLockSaveResult.SAVED
    }

    /** Local reset honors an active strict lock so deleting data cannot end it early. */
    fun clearUnlessLocked(now: LocalTime = LocalTime.now()): Boolean {
        val current = policy.value
        if (current.strict && current.isLockActive(now)) return true
        if (!preferences.edit().clear().commit()) return false
        mutablePolicy.value = AppLockPolicy.EMPTY
        LockWidget.refresh(context)
        return true
    }

    private fun read(): AppLockPolicy {
        val windows =
            preferences
                .getStringSet(WINDOWS, emptySet())
                .orEmpty()
                .mapNotNull(AppLockWindow::decode)
                .sortedBy { it.startMinute }
        return AppLockPolicy(
            lockedPackages = preferences.getStringSet(LOCKED_PACKAGES, emptySet()).orEmpty().toSet(),
            windows = windows,
            strict = preferences.getBoolean(STRICT, false),
        )
    }

    private companion object {
        const val LOCKED_PACKAGES = "locked_packages"
        const val WINDOWS = "windows"
        const val STRICT = "strict"
    }
}
