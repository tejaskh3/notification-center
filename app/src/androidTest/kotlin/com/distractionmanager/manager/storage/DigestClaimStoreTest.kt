package com.distractionmanager.manager.storage

import android.database.sqlite.SQLiteException
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.platform.app.InstrumentationRegistry
import com.distractionmanager.domain.digest.DigestOccurrence
import com.distractionmanager.domain.digest.DigestSlotAlias
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.temporal.ChronoUnit

class DigestClaimStoreTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val database = Room.inMemoryDatabaseBuilder(context, ManagerDatabase::class.java).build()
    private val inbox = InboxStore(database.inboxDao())
    private val claims = DigestClaimStore(database)
    private val nominal = Instant.parse("2026-11-11T09:00:00Z")
    private val date = LocalDate.of(2026, 11, 11)
    private val first = DigestSlotAlias(date, 9 * 60)
    private val coalesced = DigestSlotAlias(date, 9 * 60 - 1)
    private val slot = DigestOccurrence(nominal, setOf(first, coalesced))

    @get:Rule
    val migration = MigrationTestHelper(instrumentation, ManagerDatabase::class.java)

    @After
    fun closeDatabase() {
        database.close()
    }

    @Test
    fun claimConsumesEachAliasAndEachItemOnce() =
        runBlocking {
            val id = save(1)
            val result = claims.claim(slot, setOf(id), nominal, 30)
            assertTrue(result is DigestClaimResult.Ready && result.itemCount == 1)
            assertEquals(
                DigestClaimResult.AlreadyResolved,
                claims.claim(slot.copy(aliases = setOf(coalesced)), setOf(id), nominal, 30),
            )

            val laterTime = nominal.plusSeconds(60)
            val later = DigestOccurrence(laterTime, setOf(first.copy(minuteOfDay = first.minuteOfDay + 1)))
            assertEquals(DigestClaimResult.Empty, claims.claim(later, setOf(id), laterTime, 30))
            assertEquals(DigestClaimResult.AlreadyResolved, claims.claim(later, setOf(id), laterTime, 30))
        }

    @Test
    fun concurrentClaimsProduceOneReadyResult() =
        runBlocking {
            val id = save(1)
            val left = async { claims.claim(slot, setOf(id), nominal, 30) }
            val right = async { claims.claim(slot, setOf(id), nominal, 30) }

            val results = listOf(left.await(), right.await())
            assertEquals(1, results.count { it is DigestClaimResult.Ready })
            assertEquals(1, results.count { it == DigestClaimResult.AlreadyResolved })
            inbox.clear(id)
            assertEquals(slot.aliases, claims.terminalAliases(date, date))
        }

    @Test
    fun claimRechecksCurrentInboxStateAndCutoffs() =
        runBlocking {
            val eligible = save(1)
            val read = save(2)
            val handled = save(3)
            val expired = save(4, nominal.minus(7, ChronoUnit.DAYS))
            val exactCutoff = save(5, nominal)
            val cleared = save(6)
            inbox.markRead(read, nominal)
            inbox.markHandled(handled, nominal)
            inbox.clear(cleared)

            val result = claims.claim(slot, setOf(eligible, read, handled, expired, exactCutoff, cleared), nominal, 7)

            assertTrue(result is DigestClaimResult.Ready && result.itemCount == 1)
        }

    @Test
    fun confirmationCannotBeInheritedByAnotherGeneration() =
        runBlocking {
            val confirmed = save(1)
            val unconfirmed = save(2, confirmed = false)
            val result = claims.claim(slot, setOf(confirmed, unconfirmed), nominal, 30)
            assertTrue(result is DigestClaimResult.Ready && result.itemCount == 1)
            database.openHelper.readableDatabase.query("SELECT inboxId FROM digest_item_claim").use { rows ->
                assertTrue(rows.moveToFirst())
                assertEquals(confirmed, rows.getLong(0))
            }
        }

    @Test
    fun migrationPreservesInboxAndDoesNotBackfillConfirmation() {
        val name = "confirmed-removal-migration-test.db"
        context.deleteDatabase(name)
        try {
            migration.createDatabase(name, 7).use { old ->
                old.execSQL(
                    """
                    INSERT INTO inbox_entry
                        (sourcePackage, profileId, sourceKey, generation, postedAtMillis, savedAtMillis, title, reason, ordinaryDisposition)
                    VALUES ('com.example.synthetic', 0, 'old-key', 1, 1000, 1000, 'Synthetic alert', 'APP_MODE', 'BATCH')
                    """.trimIndent(),
                )
            }
            migration.runMigrationsAndValidate(name, 8, true).use { migrated ->
                migrated.query("SELECT title FROM inbox_entry").use { rows ->
                    assertTrue(rows.moveToFirst())
                    assertEquals("Synthetic alert", rows.getString(0))
                }
                migrated.query("SELECT COUNT(*) FROM confirmed_inbox_removal").use { rows ->
                    assertTrue(rows.moveToFirst())
                    assertEquals(0, rows.getInt(0))
                }
            }
        } finally {
            context.deleteDatabase(name)
        }
    }

    @Test
    fun failedItemWriteRollsBackAttemptAndAllAliases() =
        runBlocking {
            val id = save(1)
            val sqlite = database.openHelper.writableDatabase
            sqlite.execSQL(
                """
                CREATE TRIGGER reject_item_claim BEFORE INSERT ON digest_item_claim
                BEGIN SELECT RAISE(ABORT, 'synthetic rejection'); END
                """.trimIndent(),
            )

            try {
                claims.claim(slot, setOf(id), nominal, 30)
                fail("Expected a synthetic SQLite failure")
            } catch (_: SQLiteException) {
                for (table in listOf("digest_attempt", "digest_alias_claim", "digest_item_claim")) {
                    sqlite.query("SELECT COUNT(*) FROM $table").use { cursor ->
                        assertTrue(cursor.moveToFirst())
                        assertEquals(0, cursor.getInt(0))
                    }
                }
            }

            sqlite.execSQL("DROP TRIGGER reject_item_claim")
            assertTrue(claims.claim(slot, setOf(id), nominal, 30) is DigestClaimResult.Ready)
        }

    private suspend fun save(
        generation: Long,
        at: Instant = nominal.minusSeconds(1),
        confirmed: Boolean = true,
    ): Long {
        val id =
            checkNotNull(
                inbox.save(
                    InboxEntry(
                        sourcePackage = "com.example.synthetic",
                        profileId = 0,
                        sourceKey = "test",
                        generation = generation,
                        postedAtMillis = at.toEpochMilli(),
                        savedAtMillis = at.toEpochMilli(),
                        title = "Synthetic alert",
                        preview = null,
                        reason = "APP_MODE",
                        ordinaryDisposition = "BATCH",
                    ),
                ),
            )
        if (confirmed) {
            database.openHelper.writableDatabase.execSQL("INSERT INTO confirmed_inbox_removal (inboxId) VALUES (?)", arrayOf(id))
        }
        return id
    }
}
