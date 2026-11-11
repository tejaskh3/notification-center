package com.distractionmanager.manager.storage

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.distractionmanager.domain.digest.DigestClockReading
import com.distractionmanager.domain.digest.DigestFocusGate
import com.distractionmanager.domain.focus.FocusWindow
import com.distractionmanager.domain.focus.FocusWindowKind
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset

class FocusScheduleStoreTest {
    @Test
    fun digestGatesUseExactCutoffAndLiveRevisionsForEachProfile() =
        runBlocking {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val database = Room.inMemoryDatabaseBuilder(context, ManagerDatabase::class.java).build()
            try {
                val store = FocusScheduleStore(database, DigestClockStore(database, Duration.ZERO))
                val personal = FocusSource("com.example.synthetic", 0)
                val work = personal.copy(profileId = 10)
                val cutoff = DigestClockReading(Instant.parse("2026-11-11T09:00:00Z"), 100_000, 7)
                val live = cutoff.copy(wallTime = cutoff.wallTime.plusSeconds(1), elapsedRealtimeMillis = 101_000)
                val hold =
                    ScheduledFocusWindow(
                        FocusWindow(1, FocusWindowKind.HOLD, setOf(DayOfWeek.WEDNESDAY), 9 * 60, 10 * 60),
                        setOf(personal),
                    )
                store.save(cutoff, listOf(hold))
                store.save(live, listOf(hold.copy(sources = setOf(work))))

                assertEquals(
                    mapOf(
                        personal to DigestFocusGates(DigestFocusGate.CLOSED, DigestFocusGate.OPEN),
                        work to DigestFocusGates(DigestFocusGate.OPEN, DigestFocusGate.CLOSED),
                    ),
                    store.digestGates(setOf(personal, work), live, cutoff.wallTime, 1, ZoneOffset.UTC),
                )

                val afterReboot = live.copy(wallTime = live.wallTime.plusSeconds(1), elapsedRealtimeMillis = 100, bootCount = 8)
                assertEquals(
                    mapOf(work to DigestFocusGates(DigestFocusGate.UNKNOWN, DigestFocusGate.CLOSED)),
                    store.digestGates(setOf(work), afterReboot, cutoff.wallTime, 1, ZoneOffset.UTC),
                )
            } finally {
                database.close()
            }
        }

    @Test
    fun editsAndDeletionAreEffectiveAtTheirExactCutoff() =
        runBlocking {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val database = Room.inMemoryDatabaseBuilder(context, ManagerDatabase::class.java).build()
            try {
                val clock = DigestClockStore(database, Duration.ZERO)
                val store = FocusScheduleStore(database, clock)
                val start = DigestClockReading(Instant.parse("2026-11-11T09:00:00Z"), 100_000, 7)
                val edit = start.copy(wallTime = start.wallTime.plusSeconds(1), elapsedRealtimeMillis = 101_000)
                val deletion = edit.copy(wallTime = edit.wallTime.plusSeconds(1), elapsedRealtimeMillis = 102_000)
                val original =
                    ScheduledFocusWindow(
                        FocusWindow(1, FocusWindowKind.HOLD, setOf(DayOfWeek.FRIDAY, DayOfWeek.SUNDAY), 22 * 60, 7 * 60),
                        setOf(FocusSource("com.example.synthetic", 0), FocusSource("com.example.synthetic", 10)),
                    )
                val disabled = original.copy(window = original.window.copy(enabled = false))

                assertEquals(emptyList<ScheduledFocusWindow>(), store.current())
                store.save(start, listOf(original))
                assertEquals(listOf(original), store.current())
                store.save(edit, listOf(disabled))
                assertEquals(listOf(disabled), store.current())
                store.save(deletion, emptyList())
                assertEquals(emptyList<ScheduledFocusWindow>(), store.current())
                assertEquals(listOf(original), store.atCutoff(deletion, start.wallTime, 1))
                assertEquals(listOf(disabled), store.atCutoff(deletion, edit.wallTime, 1))
                assertEquals(emptyList<ScheduledFocusWindow>(), store.atCutoff(deletion, deletion.wallTime, 1))
                assertNull(store.atCutoff(deletion, start.wallTime.minusMillis(1), 1))
            } finally {
                database.close()
            }
        }
}
