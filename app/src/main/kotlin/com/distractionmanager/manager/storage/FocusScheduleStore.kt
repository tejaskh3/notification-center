package com.distractionmanager.manager.storage

import androidx.room.withTransaction
import com.distractionmanager.domain.digest.DigestClockReading
import com.distractionmanager.domain.digest.DigestFocusGate
import com.distractionmanager.domain.focus.FocusGate
import com.distractionmanager.domain.focus.FocusWindow
import com.distractionmanager.domain.focus.FocusWindowKind
import com.distractionmanager.domain.focus.evaluateFocusGate
import org.json.JSONArray
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId

internal data class ScheduledFocusWindow(
    val window: FocusWindow,
    val sources: Set<FocusSource>,
    val name: String = "",
) {
    init {
        require(sources.isNotEmpty()) { "Select at least one source for each Focus window" }
        require(window.startDays.isNotEmpty()) { "Select at least one start day for each Focus window" }
    }
}

internal data class FocusSource(
    val packageName: String,
    val profileId: Int,
) {
    init {
        require(packageName.isNotBlank()) { "A Focus source needs a package name" }
    }
}

internal data class DigestFocusGates(
    val atCutoff: DigestFocusGate,
    val atDispatch: DigestFocusGate,
)

internal class FocusScheduleStore(
    private val database: ManagerDatabase,
    private val clock: DigestClockStore,
) {
    suspend fun save(
        reading: DigestClockReading,
        schedules: List<ScheduledFocusWindow>,
    ) {
        val ids = schedules.map { it.window.scheduleId }
        require(ids.size == ids.toSet().size) { "Focus schedule IDs must be unique" }
        clock.recordFocusEdit(reading, schedules.takeIf { it.isNotEmpty() }?.let(::encodeSchedules))
    }

    suspend fun current(): List<ScheduledFocusWindow> = decodeSchedules(database.digestClockDao().latestRevision()?.snapshot)

    /**
     * A null result means cutoff history is untrustworthy. An empty result is a known revision
     * with no applicable windows.
     */
    suspend fun atCutoff(
        reading: DigestClockReading,
        nominalAt: Instant,
        plannedClockEpochId: Long,
    ): List<ScheduledFocusWindow>? = clock.revisionAtCutoff(reading, nominalAt, plannedClockEpochId)?.let { decodeSchedules(it.snapshot) }

    /** Read both gates from one database snapshot using the zone in which the occurrence was planned. */
    suspend fun digestGates(
        sources: Set<FocusSource>,
        reading: DigestClockReading,
        nominalAt: Instant,
        plannedClockEpochId: Long,
        zone: ZoneId,
    ): Map<FocusSource, DigestFocusGates> =
        database.withTransaction {
            val cutoff = atCutoff(reading, nominalAt, plannedClockEpochId)
            val live = current()
            sources.associateWith { source ->
                DigestFocusGates(
                    cutoff?.gateFor(source, nominalAt, zone) ?: DigestFocusGate.UNKNOWN,
                    live.gateFor(source, reading.wallTime, zone),
                )
            }
        }
}

private fun List<ScheduledFocusWindow>.gateFor(
    source: FocusSource,
    at: Instant,
    zone: ZoneId,
): DigestFocusGate {
    val windows = filter { source in it.sources }.map(ScheduledFocusWindow::window)
    return if (evaluateFocusGate(windows, at, zone) == FocusGate.Open) DigestFocusGate.OPEN else DigestFocusGate.CLOSED
}

private fun encodeSchedules(schedules: List<ScheduledFocusWindow>): String {
    val windows = JSONArray()
    for ((window, sources, name) in schedules) {
        val selectedSources = JSONArray()
        for ((packageName, profileId) in sources.sortedWith(compareBy(FocusSource::packageName, FocusSource::profileId))) {
            selectedSources.put(JSONObject().put("package", packageName).put("profile", profileId))
        }
        windows.put(
            JSONObject()
                .put("id", window.scheduleId)
                .put("kind", window.kind.name)
                .put("name", name)
                .put("days", JSONArray(window.startDays.map(DayOfWeek::getValue).sorted()))
                .put("start", window.startMinute)
                .put("end", window.endMinute)
                .put("enabled", window.enabled)
                .put("sources", selectedSources),
        )
    }
    return JSONObject().put("version", 1).put("windows", windows).toString()
}

private fun decodeSchedules(snapshot: String?): List<ScheduledFocusWindow> {
    if (snapshot == null) return emptyList()
    val document = JSONObject(snapshot)
    check(document.getInt("version") == 1) { "Unsupported Focus schedule format" }
    val windows = document.getJSONArray("windows")
    return List(windows.length()) { index ->
        val entry = windows.getJSONObject(index)
        val days = entry.getJSONArray("days")
        val sources = entry.getJSONArray("sources")
        ScheduledFocusWindow(
            name = entry.optString("name"),
            window =
                FocusWindow(
                    scheduleId = entry.getLong("id"),
                    kind = FocusWindowKind.valueOf(entry.getString("kind")),
                    startDays = (0 until days.length()).mapTo(mutableSetOf()) { DayOfWeek.of(days.getInt(it)) },
                    startMinute = entry.getInt("start"),
                    endMinute = entry.getInt("end"),
                    enabled = entry.getBoolean("enabled"),
                ),
            sources =
                (0 until sources.length()).mapTo(mutableSetOf()) {
                    val source = sources.getJSONObject(it)
                    FocusSource(source.getString("package"), source.getInt("profile"))
                },
        )
    }
}
