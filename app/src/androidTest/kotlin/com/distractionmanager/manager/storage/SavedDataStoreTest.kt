package com.distractionmanager.manager.storage

import android.database.SQLException
import android.database.sqlite.SQLiteDatabase
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import androidx.test.platform.app.InstrumentationRegistry
import com.distractionmanager.domain.digest.DigestClockReading
import com.distractionmanager.domain.digest.DigestHoldKind
import com.distractionmanager.domain.digest.DigestOccurrence
import com.distractionmanager.domain.digest.DigestSlotAlias
import com.distractionmanager.domain.usage.UsageCollectionObservation
import com.distractionmanager.domain.usage.UsageCollectionResult
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset

class SavedDataStoreTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val database = ManagerDatabase.inMemory(context)
    private val inbox = InboxStore(database)
    private val usage = UsageStore(database)
    private val claims = DigestClaimStore(database)
    private val savedData = SavedDataStore(database)
    private val now = Instant.parse("2026-11-11T09:00:00Z")
    private val date = now.atZone(ZoneOffset.UTC).toLocalDate()
    private val usageBaseline = UsageCollectionResult(null, UsageCollectionObservation(now, 50_000, 1, ZoneOffset.UTC, true))

    @After
    fun closeDatabase() {
        database.close()
    }

    @Test
    fun deletesRowsAndSearchAndRejectsCollectorsFromBeforeDeletion() =
        runBlocking {
            val active = saveInboxEntry(1)
            val history = saveInboxEntry(2)
            inbox.markHandled(history, now)
            database.fixtureExec("INSERT INTO confirmed_inbox_removal (inboxId) VALUES (?)", active)
            val slot = DigestOccurrence(now, setOf(DigestSlotAlias(date, 9 * 60)))
            assertTrue(claims.claim(slot, setOf(active), now, 30) is DigestClaimResult.Ready)
            assertEquals(listOf(active), inbox.search("synthetic", history = false, now).map(InboxEntry::id))
            assertEquals(listOf(history), inbox.search("synthetic", history = true, now).map(InboxEntry::id))

            assertEquals(UsageWriteResult.APPLIED, usage.record(0, usageBaseline))
            val revision = usage.readState().revision
            val dao = database.usageDao()
            val start = now.minusSeconds(60).toEpochMilli()
            val day = date.toEpochDay()
            dao.insertWindow(UsageWindowRecord(start, now.toEpochMilli(), "Z"))
            dao.insertCoverage(listOf(UsageHourCoverageRecord(start, day, 8, 0, 60_000)))
            dao.insertAppHours(listOf(UsageAppHourRecord(start, day, 8, 0, "com.example.synthetic", 60_000, 1)))
            dao.insertCheckpointActivities(listOf(UsageCheckpointActivityRecord(packageName = "com.example.synthetic", className = "")))
            dao.insertDeviceDays(listOf(UsageDeviceDayRecord(start, day, 60_000, 60_000, 45_000, 1)))
            dao.upsertCheckpoint(requireNotNull(dao.checkpoint()).copy(screenInteractive = true))
            assertEquals(1, usage.totals(date, date).apps.size)
            assertEquals(1, dao.deviceDayTotals(day, day).size)
            val focusClock = DigestClockStore(database, Duration.ofSeconds(2))
            focusClock.recordFocusEdit(DigestClockReading(now, 50_000, 1), "synthetic focus rules")
            assertEquals("synthetic focus rules", database.digestClockDao().latestRevision()?.snapshot)

            savedData.delete()

            assertTrue(inbox.active(now).isEmpty())
            assertTrue(inbox.history(now).isEmpty())
            assertTrue(inbox.search("synthetic", history = false, now).isEmpty())
            assertTrue(inbox.search("synthetic", history = true, now).isEmpty())
            assertTrue(claims.terminalAliases(date, date).isEmpty())
            database.fixtureQuery("SELECT COUNT(*) FROM confirmed_inbox_removal") { rows ->
                assertTrue(rows.step())
                assertEquals(0, rows.getInt(0))
            }
            assertNull(database.digestClockDao().checkpoint())
            assertNull(database.digestClockDao().latestRevision())
            assertEquals(UsageHourTotals(emptyMap(), emptyList()), usage.totals(date, date))
            assertTrue(dao.checkpointActivities().isEmpty())
            assertTrue(dao.deviceDayTotals(day, day).isEmpty())
            assertNull(dao.checkpoint()?.screenInteractive)
            val cleared = usage.readState()
            assertEquals(revision + 1, cleared.revision)
            assertNull(cleared.observation)
            assertNull(cleared.foreground)
            assertEquals(UsageWriteResult.STALE, usage.record(revision, usageBaseline))
            assertEquals(UsageWriteResult.APPLIED, usage.record(cleared.revision, usageBaseline))
        }

    @Test
    fun resetRemovesDeletedTextFromDatabaseAndWal() =
        runBlocking {
            val file = File.createTempFile("saved-data-reset-", ".db", context.noBackupFilesDir)
            val wal = File(file.path + "-wal")
            val mainMarker = "synthetic-reset-main-4ebfb1a1"
            val walMarker = "synthetic-reset-wal-e23cc946"
            val disk = ManagerDatabase.open(context, file)
            try {
                val inbox = InboxStore(disk)
                val first = requireNotNull(inbox.save(resetFixture(1).copy(title = mainMarker)))
                disk.fixtureExec("PRAGMA wal_checkpoint(TRUNCATE)")
                assertTrue(file.containsMarker(mainMarker))
                inbox.clear(first)

                inbox.save(resetFixture(2).copy(title = walMarker))
                assertTrue(wal.containsMarker(walMarker))

                SavedDataStore(disk).delete()

                assertFalse("Deleted title remains in the main database", file.containsMarker(mainMarker))
                assertFalse("Reset title remains in the main database", file.containsMarker(walMarker))
                assertEquals(0L, wal.length())
                assertTrue(inbox.search("synthetic", history = false, now).isEmpty())
                disk.fixtureQuery("SELECT count(*) FROM inbox_search_idx") {
                    assertTrue(it.step())
                    assertEquals(0, it.getInt(0))
                }
            } finally {
                disk.close()
                SQLiteDatabase.deleteDatabase(file)
            }
        }

    @Test
    fun incompleteWalCleanupCanBeRetriedAfterReaderCloses() {
        val file = File.createTempFile("saved-data-retry-", ".db", context.noBackupFilesDir)
        val disk = ManagerDatabase.open(context, file)
        try {
            runBlocking {
                InboxStore(disk).save(resetFixture(1))
                disk.fixtureExec("PRAGMA busy_timeout = 0")
            }
            BundledSQLiteDriver().open(file.path).use { reader ->
                reader.execSQL("BEGIN")
                reader.prepare("SELECT count(*) FROM inbox_entry").use {
                    assertTrue(it.step())
                    assertEquals(1, it.getInt(0))
                }
                val failure =
                    assertThrows(SQLException::class.java) {
                        runBlocking { SavedDataStore(disk).delete() }
                    }
                assertEquals("Could not truncate the WAL after clearing saved data", failure.message)
                reader.execSQL("ROLLBACK")
            }
            runBlocking {
                assertTrue(InboxStore(disk).active(now).isEmpty())
                SavedDataStore(disk).delete()
            }
            assertEquals(0L, File(file.path + "-wal").length())
        } finally {
            disk.close()
            SQLiteDatabase.deleteDatabase(file)
        }
    }

    @Test
    fun emptyDeleteAlsoInvalidatesTheInitialRevision() =
        runBlocking {
            assertEquals(0L, usage.readState().revision)
            savedData.delete()
            assertEquals(1L, usage.readState().revision)
            assertEquals(UsageWriteResult.STALE, usage.record(0, usageBaseline))
        }

    @Test
    fun checkpointFailureRollsBackInboxAndDigestDeletes() =
        runBlocking {
            val active = saveInboxEntry(1)
            val slot = DigestOccurrence(now, setOf(DigestSlotAlias(date, 9 * 60)))
            claims.claim(slot, setOf(active), now, 30)
            database.fixtureExec(
                """
                CREATE TRIGGER reject_reset_checkpoint BEFORE INSERT ON usage_checkpoint
                BEGIN SELECT RAISE(ABORT, 'synthetic rejection'); END
                """.trimIndent(),
            )

            try {
                savedData.delete()
                throw AssertionError("Expected a synthetic SQLite failure")
            } catch (_: SQLException) {
                assertEquals(listOf(active), inbox.search("synthetic", history = false, now).map(InboxEntry::id))
                assertEquals(slot.aliases, claims.terminalAliases(date, date))
                assertEquals(0L, usage.readState().revision)
            }
        }

    private suspend fun saveInboxEntry(generation: Long): Long = checkNotNull(inbox.save(resetFixture(generation)))

    private fun resetFixture(generation: Long) =
        InboxEntry(
            sourcePackage = "com.example.synthetic",
            profileId = 0,
            sourceKey = "reset-fixture",
            generation = generation,
            postedAtMillis = now.minusSeconds(1).toEpochMilli(),
            savedAtMillis = now.minusSeconds(1).toEpochMilli(),
            title = "Synthetic reset fixture",
            preview = null,
            reason = "APP_MODE",
            ordinaryDisposition = "BATCH",
            digestHoldKind = DigestHoldKind.ORDINARY_BATCH.name,
        )

    private fun File.containsMarker(marker: String): Boolean = isFile && readBytes().toString(Charsets.ISO_8859_1).contains(marker)
}
