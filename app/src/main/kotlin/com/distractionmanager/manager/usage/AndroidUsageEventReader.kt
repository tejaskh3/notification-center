package com.distractionmanager.manager.usage

import android.Manifest
import android.annotation.SuppressLint
import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Process
import android.os.UserManager
import com.distractionmanager.domain.usage.DeviceUsageEvent
import com.distractionmanager.domain.usage.ForegroundEvent
import com.distractionmanager.domain.usage.ScreenState
import com.distractionmanager.domain.usage.UsageActivity
import com.distractionmanager.domain.usage.UsageCollectionObservation
import com.distractionmanager.domain.usage.UsageInterval
import com.distractionmanager.manager.platform.readAndroidClock
import java.time.Instant
import java.time.ZoneId

internal sealed interface UsageEventRead {
    /** A successful query can still return partial history. This result carries no coverage claim. */
    data class Observed(
        val events: List<ForegroundEvent>,
        val deviceEvents: List<DeviceUsageEvent> = emptyList(),
    ) : UsageEventRead

    enum class Unavailable : UsageEventRead {
        ACCESS_DENIED,
        USER_LOCKED,
        QUERY_UNAVAILABLE,
    }
}

internal class AndroidUsageEventReader(
    context: Context,
) {
    private val appContext = context.applicationContext

    fun observe(): UsageCollectionObservation {
        val accessVerified =
            try {
                val ops = appContext.getSystemService(AppOpsManager::class.java)
                val users = appContext.getSystemService(UserManager::class.java)
                ops != null && users?.isUserUnlocked == true && hasUsageAccess(ops)
            } catch (_: SecurityException) {
                false
            }
        val clock = readAndroidClock(appContext)
        return UsageCollectionObservation(
            wallTime = clock.wallTime,
            elapsedRealtimeMillis = clock.elapsedRealtimeMillis,
            bootCount = clock.bootCount,
            zone = ZoneId.systemDefault(),
            accessVerified = accessVerified,
        )
    }

    /** Performs a system query and copies its event cursor. Call from the collector's I/O context. */
    @SuppressLint("MissingPermission") // The usage-stats AppOp is checked around the protected query.
    fun query(window: UsageInterval): UsageEventRead {
        return try {
            val ops =
                appContext.getSystemService(AppOpsManager::class.java)
                    ?: return UsageEventRead.Unavailable.QUERY_UNAVAILABLE
            val users =
                appContext.getSystemService(UserManager::class.java)
                    ?: return UsageEventRead.Unavailable.QUERY_UNAVAILABLE
            if (!users.isUserUnlocked) return UsageEventRead.Unavailable.USER_LOCKED
            if (!hasUsageAccess(ops)) return UsageEventRead.Unavailable.ACCESS_DENIED

            val stats =
                appContext.getSystemService(UsageStatsManager::class.java)
                    ?: return UsageEventRead.Unavailable.QUERY_UNAVAILABLE
            val cursor =
                stats.queryEvents(ceilingMillis(window.start), ceilingMillis(window.endExclusive))
                    ?: return UsageEventRead.Unavailable.QUERY_UNAVAILABLE
            // Android also uses an empty cursor for certain service failures.
            if (!cursor.hasNextEvent()) return UsageEventRead.Unavailable.QUERY_UNAVAILABLE
            val event = UsageEvents.Event()
            val foreground = mutableListOf<ForegroundEvent>()
            val device = mutableListOf<DeviceUsageEvent>()
            while (cursor.hasNextEvent()) {
                if (!cursor.getNextEvent(event)) return UsageEventRead.Unavailable.QUERY_UNAVAILABLE
                val deviceEvent = normalizeDeviceUsageEvent(event.eventType, event.timeStamp)
                if (deviceEvent != null) {
                    device.add(deviceEvent)
                } else {
                    normalizeForegroundEvent(event.eventType, event.timeStamp, event.packageName, event.className)?.let(foreground::add)
                }
            }
            when {
                !users.isUserUnlocked -> UsageEventRead.Unavailable.USER_LOCKED
                !hasUsageAccess(ops) -> UsageEventRead.Unavailable.ACCESS_DENIED
                else -> UsageEventRead.Observed(foreground, device)
            }
        } catch (_: SecurityException) {
            UsageEventRead.Unavailable.ACCESS_DENIED
        }
    }

    private fun hasUsageAccess(ops: AppOpsManager): Boolean =
        when (ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), appContext.packageName)) {
            AppOpsManager.MODE_ALLOWED -> true
            AppOpsManager.MODE_DEFAULT ->
                appContext.checkSelfPermission(Manifest.permission.PACKAGE_USAGE_STATS) == PackageManager.PERMISSION_GRANTED
            else -> false
        }
}

// Android's event clock has millisecond precision. Ceiling preserves the half-open query window.
private fun ceilingMillis(instant: Instant): Long {
    val millis = instant.toEpochMilli()
    return if (instant == Instant.ofEpochMilli(millis)) millis else Math.incrementExact(millis)
}

@Suppress("DEPRECATION") // MOVE_TO_* are the same event IDs as ACTIVITY_* and are present on API 28.
@SuppressLint("InlinedApi") // Device boundary IDs are only emitted on API 29 and later.
internal fun normalizeForegroundEvent(
    eventType: Int,
    timestampMillis: Long,
    packageName: String?,
    className: String?,
): ForegroundEvent? {
    val at = Instant.ofEpochMilli(timestampMillis)
    return when (eventType) {
        UsageEvents.Event.DEVICE_SHUTDOWN -> ForegroundEvent.Shutdown(at)
        UsageEvents.Event.DEVICE_STARTUP -> ForegroundEvent.Startup(at)
        UsageEvents.Event.MOVE_TO_FOREGROUND, UsageEvents.Event.MOVE_TO_BACKGROUND -> {
            val source = packageName?.takeIf(String::isNotBlank) ?: return null
            val activity = UsageActivity(source, className?.takeIf(String::isNotBlank))
            if (eventType == UsageEvents.Event.MOVE_TO_FOREGROUND) {
                ForegroundEvent.Resumed(at, activity)
            } else {
                ForegroundEvent.Paused(at, activity)
            }
        }
        else -> null
    }
}

internal fun normalizeDeviceUsageEvent(
    eventType: Int,
    timestampMillis: Long,
): DeviceUsageEvent? =
    when (eventType) {
        UsageEvents.Event.SCREEN_INTERACTIVE ->
            DeviceUsageEvent.ScreenChanged(Instant.ofEpochMilli(timestampMillis), ScreenState.INTERACTIVE)
        UsageEvents.Event.SCREEN_NON_INTERACTIVE ->
            DeviceUsageEvent.ScreenChanged(Instant.ofEpochMilli(timestampMillis), ScreenState.NON_INTERACTIVE)
        UsageEvents.Event.KEYGUARD_HIDDEN -> DeviceUsageEvent.KeyguardHidden(Instant.ofEpochMilli(timestampMillis))
        else -> null
    }
