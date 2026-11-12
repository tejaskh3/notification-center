package com.distractionmanager.manager.storage

import android.database.SQLException
import android.database.sqlite.SQLiteDatabase
import androidx.room.testing.MigrationTestHelper
import androidx.test.platform.app.InstrumentationRegistry
import com.distractionmanager.domain.digest.DigestClockReading
import com.distractionmanager.domain.digest.DigestHoldKind
import com.distractionmanager.domain.digest.DigestOccurrence
import com.distractionmanager.domain.digest.DigestSlotAlias
import com.distractionmanager.domain.digest.DigestSlotSchedule
import com.distractionmanager.domain.digest.FocusHeldDigestPolicy
import com.distractionmanager.domain.digest.planDigestDispatch
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

class DigestClaimStoreTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val database = ManagerDatabase.inMemory(context)
    private val inbox = InboxStore(database)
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
            val candidate = claims.candidates(slot, nominal, 30).getValue(id)
            assertEquals(FocusSource("com.example.synthetic", 0), candidate.source)
            assertEquals(nominal.minusSeconds(1), candidate.item.savedAt)
            assertEquals(nominal.minusSeconds(1).plus(30, ChronoUnit.DAYS), candidate.item.expiresAt)
            val result = claims.claim(slot, setOf(id), nominal, 30)
            assertTrue(result is DigestClaimResult.Ready && result.itemCount == 1)
            assertEquals(
                DigestClaimResult.AlreadyResolved,
                claims.claim(slot.copy(aliases = setOf(coalesced)), setOf(id), nominal, 30),
            )

            val laterTime = nominal.plusSeconds(60)
            val later = DigestOccurrence(laterTime, setOf(first.copy(minuteOfDay = first.minuteOfDay + 1)))
            assertTrue(claims.candidates(later, laterTime, 30).isEmpty())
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
    fun reopenedLedgerDoesNotReplayTheSameLocalSlotAfterTravel() =
        runBlocking {
            val file = File.createTempFile("digest-travel-", ".db", context.noBackupFilesDir)
            val skew = Duration.ofSeconds(2)
            val initial = DigestClockReading(nominal, 60_000, 1)
            val utcSlot = DigestOccurrence(nominal, setOf(first))
            try {
                val original = ManagerDatabase.open(context, file)
                val id =
                    try {
                        DigestClockStore(original, skew).checkpoint(initial)
                        val item = save(1, target = original)
                        assertTrue(DigestClaimStore(original).claim(utcSlot, setOf(item), nominal, 30) is DigestClaimResult.Ready)
                        item
                    } finally {
                        original.close()
                    }
                val reopened = ManagerDatabase.open(context, file)
                try {
                    val zone = ZoneId.of("America/New_York")
                    val localSlot = date.atTime(9, 0).atZone(zone).toInstant()
                    val laterSlot = date.atTime(10, 0).atZone(zone).toInstant()
                    val traveled =
                        initial.copy(
                            wallTime = localSlot,
                            elapsedRealtimeMillis = initial.elapsedRealtimeMillis + Duration.between(nominal, localSlot).toMillis(),
                        )
                    val epoch = DigestClockStore(reopened, skew).checkpoint(traveled).epoch
                    assertEquals(1L, epoch.id)
                    val ledger = DigestClaimStore(reopened)
                    val plan =
                        planDigestDispatch(
                            DigestSlotSchedule(true, setOf(9 * 60, 10 * 60), emptySet()),
                            date..date,
                            zone,
                            localSlot,
                            epoch,
                            ledger.terminalAliases(date, date),
                        )
                    assertNull(plan.due)
                    assertEquals(
                        DigestClaimResult.AlreadyResolved,
                        ledger.claim(utcSlot.copy(nominalAt = localSlot), setOf(id), localSlot, 30),
                    )
                    val next = requireNotNull(plan.nextFuture)
                    assertEquals(laterSlot, next.nominalAt)
                    assertTrue(ledger.candidates(next, laterSlot, 30).isEmpty())
                    assertEquals(DigestClaimResult.Empty, ledger.claim(next, setOf(id), laterSlot, 30))
                    assertEquals(1, InboxStore(reopened).unreadCount(laterSlot))
                } finally {
                    reopened.close()
                }
            } finally {
                SQLiteDatabase.deleteDatabase(file)
            }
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

            assertEquals(setOf(eligible), claims.candidates(slot, nominal, 7).keys)
            val result = claims.claim(slot, setOf(eligible, read, handled, expired, exactCutoff, cleared), nominal, 7)

            assertTrue(result is DigestClaimResult.Ready && result.itemCount == 1)
        }

    @Test
    fun confirmationCannotBeInheritedByAnotherGeneration() =
        runBlocking {
            val confirmed = save(1)
            val unconfirmed = save(2, confirmed = false)
            assertEquals(setOf(confirmed), claims.candidates(slot, nominal, 30).keys)
            val result = claims.claim(slot, setOf(confirmed, unconfirmed), nominal, 30)
            assertTrue(result is DigestClaimResult.Ready && result.itemCount == 1)
            database.fixtureQuery("SELECT inboxId FROM digest_item_claim") { rows ->
                assertTrue(rows.step())
                assertEquals(confirmed, rows.getLong(0))
            }
        }

    @Test
    fun claimRequiresStoredOrdinaryBatchHoldKindEvenWithConfirmation() =
        runBlocking {
            val ordinary = save(1)
            val focus = save(2, holdKind = DigestHoldKind.FOCUS_HELD_ORDINARY_BATCH.name)
            val legacy = save(3, holdKind = null)
            val unknown = save(4, holdKind = "UNKNOWN")
            val mismatched = save(5, disposition = "MUTE")

            assertEquals(setOf(ordinary), claims.candidates(slot, nominal, 30).keys)
            val result = claims.claim(slot, setOf(ordinary, focus, legacy, unknown, mismatched), nominal, 30)

            assertTrue(result is DigestClaimResult.Ready && result.itemCount == 1)
            database.fixtureQuery("SELECT inboxId FROM digest_item_claim") { rows ->
                assertTrue(rows.step())
                assertEquals(ordinary, rows.getLong(0))
            }
        }

    @Test
    fun explicitFocusPolicyClaimsOnlyConfirmedRowsWithMatchingOrdinaryDispositions() =
        runBlocking {
            val focusClaims = DigestClaimStore(database, FocusHeldDigestPolicy.INCLUDE_ORDINARY_INSTANT_AND_BATCH)
            val instant = save(1, holdKind = DigestHoldKind.FOCUS_HELD_ORDINARY_INSTANT.name, disposition = "INSTANT")
            val batch = save(2, holdKind = DigestHoldKind.FOCUS_HELD_ORDINARY_BATCH.name)
            val unconfirmed = save(3, confirmed = false, holdKind = DigestHoldKind.FOCUS_HELD_ORDINARY_BATCH.name)
            val mismatched = save(4, holdKind = DigestHoldKind.FOCUS_HELD_ORDINARY_INSTANT.name, disposition = "MUTE")
            val inboxOnly = save(5, holdKind = DigestHoldKind.INBOX_ONLY.name, disposition = "STRANGERS")
            val readBeforeClaim = save(6, holdKind = DigestHoldKind.FOCUS_HELD_ORDINARY_BATCH.name)

            assertTrue(claims.candidates(slot, nominal, 30).isEmpty())
            val selected = focusClaims.candidates(slot, nominal, 30)
            assertEquals(setOf(instant, batch, readBeforeClaim), selected.keys)
            assertEquals(DigestHoldKind.FOCUS_HELD_ORDINARY_INSTANT, selected.getValue(instant).item.holdKind)
            assertEquals(DigestHoldKind.FOCUS_HELD_ORDINARY_BATCH, selected.getValue(batch).item.holdKind)
            inbox.markRead(readBeforeClaim, nominal)
            val result = focusClaims.claim(slot, selected.keys + setOf(unconfirmed, mismatched, inboxOnly), nominal, 30)
            assertTrue(result is DigestClaimResult.Ready && result.itemCount == 2)
            assertTrue(focusClaims.candidates(slot, nominal, 30).isEmpty())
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
            database.fixtureExec(
                """
                CREATE TRIGGER reject_item_claim BEFORE INSERT ON digest_item_claim
                BEGIN SELECT RAISE(ABORT, 'synthetic rejection'); END
                """.trimIndent(),
            )

            try {
                claims.claim(slot, setOf(id), nominal, 30)
                fail("Expected a synthetic SQLite failure")
            } catch (_: SQLException) {
                for (table in listOf("digest_attempt", "digest_alias_claim", "digest_item_claim")) {
                    database.fixtureQuery("SELECT COUNT(*) FROM $table") { cursor ->
                        assertTrue(cursor.step())
                        assertEquals(0, cursor.getInt(0))
                    }
                }
            }

            database.fixtureExec("DROP TRIGGER reject_item_claim")
            assertTrue(claims.claim(slot, setOf(id), nominal, 30) is DigestClaimResult.Ready)
        }

    private suspend fun save(
        generation: Long,
        at: Instant = nominal.minusSeconds(1),
        confirmed: Boolean = true,
        holdKind: String? = DigestHoldKind.ORDINARY_BATCH.name,
        disposition: String = "BATCH",
        target: ManagerDatabase = database,
    ): Long {
        val id =
            checkNotNull(
                InboxStore(target).save(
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
                        ordinaryDisposition = disposition,
                        digestHoldKind = holdKind,
                    ),
                ),
            )
        if (confirmed) {
            target.fixtureExec("INSERT INTO confirmed_inbox_removal (inboxId) VALUES (?)", id)
        }
        return id
    }
}
