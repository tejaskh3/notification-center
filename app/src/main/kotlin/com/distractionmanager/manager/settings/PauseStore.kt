package com.distractionmanager.manager.settings

import android.content.Context
import android.content.SharedPreferences
import com.distractionmanager.domain.digest.DigestClockReading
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
    fun lastDeadline(reading: DigestClockReading? = null): Instant? = deadline(reading, activeOnly = false)

    fun activeUntil(now: Instant): Instant? = deadline(null, activeOnly = true)?.takeIf { it > now }

    fun activeUntil(reading: DigestClockReading): Instant? = deadline(reading, activeOnly = true)?.takeIf { it > reading.wallTime }

    private fun deadline(
        reading: DigestClockReading?,
        activeOnly: Boolean,
    ): Instant? {
        val saved = preferences.all
        if (activeOnly && saved[PAUSE_RESUMED] == true) return null
        val wallDeadline = (saved[PAUSE_UNTIL] as? Long)?.let(Instant::ofEpochMilli) ?: return null
        val elapsedDeadline = saved[PAUSE_ELAPSED_UNTIL] as? Long
        val bootCount = saved[PAUSE_BOOT] as? Int
        if (reading == null || bootCount == null || reading.bootCount != bootCount || elapsedDeadline == null) return wallDeadline
        val projected = reading.wallTime.plusMillis(elapsedDeadline - reading.elapsedRealtimeMillis)
        // Separate wall and elapsed reads can differ slightly without a clock change.
        return if (Duration.between(wallDeadline, projected).abs() < Duration.ofSeconds(1)) wallDeadline else projected
    }

    /** Call on an I/O dispatcher so an acknowledged pause survives process death. */
    fun activate(
        period: PausePeriod,
        reading: DigestClockReading,
        zone: ZoneId,
        expectedGeneration: Long = generation,
    ): Boolean =
        synchronized(preferences) {
            if (generation != expectedGeneration || !writesAllowed()) return@synchronized false
            val deadline = pauseDeadline(period, reading.wallTime, zone)
            val editor = preferences.edit().putLong(PAUSE_UNTIL, deadline.toEpochMilli()).remove(PAUSE_RESUMED)
            val bootCount = reading.bootCount
            if (period == PausePeriod.UNTIL_TOMORROW || bootCount == null) {
                editor.remove(PAUSE_ELAPSED_UNTIL).remove(PAUSE_BOOT)
            } else {
                val duration = Duration.between(reading.wallTime, deadline).toMillis()
                editor.putLong(PAUSE_ELAPSED_UNTIL, reading.elapsedRealtimeMillis + duration).putInt(PAUSE_BOOT, bootCount)
            }
            commitPause(editor)
        }

    /** Record the actual end of an active pause so past digest slots remain suppressed. */
    fun resume(
        reading: DigestClockReading,
        expectedGeneration: Long = generation,
    ): Boolean =
        synchronized(preferences) {
            if (generation != expectedGeneration || !writesAllowed()) return@synchronized false
            if (activeUntil(reading) == null) return@synchronized true
            val editor =
                preferences
                    .edit()
                    .putLong(PAUSE_UNTIL, reading.wallTime.toEpochMilli())
                    .putBoolean(PAUSE_RESUMED, true)
                    .remove(PAUSE_ELAPSED_UNTIL)
                    .remove(PAUSE_BOOT)
            commitPause(editor)
        }

    private fun commitPause(editor: SharedPreferences.Editor): Boolean {
        val previous = preferences.all
        if (editor.commit()) return true

        // Android changes the in-memory values even when a commit fails.
        val restore =
            preferences
                .edit()
                .remove(PAUSE_UNTIL)
                .remove(PAUSE_ELAPSED_UNTIL)
                .remove(PAUSE_BOOT)
                .remove(PAUSE_RESUMED)
        (previous[PAUSE_UNTIL] as? Long)?.let { restore.putLong(PAUSE_UNTIL, it) }
        (previous[PAUSE_ELAPSED_UNTIL] as? Long)?.let { restore.putLong(PAUSE_ELAPSED_UNTIL, it) }
        (previous[PAUSE_BOOT] as? Int)?.let { restore.putInt(PAUSE_BOOT, it) }
        (previous[PAUSE_RESUMED] as? Boolean)?.let { restore.putBoolean(PAUSE_RESUMED, it) }
        restore.apply()
        return false
    }

    /** Clear the deadline and reject pending commands from the previous setup. */
    fun clear(): Boolean =
        synchronized(preferences) {
            generation++
            preferences.edit().clear().commit()
        }
}

private const val PAUSE_UNTIL = "pause_until"
private const val PAUSE_ELAPSED_UNTIL = "pause_elapsed_until"
private const val PAUSE_BOOT = "pause_boot"
private const val PAUSE_RESUMED = "pause_resumed"
