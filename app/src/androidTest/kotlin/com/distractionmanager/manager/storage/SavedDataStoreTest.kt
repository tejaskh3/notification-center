package com.distractionmanager.manager.storage

import android.database.sqlite.SQLiteException
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.distractionmanager.domain.digest.DigestClockReading
import com.distractionmanager.domain.digest.DigestOccurrence
import com.distractionmanager.domain.digest.DigestSlotAlias
import com.distractionmanager.domain.usage.UsageCollectionObservation
import com.distractionmanager.domain.usage.UsageCollectionResult
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset

class SavedDataStoreTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val database = Room.inMemoryDatabaseBuilder(context, ManagerDatabase::class.java).build()
    private val inbox = InboxStore(database.inboxDao())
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
            database.openHelper.writableDatabase.execSQL("INSERT INTO confirmed_inbox_removal (inboxId) VALUES (?)", arrayOf(active))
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
            database.openHelper.readableDatabase.query("SELECT COUNT(*) FROM confirmed_inbox_removal").use { rows ->
                assertTrue(rows.moveToFirst())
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
            database.openHelper.writableDatabase.execSQL(
                """
                CREATE TRIGGER reject_reset_checkpoint BEFORE INSERT ON usage_checkpoint
                BEGIN SELECT RAISE(ABORT, 'synthetic rejection'); END
                """.trimIndent(),
            )

            try {
                savedData.delete()
                throw AssertionError("Expected a synthetic SQLite failure")
            } catch (_: SQLiteException) {
                assertEquals(listOf(active), inbox.search("synthetic", history = false, now).map(InboxEntry::id))
                assertEquals(slot.aliases, claims.terminalAliases(date, date))
                assertEquals(0L, usage.readState().revision)
            }
        }

    private suspend fun saveInboxEntry(generation: Long): Long =
        checkNotNull(
            inbox.save(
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
                ),
            ),
        )
}
