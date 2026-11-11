package com.distractionmanager.manager.storage

import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.distractionmanager.domain.digest.DigestClockReading
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.time.Duration
import java.time.Instant
import java.util.UUID

class DigestClockStoreTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val firstReading = DigestClockReading(Instant.parse("2026-11-11T09:00:00Z"), 100_000, 7)
    private val skew = Duration.ofSeconds(2)

    @Test
    fun checkpointAndRevisionSurviveClosingAndReopeningTheDatabase() =
        runBlocking {
            val file = File(context.noBackupFilesDir, "clock-test-${UUID.randomUUID()}.db")
            try {
                withDatabase(open(file)) { database ->
                    val store = DigestClockStore(database, skew)
                    store.recordFocusEdit(firstReading, "work schedule")
                    assertEquals(1L, store.checkpoint(firstReading).epoch.id)
                }

                withDatabase(open(file)) { database ->
                    val store = DigestClockStore(database, skew)
                    val nextReading = firstReading.copy(wallTime = firstReading.wallTime.plusSeconds(1), elapsedRealtimeMillis = 101_000)
                    val revision = store.revisionAtCutoff(nextReading, firstReading.wallTime, plannedClockEpochId = 1)

                    assertEquals("work schedule", revision?.snapshot)
                    assertEquals(1L, store.checkpoint(nextReading).epoch.id)
                }
            } finally {
                SQLiteDatabase.deleteDatabase(file)
            }
        }

    @Test
    fun rollbackCarriesActiveRevisionForwardButRejectsTheOldCutoff() =
        runBlocking {
            withDatabase(Room.inMemoryDatabaseBuilder(context, ManagerDatabase::class.java).build()) { database ->
                val store = DigestClockStore(database, skew)
                store.recordFocusEdit(firstReading, "work schedule")
                val rollback = firstReading.copy(wallTime = firstReading.wallTime.minusSeconds(60), elapsedRealtimeMillis = 101_000)

                assertNull(store.revisionAtCutoff(rollback, firstReading.wallTime, plannedClockEpochId = 1))
                val epoch = store.checkpoint(rollback).epoch
                assertEquals(2L, epoch.id)
                assertEquals("work schedule", database.digestClockDao().latestRevision()?.snapshot)
            }
        }

    @Test
    fun rejectedBaselineRollsBackTheCheckpointAndRevisionTogether() =
        runBlocking {
            withDatabase(Room.inMemoryDatabaseBuilder(context, ManagerDatabase::class.java).build()) { database ->
                val store = DigestClockStore(database, skew)
                store.recordFocusEdit(firstReading, "work schedule")
                val before = database.digestClockDao().checkpoint()
                val latest = database.digestClockDao().latestRevision()
                database.openHelper.writableDatabase.execSQL(
                    """
                    CREATE TRIGGER reject_new_epoch BEFORE INSERT ON focus_revision
                    WHEN NEW.clockEpochId = 2 BEGIN
                        SELECT RAISE(ABORT, 'synthetic rejection');
                    END
                    """.trimIndent(),
                )

                val reboot =
                    firstReading.copy(
                        wallTime = firstReading.wallTime.plusSeconds(60),
                        elapsedRealtimeMillis = 1_000,
                        bootCount = 8,
                    )
                try {
                    store.checkpoint(reboot)
                    fail("Expected the synthetic baseline rejection")
                } catch (_: SQLiteException) {
                    assertEquals(before, database.digestClockDao().checkpoint())
                    assertEquals(latest, database.digestClockDao().latestRevision())
                }
            }
        }

    private suspend fun withDatabase(
        database: ManagerDatabase,
        block: suspend (ManagerDatabase) -> Unit,
    ) {
        try {
            block(database)
        } finally {
            database.close()
        }
    }

    private fun open(file: File): ManagerDatabase = Room.databaseBuilder(context, ManagerDatabase::class.java, file.path).build()
}
