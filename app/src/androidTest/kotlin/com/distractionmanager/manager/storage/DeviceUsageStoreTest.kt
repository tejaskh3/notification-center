package com.distractionmanager.manager.storage

import android.database.sqlite.SQLiteException
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.platform.app.InstrumentationRegistry
import com.distractionmanager.domain.usage.DeviceDailyUsage
import com.distractionmanager.domain.usage.DeviceUsageCheckpoint
import com.distractionmanager.domain.usage.DeviceUsageEvent
import com.distractionmanager.domain.usage.DeviceUsageSessions
import com.distractionmanager.domain.usage.ForegroundCheckpoint
import com.distractionmanager.domain.usage.ForegroundSessions
import com.distractionmanager.domain.usage.ForegroundSpan
import com.distractionmanager.domain.usage.ScreenState
import com.distractionmanager.domain.usage.UsageCollectionObservation
import com.distractionmanager.domain.usage.UsageCollectionResult
import com.distractionmanager.domain.usage.UsageInterval
import com.distractionmanager.domain.usage.reduceDeviceUsageSessions
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset

class DeviceUsageStoreTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val database = Room.inMemoryDatabaseBuilder(context, ManagerDatabase::class.java).build()
    private val store = UsageStore(database)
    private val start = Instant.parse("2026-11-11T23:59:30Z")
    private val end = start.plusSeconds(60)
    private val date = start.atOffset(ZoneOffset.UTC).toLocalDate()
    private val nextDate = date.plusDays(1)
    private val window = UsageInterval(start, end)

    @get:Rule
    val migration = MigrationTestHelper(instrumentation, ManagerDatabase::class.java)

    @After
    fun closeDatabase() {
        database.close()
    }

    @Test
    fun deviceMetricsSplitAtMidnightAndClearWithAppUsage() =
        runBlocking {
            assertEquals(UsageWriteResult.APPLIED, store.record(0, UsageCollectionResult(null, observation(start))))
            val sessions =
                reduceDeviceUsageSessions(
                    window,
                    listOf(
                        DeviceUsageEvent.ScreenChanged(start.plusSeconds(10), ScreenState.INTERACTIVE),
                        DeviceUsageEvent.KeyguardHidden(start.plusSeconds(15)),
                        DeviceUsageEvent.KeyguardHidden(start.plusSeconds(40)),
                        DeviceUsageEvent.ScreenChanged(start.plusSeconds(45), ScreenState.NON_INTERACTIVE),
                    ),
                )
            assertEquals(UsageWriteResult.APPLIED, recordDeviceWindow(sessions))
            assertEquals(UsageWriteResult.STALE, recordDeviceWindow(sessions))

            val expected =
                mapOf(
                    date to DeviceDailyUsage(seconds(30), seconds(20), seconds(20), 1),
                    nextDate to DeviceDailyUsage(seconds(30), seconds(30), seconds(15), 1),
                )
            assertEquals(expected, store.totals(date, nextDate).device)
            assertEquals(expected, store.deviceTotals(date, nextDate, ZoneOffset.UTC))
            assertTrue(store.deviceTotals(date, nextDate, ZoneOffset.ofHours(2)).isEmpty())
            assertEquals(DeviceUsageCheckpoint(end, ScreenState.NON_INTERACTIVE), store.readState().device)

            SavedDataStore(database).delete()

            assertTrue(store.totals(date, nextDate).device.isEmpty())
            assertEquals(UsageStoreState(3, null, null), store.readState())
        }

    @Test
    fun knownOffCarriesZeroInteractiveTimeAcrossTheWindow() =
        runBlocking {
            assertEquals(UsageWriteResult.APPLIED, store.record(0, UsageCollectionResult(null, observation(start))))
            val sessions = reduceDeviceUsageSessions(window, listOf(DeviceUsageEvent.ScreenChanged(start, ScreenState.NON_INTERACTIVE)))
            assertEquals(UsageWriteResult.APPLIED, recordDeviceWindow(sessions))
            assertEquals(DeviceDailyUsage(seconds(30), seconds(30), Duration.ZERO, 0), store.totals(date, date).device.getValue(date))
            assertEquals(UsageWriteResult.APPLIED, store.record(2, UsageCollectionResult(null, null)))
            assertNull(store.readState().device)
        }

    @Test
    fun failedDeviceInsertRollsBackForegroundWindowAndCheckpoint() {
        runBlocking { assertEquals(UsageWriteResult.APPLIED, store.record(0, UsageCollectionResult(null, observation(start)))) }
        database.openHelper.writableDatabase.execSQL(
            """
            CREATE TRIGGER fail_device_day BEFORE INSERT ON usage_device_day BEGIN
                SELECT RAISE(ABORT, 'synthetic device day failure');
            END
            """.trimIndent(),
        )
        val sessions = reduceDeviceUsageSessions(window, emptyList())

        assertThrows(SQLiteException::class.java) { runBlocking { recordDeviceWindow(sessions) } }

        runBlocking {
            assertEquals(UsageStoreState(1, observation(start), null), store.readState())
            assertEquals(UsageHourTotals(emptyMap(), emptyList()), store.totals(date, nextDate))
        }
    }

    @Test
    fun migrationKeepsAppUsageAndFtsWithoutInventingDeviceState() {
        val name = "device-usage-migration-test.db"
        context.deleteDatabase(name)
        val startMillis = start.toEpochMilli()
        val epochDay = date.toEpochDay()
        try {
            migration.createDatabase(name, 5).use { old ->
                old.execSQL("INSERT INTO usage_window VALUES ($startMillis, ${end.toEpochMilli()}, 'Z')")
                old.execSQL("INSERT INTO usage_hour_coverage VALUES ($startMillis, $epochDay, 23, 0, 30000)")
                old.execSQL("INSERT INTO usage_app_hour VALUES ($startMillis, $epochDay, 23, 0, 'com.example.synthetic', 5000, 1)")
                old.execSQL("INSERT INTO usage_checkpoint VALUES (1, 2, ${end.toEpochMilli()}, 60000, 1, 'Z', 1)")
                old.execSQL(
                    """
                    INSERT INTO inbox_entry
                        (sourcePackage, profileId, sourceKey, generation, postedAtMillis, savedAtMillis, title, reason, ordinaryDisposition)
                    VALUES ('com.example.synthetic', 0, 'test', 1, 1000, 1000, 'Synthetic device migration', 'APP_MODE', 'BATCH')
                    """.trimIndent(),
                )
            }
            migration.runMigrationsAndValidate(name, 6, true).use { upgraded ->
                upgraded.query("SELECT foregroundMillis FROM usage_app_hour").use {
                    assertTrue(it.moveToFirst())
                    assertEquals(5000L, it.getLong(0))
                }
                upgraded.query("SELECT revision, screenInteractive FROM usage_checkpoint").use {
                    assertTrue(it.moveToFirst())
                    assertEquals(2L, it.getLong(0))
                    assertTrue(it.isNull(1))
                }
                upgraded.query("SELECT COUNT(*) FROM usage_device_day").use {
                    assertTrue(it.moveToFirst())
                    assertEquals(0, it.getInt(0))
                }
                upgraded.query("SELECT rowid FROM inbox_search WHERE inbox_search MATCH 'synthetic'").use {
                    assertTrue(it.moveToFirst())
                    assertEquals(1L, it.getLong(0))
                }
            }
        } finally {
            context.deleteDatabase(name)
        }
    }

    private suspend fun recordDeviceWindow(sessions: DeviceUsageSessions): UsageWriteResult =
        store.record(
            1,
            UsageCollectionResult(window, observation(end)),
            ForegroundSessions(
                listOf(ForegroundSpan("com.example.synthetic", window)),
                emptyList(),
                ForegroundCheckpoint(end, emptySet()),
            ),
            sessions,
        )

    private fun observation(time: Instant): UsageCollectionObservation =
        UsageCollectionObservation(time, Duration.between(start, time).toMillis(), 1, ZoneOffset.UTC, true)

    private fun seconds(value: Long): Duration = Duration.ofSeconds(value)
}
