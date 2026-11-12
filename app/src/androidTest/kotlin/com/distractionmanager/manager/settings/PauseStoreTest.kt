package com.distractionmanager.manager.settings

import android.content.Context
import android.content.SharedPreferences
import androidx.test.platform.app.InstrumentationRegistry
import com.distractionmanager.domain.digest.DigestClockReading
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

class PauseStoreTest {
    @Test
    fun tomorrowUsesTheLocalMidnightAcrossTheSpringGap() {
        val now = Instant.parse("2026-03-08T05:30:00Z")
        val zone = ZoneId.of("America/New_York")

        assertEquals(Instant.parse("2026-03-09T04:00:00Z"), pauseDeadline(PausePeriod.UNTIL_TOMORROW, now, zone))
        assertEquals(now.plusSeconds(1_800), pauseDeadline(PausePeriod.THIRTY_MINUTES, now, zone))
        assertEquals(now.plusSeconds(3_600), pauseDeadline(PausePeriod.ONE_HOUR, now, zone))
    }

    @Test
    fun savedPauseCanBeReadByAnotherStoreAndResumeKeepsItsActualEnd() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val fileName = "pause-test-${UUID.randomUUID()}"
        val now = Instant.parse("2026-11-11T09:00:00Z")
        try {
            val initialStore = PauseStore(context.getSharedPreferences(fileName, Context.MODE_PRIVATE))
            assertNull(initialStore.activeUntil(now))
            assertTrue(initialStore.activate(PausePeriod.THIRTY_MINUTES, DigestClockReading(now, 0, null), ZoneId.of("Asia/Kolkata")))

            val reopened = PauseStore(context.getSharedPreferences(fileName, Context.MODE_PRIVATE))
            val deadline = now.plusSeconds(1_800)
            assertEquals(deadline, reopened.activeUntil(now))
            assertNull(reopened.activeUntil(deadline))
            assertEquals(deadline, reopened.lastDeadline())

            val earlyEnd = now.plusSeconds(30)
            assertTrue(reopened.resume(DigestClockReading(earlyEnd, 0, null)))
            assertNull(initialStore.activeUntil(earlyEnd))
            assertEquals(earlyEnd, initialStore.lastDeadline())
        } finally {
            context.deleteSharedPreferences(fileName)
        }
    }

    @Test
    fun timedPauseUsesElapsedTimeAfterWallClockChangesAndReopen() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val fileName = "pause-elapsed-test-${UUID.randomUUID()}"
        val preferences = context.getSharedPreferences(fileName, Context.MODE_PRIVATE)
        val start = DigestClockReading(Instant.parse("2026-11-11T09:00:00Z"), 60_000, 7)
        val zone = ZoneId.of("Asia/Kolkata")
        try {
            assertTrue(PauseStore(preferences).activate(PausePeriod.THIRTY_MINUTES, start, zone))
            val reopened = PauseStore(preferences)
            val fastClock = start.copy(wallTime = start.wallTime.plusSeconds(3_600), elapsedRealtimeMillis = 660_000)
            val slowClock = fastClock.copy(wallTime = start.wallTime.minusSeconds(3_600))
            assertEquals(fastClock.wallTime.plusSeconds(1_200), reopened.activeUntil(fastClock))
            assertEquals(slowClock.wallTime.plusSeconds(1_200), reopened.activeUntil(slowClock))
            assertNull(reopened.activeUntil(slowClock.copy(elapsedRealtimeMillis = 1_860_000)))
            assertEquals(start.wallTime.plusSeconds(1_800), reopened.lastDeadline(fastClock.copy(bootCount = 8)))

            assertTrue(reopened.resume(fastClock))
            assertEquals(fastClock.wallTime, reopened.lastDeadline(slowClock))
            assertNull(reopened.activeUntil(slowClock))
            assertTrue(reopened.activate(PausePeriod.UNTIL_TOMORROW, start, zone))
            assertEquals(pauseDeadline(PausePeriod.UNTIL_TOMORROW, start.wallTime, zone), reopened.lastDeadline(slowClock))
        } finally {
            context.deleteSharedPreferences(fileName)
        }
    }

    @Test
    fun clearRejectsDelayedCommandsFromAnOlderSetup() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val fileName = "pause-test-${UUID.randomUUID()}"
        val now = Instant.parse("2026-11-11T09:00:00Z")
        try {
            val store = PauseStore(context.getSharedPreferences(fileName, Context.MODE_PRIVATE))
            val oldGeneration = store.generation
            val reading = DigestClockReading(now, 0, null)
            assertTrue(store.activate(PausePeriod.ONE_HOUR, reading, ZoneId.of("UTC"), oldGeneration))
            assertTrue(store.clear())
            assertFalse(store.activate(PausePeriod.ONE_HOUR, reading, ZoneId.of("UTC"), oldGeneration))
            assertFalse(store.resume(reading, oldGeneration))
            assertNull(store.lastDeadline())
            assertTrue(store.activate(PausePeriod.ONE_HOUR, reading, ZoneId.of("UTC"), store.generation))
        } finally {
            context.deleteSharedPreferences(fileName)
        }
    }

    @Test
    fun failedPauseAndResumeKeepThePreviousDeadlineUntilRetrySucceeds() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val fileName = "pause-write-failure-test-${UUID.randomUUID()}"
        val preferences = context.getSharedPreferences(fileName, Context.MODE_PRIVATE)
        val failingPreferences =
            object : SharedPreferences by preferences {
                override fun edit(): SharedPreferences.Editor {
                    val delegate = preferences.edit()
                    return object : SharedPreferences.Editor by delegate {
                        override fun putLong(
                            key: String,
                            value: Long,
                        ) = this.also { delegate.putLong(key, value) }

                        override fun putInt(
                            key: String,
                            value: Int,
                        ) = this.also { delegate.putInt(key, value) }

                        override fun putBoolean(
                            key: String,
                            value: Boolean,
                        ) = this.also { delegate.putBoolean(key, value) }

                        override fun remove(key: String) = this.also { delegate.remove(key) }

                        override fun commit(): Boolean {
                            // Android exposes edited values in memory even on a failed commit.
                            delegate.apply()
                            return false
                        }
                    }
                }
            }
        val store = PauseStore(preferences)
        val failingStore = PauseStore(failingPreferences)
        val start = DigestClockReading(Instant.parse("2026-11-11T09:00:00Z"), 60_000, 7)
        val zone = ZoneId.of("Asia/Kolkata")
        try {
            assertFalse(failingStore.activate(PausePeriod.THIRTY_MINUTES, start, zone))
            assertNull(store.lastDeadline())
            assertTrue(store.activate(PausePeriod.THIRTY_MINUTES, start, zone))
            val pause = preferences.all

            val advanced = start.copy(wallTime = start.wallTime.plusSeconds(3_600), elapsedRealtimeMillis = 660_000)
            assertFalse(failingStore.activate(PausePeriod.UNTIL_TOMORROW, advanced, zone))
            assertEquals(pause, preferences.all)
            assertFalse(failingStore.resume(advanced))
            assertEquals(pause, preferences.all)
            assertEquals(advanced.wallTime.plusSeconds(1_200), store.activeUntil(advanced))

            assertTrue(store.resume(advanced))
            assertNull(store.activeUntil(advanced))
            assertEquals(advanced.wallTime, store.lastDeadline(advanced))
        } finally {
            context.deleteSharedPreferences(fileName)
        }
    }
}
