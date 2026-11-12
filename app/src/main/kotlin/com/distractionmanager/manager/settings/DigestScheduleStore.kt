package com.distractionmanager.manager.settings

import android.content.Context
import android.content.SharedPreferences
import android.database.SQLException
import com.distractionmanager.domain.digest.DigestSlotSchedule
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.time.Instant

internal data class SavedDigestSchedule(
    val schedule: DigestSlotSchedule,
    val revision: Long,
    val resumeAfter: Instant?,
)

internal class DigestScheduleStore(
    private val preferences: SharedPreferences,
) {
    constructor(context: Context) : this(context.getSharedPreferences("digest_schedule", Context.MODE_PRIVATE))

    fun read(): SavedDigestSchedule = read(preferences.all)

    private fun read(values: Map<String, *>): SavedDigestSchedule {
        val revision = (values[REVISION_KEY] as? Long)?.coerceAtLeast(0) ?: 0
        val fallback = emptySchedule.copy(revision = revision)
        val encoded = values[SCHEDULE_KEY] as? String ?: return fallback
        return try {
            val document = JSONObject(encoded)
            SavedDigestSchedule(
                schedule =
                    DigestSlotSchedule(
                        document.getBoolean("enabled"),
                        document.getJSONArray("weekdays").minutes(),
                        document.getJSONArray("weekends").minutes(),
                    ),
                revision = revision,
                resumeAfter = Instant.ofEpochMilli(document.getLong("resumeAfter")),
            )
        } catch (_: JSONException) {
            fallback
        } catch (_: IllegalArgumentException) {
            fallback
        }
    }

    /** Call under the application write lock on an I/O dispatcher. */
    fun save(
        schedule: DigestSlotSchedule,
        changedAt: Instant,
    ): Boolean {
        val values = preferences.all
        val previous = read(values)
        if (previous.schedule == schedule) return true
        val document =
            JSONObject()
                .put("enabled", schedule.enabled)
                .put("weekdays", JSONArray(schedule.weekdayMinutes.sorted()))
                .put("weekends", JSONArray(schedule.weekendMinutes.sorted()))
                .put("resumeAfter", changedAt.toEpochMilli())
        val saved =
            preferences
                .edit()
                .putString(SCHEDULE_KEY, document.toString())
                .putLong(REVISION_KEY, Math.incrementExact(previous.revision))
                .commit()
        if (saved) return true

        // SharedPreferences changes the in-memory values even if the write fails.
        preferences
            .edit()
            .putString(SCHEDULE_KEY, values[SCHEDULE_KEY] as? String)
            .restoreLong(REVISION_KEY, values[REVISION_KEY] as? Long)
            .apply()
        return false
    }

    /** Persist observed posting denial so recovery skips slots that have already passed. */
    fun recordPostingAvailability(
        allowed: Boolean,
        observedAt: Instant,
    ): Instant? {
        val values = preferences.all
        val previouslyAllowed = values[POSTING_ALLOWED_KEY] as? Boolean
        val previousRecovery = (values[POSTING_RECOVERY_KEY] as? Long)?.let(Instant::ofEpochMilli)
        if (allowed == previouslyAllowed || (allowed && previouslyAllowed == null)) return previousRecovery

        val recovery = if (allowed) maxOf(previousRecovery ?: observedAt, observedAt) else previousRecovery
        val editor = preferences.edit().putBoolean(POSTING_ALLOWED_KEY, allowed)
        if (recovery != null) editor.putLong(POSTING_RECOVERY_KEY, recovery.toEpochMilli())
        if (!editor.commit()) {
            val restore = preferences.edit().restoreLong(POSTING_RECOVERY_KEY, previousRecovery?.toEpochMilli())
            if (previouslyAllowed ==
                null
            ) {
                restore.remove(POSTING_ALLOWED_KEY)
            } else {
                restore.putBoolean(POSTING_ALLOWED_KEY, previouslyAllowed)
            }
            restore.apply()
            throw SQLException("Could not save digest posting availability")
        }
        return recovery
    }

    fun clear(): Boolean =
        preferences
            .edit()
            .clear()
            .putLong(REVISION_KEY, Math.incrementExact(read().revision))
            .commit()

    private companion object {
        const val SCHEDULE_KEY = "schedule"
        const val REVISION_KEY = "revision"
        const val POSTING_ALLOWED_KEY = "posting_allowed"
        const val POSTING_RECOVERY_KEY = "posting_recovery"
        val emptySchedule = SavedDigestSchedule(DigestSlotSchedule(false, emptySet(), emptySet()), 0, null)
    }
}

private fun SharedPreferences.Editor.restoreLong(
    key: String,
    value: Long?,
): SharedPreferences.Editor = if (value == null) remove(key) else putLong(key, value)

private fun JSONArray.minutes(): Set<Int> = (0 until length()).mapTo(mutableSetOf()) { getInt(it) }
