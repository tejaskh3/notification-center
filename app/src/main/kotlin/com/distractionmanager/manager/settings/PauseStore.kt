package com.distractionmanager.manager.settings

import android.content.Context
import android.content.SharedPreferences
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

internal enum class PausePeriod {
    THIRTY_MINUTES,
    ONE_HOUR,
    UNTIL_TOMORROW,
}

internal fun pauseDeadline(
    period: PausePeriod,
    activatedAt: Instant,
    zone: ZoneId,
): Instant =
    when (period) {
        PausePeriod.THIRTY_MINUTES -> activatedAt.plus(Duration.ofMinutes(30))
        PausePeriod.ONE_HOUR -> activatedAt.plus(Duration.ofHours(1))
        PausePeriod.UNTIL_TOMORROW ->
            activatedAt
                .atZone(zone)
                .toLocalDate()
                .plusDays(1)
                .atStartOfDay(zone)
                .toInstant()
    }

internal class PauseStore(
    private val preferences: SharedPreferences,
    private val writesAllowed: () -> Boolean = { true },
) {
    constructor(context: Context, writesAllowed: () -> Boolean = { true }) :
        this(context.getSharedPreferences("pause", Context.MODE_PRIVATE), writesAllowed)

    @Volatile
    var generation = 0L
        private set

    /** Keep the last deadline available to resume planning after an automatic expiry. */
    fun lastDeadline(): Instant? =
        preferences.getLong(PAUSE_UNTIL, Long.MIN_VALUE).takeUnless { it == Long.MIN_VALUE }?.let(Instant::ofEpochMilli)

    fun activeUntil(now: Instant): Instant? = lastDeadline()?.takeIf { it > now }

    /** Call on an I/O dispatcher so an acknowledged pause survives process death. */
    fun activate(
        period: PausePeriod,
        now: Instant,
        zone: ZoneId,
        expectedGeneration: Long = generation,
    ): Boolean =
        synchronized(preferences) {
            if (generation != expectedGeneration || !writesAllowed()) return@synchronized false
            preferences.edit().putLong(PAUSE_UNTIL, pauseDeadline(period, now, zone).toEpochMilli()).commit()
        }

    /** Record the actual end of an active pause so past digest slots remain suppressed. */
    fun resume(
        now: Instant,
        expectedGeneration: Long = generation,
    ): Boolean =
        synchronized(preferences) {
            if (generation != expectedGeneration || !writesAllowed()) return@synchronized false
            if (activeUntil(now) == null) return@synchronized true
            preferences.edit().putLong(PAUSE_UNTIL, now.toEpochMilli()).commit()
        }

    /** Clear the deadline and reject pending commands from the previous setup. */
    fun clear(): Boolean =
        synchronized(preferences) {
            generation++
            preferences.edit().clear().commit()
        }
}

private const val PAUSE_UNTIL = "pause_until"
