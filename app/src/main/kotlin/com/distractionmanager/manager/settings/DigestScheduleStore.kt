package com.distractionmanager.manager.settings

import android.content.Context
import android.content.SharedPreferences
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

    fun read(): SavedDigestSchedule {
        val values = preferences.all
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
        val previous = read()
        if (previous.schedule == schedule) return true
        val document =
            JSONObject()
                .put("enabled", schedule.enabled)
                .put("weekdays", JSONArray(schedule.weekdayMinutes.sorted()))
                .put("weekends", JSONArray(schedule.weekendMinutes.sorted()))
                .put("resumeAfter", changedAt.toEpochMilli())
        return preferences
            .edit()
            .putString(SCHEDULE_KEY, document.toString())
            .putLong(REVISION_KEY, Math.incrementExact(previous.revision))
            .commit()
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
        val emptySchedule = SavedDigestSchedule(DigestSlotSchedule(false, emptySet(), emptySet()), 0, null)
    }
}

private fun JSONArray.minutes(): Set<Int> = (0 until length()).mapTo(mutableSetOf()) { getInt(it) }
