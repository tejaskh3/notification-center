package com.distractionmanager.manager.storage

import android.database.sqlite.SQLiteException
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.platform.app.InstrumentationRegistry
import com.distractionmanager.domain.usage.ForegroundCheckpoint
import com.distractionmanager.domain.usage.ForegroundSessions
import com.distractionmanager.domain.usage.ForegroundSpan
import com.distractionmanager.domain.usage.ObservedLaunch
import com.distractionmanager.domain.usage.UsageActivity
import com.distractionmanager.domain.usage.UsageCollectionObservation
import com.distractionmanager.domain.usage.UsageCollectionResult
import com.distractionmanager.domain.usage.UsageInterval
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

class UsageStoreTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val database = Room.inMemoryDatabaseBuilder(context, ManagerDatabase::class.java).build()
    private val store = UsageStore(database)
    private val packageName = "com.example.synthetic"
    private val start = Instant.parse("2026-11-01T05:00:00Z")
    private val zone = ZoneId.of("America/New_York")
    private val date = start.atZone(zone).toLocalDate()
    private val activity = UsageActivity(packageName, null)

    @get:Rule
    val migration = MigrationTestHelper(instrumentation, ManagerDatabase::class.java)

    @After
    fun closeDatabase() {
        database.close()
    }

    @Test
    fun adjacentWindowsShareAnHourWithoutCountingConcurrentRetry() =
        runBlocking {
            val middle = start.plusSeconds(15)
            val end = middle.plusSeconds(25)
            assertEquals(UsageWriteResult.APPLIED, baseline(0, start))
            val first = async { write(1, start, middle, active = true) }
            val retry = async { write(1, start, middle, active = true) }
            assertEquals(setOf(UsageWriteResult.APPLIED, UsageWriteResult.STALE), setOf(first.await(), retry.await()))
            assertEquals(ForegroundCheckpoint(middle, setOf(activity)), store.readState().foreground)

            assertEquals(UsageWriteResult.APPLIED, write(2, middle, end))
            val totals = store.totals(date, date)
            assertEquals(Duration.ofSeconds(40), totals.coverage.values.single())
            assertEquals(Duration.ofSeconds(15), totals.apps.single().foreground)
            assertEquals(1L, totals.apps.single().launches)
            assertEquals(totals, store.totals(date, date, zone))
            assertEquals(UsageHourTotals(emptyMap(), emptyList()), store.totals(date, date, ZoneOffset.UTC))
            assertEquals(listOf(packageName), store.observedPackages(date, date))
            assertTrue(store.observedPackages(date.minusDays(1), date.minusDays(1)).isEmpty())
            assertEquals(UsageStoreState(3, observation(end), ForegroundCheckpoint(end, emptySet())), store.readState())
        }

    @Test
    fun repeatedLocalHoursStaySeparateAndIdleCoverageHasNoApp() =
        runBlocking {
            val transition = start.plusSeconds(3600)
            val end = transition.plusSeconds(15)
            assertEquals(UsageWriteResult.APPLIED, baseline(0, start))
            assertEquals(UsageWriteResult.APPLIED, write(1, start, transition, active = true))
            assertEquals(UsageWriteResult.APPLIED, write(2, transition, end))
            val totals = store.totals(date, date)
            assertEquals(
                setOf(1),
                totals.coverage.keys
                    .map { it.hour }
                    .toSet(),
            )
            val coverageByOffset = totals.coverage.mapKeys { it.key.offset }
            assertEquals(
                mapOf(ZoneOffset.ofHours(-4) to Duration.ofHours(1), ZoneOffset.ofHours(-5) to Duration.ofSeconds(15)),
                coverageByOffset,
            )
            assertEquals(
                ZoneOffset.ofHours(-4),
                totals.apps
                    .single()
                    .hour.offset,
            )
        }

    @Test
    fun clockRollbackCannotOverwriteCoverageAndClearingStateInvalidatesPendingWrites() =
        runBlocking {
            val end = start.plusSeconds(20)
            assertEquals(UsageWriteResult.APPLIED, baseline(0, start))
            assertEquals(UsageWriteResult.APPLIED, write(1, start, end, active = true))
            val rolledBack = start.plusSeconds(10)
            assertEquals(UsageWriteResult.APPLIED, baseline(2, rolledBack))
            assertEquals(UsageWriteResult.OVERLAP, write(3, rolledBack, end.plusSeconds(10)))
            assertEquals(UsageStoreState(3, observation(rolledBack), null), store.readState())
            assertEquals(UsageWriteResult.APPLIED, store.record(3, UsageCollectionResult(null, null)))
            assertEquals(UsageWriteResult.STALE, baseline(3, end))
            assertEquals(UsageStoreState(4, null, null), store.readState())
            assertEquals(
                Duration.ofSeconds(20),
                store
                    .totals(date, date)
                    .coverage.values
                    .single(),
            )
        }

    @Test
    fun failedCheckpointWriteRollsBackWindow() {
        val end = start.plusSeconds(20)
        runBlocking { assertEquals(UsageWriteResult.APPLIED, baseline(0, start)) }
        database.openHelper.writableDatabase.execSQL(
            """
            CREATE TRIGGER fail_usage_checkpoint
            BEFORE UPDATE ON usage_checkpoint BEGIN
                SELECT RAISE(ABORT, 'synthetic checkpoint failure');
            END
            """.trimIndent(),
        )
        assertThrows(SQLiteException::class.java) { runBlocking { write(1, start, end, active = true) } }
        runBlocking {
            assertEquals(UsageStoreState(1, observation(start), null), store.readState())
            assertEquals(UsageHourTotals(emptyMap(), emptyList()), store.totals(date, date))
        }
    }

    @Test
    fun usageMigrationKeepsExistingInboxSearch() {
        val databaseName = "usage-migration-test.db"
        context.deleteDatabase(databaseName)
        migration.createDatabase(databaseName, 4).use { old ->
            old.execSQL(
                """
                INSERT INTO inbox_entry
                    (sourcePackage, profileId, sourceKey, generation, postedAtMillis, savedAtMillis, title, reason, ordinaryDisposition)
                VALUES ('com.example.synthetic', 0, 'test', 1, 1000, 1000, 'Synthetic migration', 'APP_MODE', 'BATCH')
                """.trimIndent(),
            )
        }
        migration.runMigrationsAndValidate(databaseName, 5, true).use { migrated ->
            migrated.query("SELECT rowid FROM inbox_search WHERE inbox_search MATCH 'synthetic'").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(1L, cursor.getLong(0))
            }
        }
        val migrated = Room.databaseBuilder(context, ManagerDatabase::class.java, databaseName).build()
        try {
            runBlocking {
                val durableStore = UsageStore(migrated)
                assertEquals(UsageWriteResult.APPLIED, durableStore.record(0, UsageCollectionResult(null, observation(start))))
            }
        } finally {
            migrated.close()
        }

        val reopened = Room.databaseBuilder(context, ManagerDatabase::class.java, databaseName).build()
        try {
            runBlocking {
                val durableStore = UsageStore(reopened)
                assertEquals(UsageStoreState(1, observation(start), null), durableStore.readState())
                assertTrue(durableStore.totals(date, date).coverage.isEmpty())
            }
        } finally {
            reopened.close()
            context.deleteDatabase(databaseName)
        }
    }

    private suspend fun baseline(
        revision: Long,
        at: Instant,
    ): UsageWriteResult = store.record(revision, UsageCollectionResult(null, observation(at)))

    private suspend fun write(
        revision: Long,
        from: Instant,
        to: Instant,
        active: Boolean = false,
    ): UsageWriteResult {
        val window = UsageInterval(from, to)
        return store.record(
            revision,
            UsageCollectionResult(window, observation(to)),
            ForegroundSessions(
                spans = if (active) listOf(ForegroundSpan(packageName, window)) else emptyList(),
                launches = if (active) listOf(ObservedLaunch(packageName, from)) else emptyList(),
                checkpoint = ForegroundCheckpoint(to, if (active) setOf(activity) else emptySet()),
            ),
        )
    }

    private fun observation(at: Instant): UsageCollectionObservation =
        UsageCollectionObservation(at, Duration.between(start, at).toMillis(), 1, zone, true)
}
