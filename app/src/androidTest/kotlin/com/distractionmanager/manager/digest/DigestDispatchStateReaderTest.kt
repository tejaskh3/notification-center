package com.distractionmanager.manager.digest

import android.content.Context
import androidx.test.platform.app.InstrumentationRegistry
import com.distractionmanager.domain.digest.DigestClockReading
import com.distractionmanager.domain.digest.DigestSlotSchedule
import com.distractionmanager.domain.digest.planDigestDispatch
import com.distractionmanager.manager.settings.DigestScheduleStore
import com.distractionmanager.manager.settings.PausePeriod
import com.distractionmanager.manager.settings.PauseStore
import com.distractionmanager.manager.storage.DigestClockStore
import com.distractionmanager.manager.storage.ManagerDatabase
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID

class DigestDispatchStateReaderTest {
    @Test
    fun persistedPauseSuppressesDueSlotsAndLaterScheduleEditSetsNewCutoff() =
        runBlocking {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val scheduleName = "digest-state-schedule-${UUID.randomUUID()}"
            val pauseName = "digest-state-pause-${UUID.randomUUID()}"
            val database = ManagerDatabase.inMemory(context)
            val zone = ZoneOffset.UTC
            val now = Instant.parse("2026-11-11T09:00:00Z")
            val schedule = DigestSlotSchedule(true, setOf(9 * 60, 10 * 60), emptySet())
            val clock = DigestClockStore(database, Duration.ZERO)
            val schedules = DigestScheduleStore(context.getSharedPreferences(scheduleName, Context.MODE_PRIVATE))
            val pause = PauseStore(context.getSharedPreferences(pauseName, Context.MODE_PRIVATE))
            val reader = DigestDispatchStateReader(schedules, pause, clock)
            val reading = DigestClockReading(now, 700_000, 1)
            try {
                assertNull(reader.read(reading, zone, 7))
                assertTrue(schedules.save(schedule, now.minusSeconds(3600)))
                val pauseStart = reading.copy(wallTime = now.minusSeconds(600), elapsedRealtimeMillis = 100_000)
                assertTrue(pause.activate(PausePeriod.THIRTY_MINUTES, pauseStart, zone))
                assertNull(reader.read(reading, zone, 7))
                assertNull(reader.read(reading.copy(wallTime = now.plusSeconds(3600)), zone, 7))

                clock.checkpoint(reading.copy(wallTime = now.minusSeconds(1), elapsedRealtimeMillis = 699_000))
                val deadline = now.plusSeconds(1200)
                val resumedReading = reading.copy(wallTime = deadline, elapsedRealtimeMillis = 1_900_000)
                val resumed = requireNotNull(reader.read(resumedReading, zone, 7))
                assertEquals(deadline, resumed.resumeAfter)
                assertEquals(7, resumed.retentionDays)
                val plan =
                    planDigestDispatch(
                        resumed.schedule,
                        resumed.dates,
                        resumed.zone,
                        resumed.now,
                        resumed.clockEpoch,
                        emptySet(),
                        resumed.resumeAfter,
                    )
                assertNull(plan.due)
                assertEquals(now.plusSeconds(3600), plan.nextFuture?.nominalAt)

                assertTrue(schedules.save(schedule.copy(weekendMinutes = setOf(600)), deadline.plusSeconds(1)))
                val editedReading = resumedReading.copy(wallTime = deadline.plusSeconds(1), elapsedRealtimeMillis = 1_901_000)
                val edited = requireNotNull(reader.read(editedReading, zone, 7))
                assertEquals(editedReading.wallTime, edited.resumeAfter)
                assertEquals(resumed.clockEpoch, edited.clockEpoch)
            } finally {
                context.deleteSharedPreferences(scheduleName)
                context.deleteSharedPreferences(pauseName)
                database.close()
            }
        }
}
