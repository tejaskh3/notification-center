package com.distractionmanager.manager.storage

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

class InsightsRetentionTest {
    @Test
    fun maintenanceKeepsBoundaryDayAndLeavesCollectionRevisionIntact() =
        runBlocking {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val database = Room.inMemoryDatabaseBuilder(context, ManagerDatabase::class.java).build()
            try {
                val oldestDay = LocalDate.of(2025, 11, 1)
                val earliestOffset = ZoneOffset.ofHours(14)
                val cutoff = oldestDay.atStartOfDay().toInstant(earliestOffset).toEpochMilli()
                val usage = database.usageDao()
                val expiredStart = cutoff - 60_000
                val boundaryStart = cutoff
                usage.insertWindow(UsageWindowRecord(expiredStart, cutoff, earliestOffset.id))
                usage.insertWindow(UsageWindowRecord(boundaryStart, cutoff + 60_000, earliestOffset.id))
                usage.insertDeviceDays(
                    listOf(
                        UsageDeviceDayRecord(expiredStart, oldestDay.minusDays(1).toEpochDay(), 60_000, 60_000, 60_000, 1),
                        UsageDeviceDayRecord(boundaryStart, oldestDay.toEpochDay(), 60_000, 60_000, 60_000, 1),
                    ),
                )
                val counts = database.notificationCountDao()
                val current = DailyNotificationCountRecord("com.example.synthetic", 0, oldestDay.toEpochDay(), 2, 0, 0)
                counts.upsertCounts(listOf(current.copy(localEpochDay = current.localEpochDay - 1), current))
                counts.upsertCheckpoint(NotificationCountCheckpointRecord(3))

                // UTC and UTC+14 have advanced to November 2, but UTC-12 is still November 1.
                database.pruneInsightsHistory(Instant.parse("2026-11-02T04:00:00Z"))

                assertFalse(usage.overlaps(expiredStart, cutoff))
                assertTrue(usage.overlaps(boundaryStart, cutoff + 60_000))
                assertEquals(setOf(oldestDay), UsageStore(database).deviceTotals(oldestDay.minusDays(1), oldestDay).keys)
                assertEquals(
                    NotificationCountSnapshot(3, listOf(current)),
                    NotificationCountStore(database).snapshot(oldestDay.minusDays(1), oldestDay.plusDays(1)),
                )
            } finally {
                database.close()
            }
        }
}
