package com.distractionmanager.manager.storage

import android.database.sqlite.SQLiteException
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.platform.app.InstrumentationRegistry
import com.distractionmanager.domain.capture.CountedNotificationKey
import com.distractionmanager.domain.capture.NotificationCountObservation
import com.distractionmanager.domain.capture.NotificationCountSource
import com.distractionmanager.domain.capture.NotificationEventCounter
import com.distractionmanager.domain.capture.ObservedNotificationCount
import com.distractionmanager.domain.capture.RemovalEvidence
import com.distractionmanager.domain.digest.DigestDismissalEvidence
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate

class NotificationCountStoreTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val database = Room.inMemoryDatabaseBuilder(context, ManagerDatabase::class.java).build()
    private val store = NotificationCountStore(database)
    private val source = NotificationCountSource("com.example.synthetic", 1)
    private val otherProfile = source.copy(profileId = 2)
    private val date = LocalDate.of(2026, 11, 11)
    private val nextDate = date.plusDays(1)

    @get:Rule
    val migration = MigrationTestHelper(instrumentation, ManagerDatabase::class.java)

    @After
    fun closeDatabase() {
        database.close()
    }

    @Test
    fun persistsScopedReducerCountsAndOnlyIndependentlyConfirmedHeldOutcomes() =
        runBlocking {
            val first =
                NotificationEventCounter("com.example.manager").reconnected(
                    listOf(alert(source, "a"), alert(source, "b"), alert(otherProfile, "a")),
                    date,
                    100,
                )
            val next = first.state.posted(alert(source, "c"), nextDate, 200)
            val correlated = DigestDismissalEvidence.Observed(RemovalEvidence.LISTENER_REMOVAL_MATCHED_REQUEST)
            val confirmed = DigestDismissalEvidence.ConfirmedAppRemoval
            val outcomes =
                listOf(
                    outcome(NotificationCountOutcome.LeftToAndroid),
                    outcome(NotificationCountOutcome.Removal(saved = true, evidence = correlated)),
                    outcome(NotificationCountOutcome.Removal(saved = false, evidence = confirmed)),
                    outcome(NotificationCountOutcome.Removal(saved = true, evidence = confirmed)),
                )

            assertEquals(NotificationCountWriteResult.APPLIED, store.record(0, first.increments + next.increments, outcomes))
            assertEquals(
                NotificationCountSnapshot(1, listOf(row(source, date, 2, 1, 1), row(otherProfile, date, 1), row(source, nextDate, 1))),
                store.snapshot(date, nextDate.plusDays(1)),
            )
            assertEquals(NotificationCountWriteResult.STALE, store.record(0, first.increments))
            assertEquals(listOf(row(source, date, 2, 1, 1), row(otherProfile, date, 1)), store.snapshot(date, nextDate).rows)
        }

    @Test
    fun invalidOutcomesRollBackAllChangesAndCompetingRevisionsApplyAtMostOnce() =
        runBlocking {
            val observed = listOf(ObservedNotificationCount(source, date, 1))
            val excessive = outcome(NotificationCountOutcome.LeftToAndroid, count = 2)
            val invalid = runCatching { store.record(0, observed, listOf(excessive)) }
            assertTrue(invalid.exceptionOrNull() is IllegalArgumentException)
            assertEquals(NotificationCountSnapshot(0, emptyList()), store.snapshot(date, nextDate))

            val first = async { store.record(0, observed) }
            val second = async { store.record(0, observed) }
            assertEquals(
                setOf(NotificationCountWriteResult.APPLIED, NotificationCountWriteResult.STALE),
                setOf(first.await(), second.await()),
            )
            assertEquals(NotificationCountSnapshot(1, listOf(row(source, date, 1))), store.snapshot(date, nextDate))
        }

    @Test
    fun checkpointWriteFailureRollsBackTheAggregateRows() =
        runBlocking {
            database.openHelper.writableDatabase.execSQL(
                """
                CREATE TRIGGER reject_notification_count_checkpoint BEFORE INSERT ON notification_count_checkpoint
                BEGIN SELECT RAISE(ABORT, 'synthetic rejection'); END
                """.trimIndent(),
            )
            val observed = listOf(ObservedNotificationCount(source, date, 1))
            val failed = runCatching { store.record(0, observed) }

            assertTrue(failed.exceptionOrNull() is SQLiteException)
            assertEquals(NotificationCountSnapshot(0, emptyList()), store.snapshot(date, nextDate))
        }

    @Test
    fun fullResetClearsDailyCountsAndRejectsThePreResetRevision() =
        runBlocking {
            val observed = listOf(ObservedNotificationCount(source, date, 1))
            store.record(0, observed)
            val prior = store.revision()

            SavedDataStore(database).delete()

            assertEquals(NotificationCountSnapshot(prior + 1, emptyList()), store.snapshot(date, nextDate))
            assertEquals(NotificationCountWriteResult.STALE, store.record(prior, observed))
            assertEquals(emptyList<DailyNotificationCountRecord>(), store.snapshot(date, nextDate).rows)
        }

    @Test
    fun migrationAddsEmptyCountTablesAndRetainsExistingInbox() {
        val name = "notification-count-migration-test.db"
        context.deleteDatabase(name)
        try {
            migration.createDatabase(name, 6).use { old ->
                old.execSQL(
                    """
                    INSERT INTO inbox_entry
                        (sourcePackage, profileId, sourceKey, generation, postedAtMillis, savedAtMillis, title, reason, ordinaryDisposition)
                    VALUES ('com.example.synthetic', 1, 'synthetic-key', 1, 1000, 1000, 'Synthetic alert', 'APP_MODE', 'BATCH')
                    """.trimIndent(),
                )
            }
            migration.runMigrationsAndValidate(name, 7, true).use { migrated ->
                migrated.query("SELECT title FROM inbox_entry").use { rows ->
                    assertTrue(rows.moveToFirst())
                    assertEquals("Synthetic alert", rows.getString(0))
                }
                for (table in listOf("notification_daily", "notification_count_checkpoint")) {
                    migrated.query("SELECT COUNT(*) FROM " + table).use { rows ->
                        assertTrue(rows.moveToFirst())
                        assertEquals(0L, rows.getLong(0))
                    }
                }
            }
        } finally {
            context.deleteDatabase(name)
        }
    }

    private fun alert(
        source: NotificationCountSource,
        key: String,
    ) = NotificationCountObservation(CountedNotificationKey(source, key))

    private fun outcome(
        outcome: NotificationCountOutcome,
        count: Int = 1,
    ) = NotificationCountOutcomeIncrement(source, date, count, outcome)

    private fun row(
        source: NotificationCountSource,
        date: LocalDate,
        observed: Long,
        left: Long = 0,
        confirmed: Long = 0,
    ) = DailyNotificationCountRecord(source.packageName, source.profileId, date.toEpochDay(), observed, left, confirmed)
}
