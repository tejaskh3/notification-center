package com.distractionmanager.domain.lock

import java.time.LocalDateTime
import java.time.LocalTime

private const val MINUTES_PER_DAY = 24 * 60

/**
 * A daily window during which the selected apps cannot be opened. A window whose end is
 * earlier than its start runs overnight, for example 21:00 to 09:00.
 */
data class AppLockWindow(
    val startMinute: Int,
    val endMinute: Int,
) {
    init {
        require(startMinute in 0 until MINUTES_PER_DAY && endMinute in 0 until MINUTES_PER_DAY) {
            "Lock boundaries must be minutes within a day"
        }
        require(startMinute != endMinute) { "A lock window needs different start and end times" }
    }

    fun contains(time: LocalTime): Boolean {
        val minute = time.hour * 60 + time.minute
        return if (startMinute < endMinute) {
            minute in startMinute until endMinute
        } else {
            minute >= startMinute || minute < endMinute
        }
    }

    /** Encoded as `start-end` minutes for local storage. */
    fun encode(): String = "$startMinute-$endMinute"

    companion object {
        fun decode(value: String): AppLockWindow? {
            val parts = value.split('-')
            if (parts.size != 2) return null
            val start = parts[0].toIntOrNull() ?: return null
            val end = parts[1].toIntOrNull() ?: return null
            if (start !in 0 until MINUTES_PER_DAY || end !in 0 until MINUTES_PER_DAY || start == end) return null
            return AppLockWindow(start, end)
        }
    }
}

data class AppLockPolicy(
    val lockedPackages: Set<String>,
    val windows: List<AppLockWindow>,
    val strict: Boolean,
) {
    fun isLockActive(time: LocalTime): Boolean = lockedPackages.isNotEmpty() && windows.any { it.contains(time) }

    fun isBlocked(
        packageName: String,
        time: LocalTime,
    ): Boolean = packageName in lockedPackages && windows.any { it.contains(time) }

    /**
     * While a lock is running, the user can tighten it but not loosen it: no removing apps or
     * windows and no turning strict mode off. Otherwise a locked phone is one tap from unlocked.
     */
    fun allowsChange(
        next: AppLockPolicy,
        time: LocalTime,
    ): Boolean {
        if (!isLockActive(time)) return true
        return next.lockedPackages.containsAll(lockedPackages) &&
            next.windows.containsAll(windows) &&
            (next.strict || !strict)
    }

    /**
     * The first minute after [now] when no window covers the time, so blocked apps open again.
     * Returns null when the windows cover the whole day or no lock is active.
     */
    fun unlocksAt(now: LocalDateTime): LocalDateTime? {
        if (!isLockActive(now.toLocalTime())) return null
        var candidate = now.withSecond(0).withNano(0)
        repeat(MINUTES_PER_DAY) {
            candidate = candidate.plusMinutes(1)
            if (windows.none { it.contains(candidate.toLocalTime()) }) return candidate
        }
        return null
    }

    /** The next minute after [now] when the lock starts or ends, or null when it never changes. */
    fun nextChangeAt(now: LocalDateTime): LocalDateTime? {
        if (lockedPackages.isEmpty() || windows.isEmpty()) return null
        val activeNow = isLockActive(now.toLocalTime())
        var candidate = now.withSecond(0).withNano(0)
        repeat(MINUTES_PER_DAY) {
            candidate = candidate.plusMinutes(1)
            if (isLockActive(candidate.toLocalTime()) != activeNow) return candidate
        }
        return null
    }

    companion object {
        val EMPTY = AppLockPolicy(emptySet(), emptyList(), strict = false)
    }
}
