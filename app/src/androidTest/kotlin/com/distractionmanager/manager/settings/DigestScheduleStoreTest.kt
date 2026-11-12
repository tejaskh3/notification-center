package com.distractionmanager.manager.settings

import android.content.Context
import android.content.SharedPreferences
import android.database.SQLException
import androidx.test.platform.app.InstrumentationRegistry
import com.distractionmanager.domain.digest.DigestSlotSchedule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.util.UUID

class DigestScheduleStoreTest {
    @Test
    fun savedScheduleKeepsLocalTimesAndResetInvalidatesItsRevision() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "digest-schedule-test-${UUID.randomUUID()}"
        val preferences = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        val now = Instant.parse("2026-11-11T09:00:00Z")
        try {
            val store = DigestScheduleStore(preferences)
            val initial = store.read()
            assertFalse(initial.schedule.enabled)
            assertNull(initial.resumeAfter)
            val schedule = DigestSlotSchedule(true, setOf(240, 540), setOf(600))
            assertTrue(store.save(schedule, now))
            val saved = DigestScheduleStore(preferences).read()
            assertEquals(schedule, saved.schedule)
            assertEquals(1L, saved.revision)
            assertEquals(now, saved.resumeAfter)
            assertTrue(store.save(schedule, now.plusSeconds(60)))
            assertEquals(saved, store.read())

            assertTrue(store.clear())
            val cleared = store.read()
            assertEquals(initial.schedule, cleared.schedule)
            assertEquals(2L, cleared.revision)
            assertNull(cleared.resumeAfter)
            assertTrue(store.save(schedule, now.plusSeconds(120)))
            assertEquals(3L, store.read().revision)
        } finally {
            context.deleteSharedPreferences(name)
        }
    }

    @Test
    fun observedPostingRecoverySurvivesStoreRecreationWithoutChangingScheduleRevision() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "digest-posting-recovery-test-${UUID.randomUUID()}"
        val preferences = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        val now = Instant.parse("2026-11-11T09:00:00Z")
        try {
            val store = DigestScheduleStore(preferences)
            assertTrue(store.save(DigestSlotSchedule(true, setOf(540), emptySet()), now))
            val schedule = store.read()
            assertNull(store.recordPostingAvailability(allowed = true, observedAt = now))
            assertNull(store.recordPostingAvailability(allowed = false, observedAt = now.plusSeconds(60)))

            val reopened = DigestScheduleStore(preferences)
            val recovery = now.plusSeconds(120)
            assertEquals(recovery, reopened.recordPostingAvailability(allowed = true, observedAt = recovery))
            assertEquals(recovery, reopened.recordPostingAvailability(allowed = true, observedAt = now.plusSeconds(180)))
            assertEquals(schedule, reopened.read())
            assertTrue(reopened.clear())
            assertNull(store.recordPostingAvailability(allowed = true, observedAt = now.plusSeconds(240)))
        } finally {
            context.deleteSharedPreferences(name)
        }
    }

    @Test
    fun failedWritesRestoreScheduleRevisionAndPostingBoundaryBeforeRetry() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "digest-write-failure-test-${UUID.randomUUID()}"
        val preferences = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        val failingPreferences =
            object : SharedPreferences by preferences {
                override fun edit(): SharedPreferences.Editor {
                    val delegate = preferences.edit()
                    return object : SharedPreferences.Editor by delegate {
                        override fun putString(
                            key: String,
                            value: String?,
                        ) = this.also { delegate.putString(key, value) }

                        override fun putLong(
                            key: String,
                            value: Long,
                        ) = this.also { delegate.putLong(key, value) }

                        override fun putBoolean(
                            key: String,
                            value: Boolean,
                        ) = this.also { delegate.putBoolean(key, value) }

                        override fun commit(): Boolean {
                            // A failed Android commit still changes the in-memory values.
                            delegate.apply()
                            return false
                        }
                    }
                }
            }
        val store = DigestScheduleStore(preferences)
        val failingStore = DigestScheduleStore(failingPreferences)
        val now = Instant.parse("2026-11-11T09:00:00Z")
        val initialSchedule = DigestSlotSchedule(true, setOf(540), emptySet())
        val changedSchedule = initialSchedule.copy(weekdayMinutes = setOf(600))
        try {
            assertTrue(store.save(initialSchedule, now))
            val saved = store.read()
            assertFalse(failingStore.save(changedSchedule, now.plusSeconds(60)))
            assertEquals(saved, store.read())
            assertTrue(store.save(changedSchedule, now.plusSeconds(120)))
            assertEquals(saved.revision + 1, store.read().revision)
            assertEquals(now.plusSeconds(120), store.read().resumeAfter)

            assertNull(store.recordPostingAvailability(allowed = false, observedAt = now.plusSeconds(180)))
            val denied = preferences.all
            assertThrows(SQLException::class.java) {
                failingStore.recordPostingAvailability(allowed = true, observedAt = now.plusSeconds(240))
            }
            assertEquals(denied, preferences.all)
            val recovery = now.plusSeconds(300)
            assertEquals(recovery, store.recordPostingAvailability(allowed = true, observedAt = recovery))
        } finally {
            context.deleteSharedPreferences(name)
        }
    }
}
