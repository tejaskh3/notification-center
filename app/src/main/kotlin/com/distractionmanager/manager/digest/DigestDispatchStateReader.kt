package com.distractionmanager.manager.digest

import com.distractionmanager.domain.digest.DigestClockReading
import com.distractionmanager.domain.digest.DigestSlotSchedule
import com.distractionmanager.manager.settings.DigestScheduleStore
import com.distractionmanager.manager.settings.PauseStore
import com.distractionmanager.manager.storage.DigestClockStore
import java.time.ZoneId

internal class DigestDispatchStateReader(
    private val schedules: DigestScheduleStore,
    private val pause: PauseStore,
    private val clock: DigestClockStore,
) {
    /** Call under the application write lock with the clock reading for this dispatch. */
    suspend fun read(
        reading: DigestClockReading,
        zone: ZoneId,
        retentionDays: Int,
    ): DigestDispatchState? {
        val saved = schedules.read()
        if (!saved.schedule.hasSlots) return null

        val pauseDeadline = pause.lastDeadline()
        if (pauseDeadline != null && pauseDeadline > reading.wallTime) return null

        val resumeAfter = listOfNotNull(saved.resumeAfter, pauseDeadline).maxOrNull()
        val today = reading.wallTime.atZone(zone).toLocalDate()
        // Include nearby skipped dates and look a full week ahead for the next configured slot.
        val dates = today.minusDays(2)..today.plusDays(7)
        return DigestDispatchState(saved.schedule, dates, zone, reading, clock.checkpoint(reading).epoch, resumeAfter, retentionDays)
    }
}

internal val DigestSlotSchedule.hasSlots: Boolean
    get() = enabled && (weekdayMinutes.isNotEmpty() || weekendMinutes.isNotEmpty())
