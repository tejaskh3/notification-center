package com.distractionmanager.manager.settings

import android.content.Context
import androidx.test.platform.app.InstrumentationRegistry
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
            assertTrue(initialStore.activate(PausePeriod.THIRTY_MINUTES, now, ZoneId.of("Asia/Kolkata")))

            val reopened = PauseStore(context.getSharedPreferences(fileName, Context.MODE_PRIVATE))
            val deadline = now.plusSeconds(1_800)
            assertEquals(deadline, reopened.activeUntil(now))
            assertNull(reopened.activeUntil(deadline))
            assertEquals(deadline, reopened.lastDeadline())

            val earlyEnd = now.plusSeconds(30)
            assertTrue(reopened.resume(earlyEnd))
            assertNull(initialStore.activeUntil(earlyEnd))
            assertEquals(earlyEnd, initialStore.lastDeadline())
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
            assertTrue(store.activate(PausePeriod.ONE_HOUR, now, ZoneId.of("UTC"), oldGeneration))
            assertTrue(store.clear())
            assertFalse(store.activate(PausePeriod.ONE_HOUR, now, ZoneId.of("UTC"), oldGeneration))
            assertFalse(store.resume(now, oldGeneration))
            assertNull(store.lastDeadline())
            assertTrue(store.activate(PausePeriod.ONE_HOUR, now, ZoneId.of("UTC"), store.generation))
        } finally {
            context.deleteSharedPreferences(fileName)
        }
    }
}
