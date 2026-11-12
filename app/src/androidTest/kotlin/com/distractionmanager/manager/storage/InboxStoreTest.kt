package com.distractionmanager.manager.storage

import android.database.SQLException
import android.database.sqlite.SQLiteDatabase
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import androidx.test.platform.app.InstrumentationRegistry
import com.distractionmanager.domain.capture.AllowKind
import com.distractionmanager.domain.capture.ChatContext
import com.distractionmanager.domain.capture.ChatGroupKey
import com.distractionmanager.domain.capture.ChatSource
import com.distractionmanager.domain.capture.DeliveryMode
import com.distractionmanager.domain.capture.GroupBatchException
import com.distractionmanager.domain.capture.GroupBatchMatch
import com.distractionmanager.domain.capture.NewestChatPreview
import com.distractionmanager.domain.capture.SenderIdScope
import com.distractionmanager.domain.capture.VerifiedChatEvidence
import com.distractionmanager.domain.capture.VerifiedSenderId
import com.distractionmanager.domain.capture.matchVerifiedChatRules
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.Instant
import java.time.temporal.ChronoUnit

class InboxStoreTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val database = ManagerDatabase.inMemory(context)
    private val store = InboxStore(database)
    private val now = Instant.parse("2026-11-11T09:00:00Z")
    private val sample =
        InboxEntry(
            sourcePackage = "com.example.synthetic",
            profileId = 0,
            sourceKey = "test-key",
            generation = 1,
            postedAtMillis = now.toEpochMilli(),
            savedAtMillis = now.toEpochMilli(),
            title = "Synthetic notification",
            preview = null,
            reason = "APP_MODE",
            ordinaryDisposition = "BATCH",
        )

    @After
    fun closeDatabase() {
        database.close()
    }

    @Test
    fun generationIdentityStaysExactAcrossSavesAndDeletion() =
        runBlocking {
            val sameGeneration = List(2) { async { store.save(sample) } }.awaitAll()
            val id = sameGeneration.filterNotNull().single()
            assertNull(store.save(sample.copy(title = "Different title")))
            checkNotNull(store.save(sample.copy(generation = 2)))
            checkNotNull(store.save(sample.copy(profileId = 1)))
            checkNotNull(store.save(sample.copy(sourcePackage = "com.example.other")))
            assertEquals(4, store.active(now).size)

            store.clear(id)
            checkNotNull(store.save(sample))
            SavedDataStore(database).delete()
            for (table in listOf("inbox_scope", "inbox_generation")) {
                database.fixtureQuery("SELECT COUNT(*) FROM $table") { rows ->
                    assertTrue(rows.step())
                    assertEquals(0, rows.getInt(0))
                }
            }
            assertTrue(store.save(sample) != null)
        }

    @Test
    fun verifiedSenderRoundTripsWithoutIndexingRawIdentity() =
        runBlocking {
            val stableId = InboxVerifiedSender.from(VerifiedSenderId.StableId("syntheticidentifier", SenderIdScope.GROUP))
            val phoneId = InboxVerifiedSender.from(VerifiedSenderId.ConfirmedPhone("+12025550101", SenderIdScope.DIRECT))
            val stableRow = checkNotNull(store.save(sample.copy(senderLabel = "Sender name", verifiedSender = stableId)))
            val phoneRow =
                checkNotNull(store.save(sample.copy(sourceKey = "phone", senderLabel = "Sender name", verifiedSender = phoneId)))

            assertEquals(stableId, store.activeEntry(stableRow, now)?.verifiedSender)
            assertEquals(phoneId, store.activeEntry(phoneRow, now)?.verifiedSender)
            assertEquals(setOf(stableRow, phoneRow), store.search("sender name", history = false, now).map(InboxEntry::id).toSet())
            assertTrue(store.search("syntheticidentifier", history = false, now).isEmpty())
            assertTrue(store.search("12025550101", history = false, now).isEmpty())

            store.markHandled(phoneRow, now)
            assertEquals(phoneId, store.history(now).single().verifiedSender)
        }

    @Test
    fun clearingConfirmedGreetingRowsKeepsUnlistedAndOutOfScopeEntries() =
        runBlocking {
            val group = ChatGroupKey(ChatSource(sample.sourcePackage, sample.profileId.toLong()), "fixturegroup")

            suspend fun saveGreeting(
                key: String,
                greetingGroup: ChatGroupKey? = group,
            ): Long =
                checkNotNull(
                    store.save(
                        sample.copy(
                            sourceKey = key,
                            sourcePackage = greetingGroup?.source?.packageName ?: sample.sourcePackage,
                            profileId = greetingGroup?.source?.profileId?.toInt() ?: sample.profileId,
                            preview = "Good morning",
                        ),
                        greetingGroup,
                    ),
                )

            val selected = (1..INBOX_PAGE_SIZE + 1).map { saveGreeting("selected-$it") }
            val moved = saveGreeting("handled after confirmation")
            val otherGroup = saveGreeting("other group", group.copy(stableConversationId = "other"))
            val otherProfile = saveGreeting("other profile", group.copy(source = group.source.copy(profileId = 10)))
            val otherApp = saveGreeting("other app", group.copy(source = group.source.copy(packageName = "com.example.other")))
            val ordinary = saveGreeting("ordinary row", greetingGroup = null)
            val later = saveGreeting("arrived after confirmation")
            store.markHandled(moved, now)

            assertEquals(group.stableConversationId, store.activeEntry(later, now)?.greetingConversationId)
            assertTrue(store.search("fixturegroup", history = false, now).isEmpty())
            store.clearGreetings(selected + listOf(moved, otherGroup, otherProfile, otherApp, ordinary), group, history = false)
            val remaining = setOf(otherGroup, otherProfile, otherApp, ordinary, later)
            assertEquals(remaining, store.active(now).map(InboxEntry::id).toSet())
            assertEquals(remaining, store.search("good morning", history = false, now).map(InboxEntry::id).toSet())
            assertEquals(moved, store.history(now).single().id)
            store.clearGreetings(listOf(moved, later), group, history = true)
            assertTrue(store.history(now).isEmpty())
            assertEquals(remaining, store.active(now).map(InboxEntry::id).toSet())
        }

    @Test
    fun savingAGreetingRejectsIdentityFromAnotherSource() =
        runBlocking {
            val group = ChatGroupKey(ChatSource(sample.sourcePackage, sample.profileId + 1L), "fixturegroup")
            val failure = runCatching { store.save(sample, group) }.exceptionOrNull()
            assertTrue(failure is IllegalArgumentException)
            assertTrue(store.active(now).isEmpty())
        }

    @Test
    fun storesARegularVerifiedGroupWithoutClassifyingItAsAGreeting() =
        runBlocking {
            val group = ChatGroupKey(ChatSource(sample.sourcePackage, sample.profileId.toLong()), "regularfixturegroup")
            val entry = sample.copy(title = "Synthetic group title")
            val id = checkNotNull(store.save(entry, verifiedGroup = group))
            val saved = checkNotNull(store.activeEntry(id, now))
            assertEquals(group, saved.verifiedGroup())
            assertNull(saved.greetingConversationId)
            assertTrue(store.search("regularfixturegroup", history = false, now).isEmpty())
            assertEquals(id, store.search("synthetic group", history = false, now).single().id)

            val greeting = sample.copy(sourceKey = "greeting")
            val otherGroup = group.copy(stableConversationId = "another group")
            val failure = runCatching { store.save(greeting, greetingGroup = otherGroup, verifiedGroup = group) }.exceptionOrNull()
            assertTrue(failure is IllegalArgumentException)
            val greetingId = checkNotNull(store.save(greeting, greetingGroup = group))
            val savedGreeting = checkNotNull(store.activeEntry(greetingId, now))
            assertEquals(group, savedGreeting.verifiedGroup())
            assertEquals(group, savedGreeting.copy(verifiedConversationId = null).verifiedGroup())
        }

    @Test
    fun vipRulesRequireAnActiveVerifiedObservationAndKeepStableScopedIdentity() =
        runBlocking {
            val vip = VipRuleStore(database, store)
            val sender = VerifiedSenderId.StableId("fixture-alex", SenderIdScope.DIRECT)
            val verified = sample.copy(senderLabel = "Alex", verifiedSender = InboxVerifiedSender.from(sender))

            suspend fun save(entry: InboxEntry): Long = checkNotNull(store.save(entry))

            val original = save(verified)
            val renamed = save(verified.copy(sourceKey = "renamed", senderLabel = "New name"))
            val work = save(verified.copy(profileId = 10))
            val namesake = save(verified.copy(sourceKey = "namesake", verifiedSender = null))
            val expired = save(verified.copy(sourceKey = "expired", savedAtMillis = now.minus(31, ChronoUnit.DAYS).toEpochMilli()))
            val handled = save(verified.copy(sourceKey = "handled"))
            store.markHandled(handled, now)

            assertFalse(vip.allowFromActiveEntry(namesake, now))
            assertFalse(vip.allowFromActiveEntry(expired, now))
            assertFalse(vip.allowFromActiveEntry(handled, now))
            assertTrue(vip.rules(sample.sourcePackage, 0).isEmpty())
            assertTrue(vip.allowFromActiveEntry(original, now))
            assertTrue(vip.allowFromActiveEntry(renamed, now))
            assertTrue(vip.allowFromActiveEntry(work, now))

            val personal = vip.rules(sample.sourcePackage, 0).single()
            val workRule = vip.rules(sample.sourcePackage, 10).single()
            assertEquals(sender, personal.captureRule().sender)
            assertEquals(AllowKind.VERIFIED_VIP, personal.captureRule().allow.kind)
            assertEquals(10L, workRule.captureRule().source.profileId)
            assertTrue(personal.id != workRule.id)
            store.clear(original)
            assertEquals(personal.id, vip.rules(sample.sourcePackage, 0).single().id)
            vip.remove(personal.id, sample.sourcePackage, 10)
            assertEquals(personal.id, vip.rules(sample.sourcePackage, 0).single().id)
            vip.remove(personal.id, sample.sourcePackage, 0)
            assertTrue(vip.rules(sample.sourcePackage, 0).isEmpty())

            SavedDataStore(database).delete()
            assertTrue(vip.rules(sample.sourcePackage, 10).isEmpty())
        }

    @Test
    fun groupRuleUsesObservedConversationAcrossRenamesAndKeepsBatchExceptionsScoped() =
        runBlocking {
            val rules = GroupRuleStore(database, store)
            val group = ChatGroupKey(ChatSource(sample.sourcePackage, sample.profileId.toLong()), "group-fixture")
            val workGroup = group.copy(source = group.source.copy(profileId = 10))
            val regular = checkNotNull(store.save(sample.copy(sourceKey = "unverified")))
            val expired =
                checkNotNull(
                    store.save(
                        sample.copy(sourceKey = "expired", savedAtMillis = now.minus(31, ChronoUnit.DAYS).toEpochMilli()),
                        verifiedGroup = group,
                    ),
                )
            val original = checkNotNull(store.save(sample, verifiedGroup = group))
            val renamed = checkNotNull(store.save(sample.copy(sourceKey = "renamed", title = "Renamed"), verifiedGroup = group))
            val work = checkNotNull(store.save(sample.copy(profileId = 10), verifiedGroup = workGroup))
            val exceptions = GroupBatchException.entries.toSet()

            assertNull(rules.saveFromActiveEntry(regular, now, DeliveryMode.BATCH))
            assertNull(rules.saveFromActiveEntry(expired, now, DeliveryMode.BATCH))
            val id = checkNotNull(rules.saveFromActiveEntry(original, now, DeliveryMode.BATCH, exceptions))
            val batch = rules.rules(sample.sourcePackage, 0).single().captureRule()
            assertEquals(group, batch.group)
            assertEquals(exceptions, batch.enabledBatchExceptions)

            val evidence =
                VerifiedChatEvidence(
                    source = group.source,
                    context = ChatContext.Group(group.stableConversationId),
                    newestPreview = NewestChatPreview.Text("Fixture mention"),
                    hasVerifiedMention = true,
                )
            assertEquals(
                GroupBatchMatch.VERIFIED_MENTION,
                matchVerifiedChatRules(evidence, emptyList(), listOf(batch), null).chat?.groupBatchMatch,
            )
            assertNull(matchVerifiedChatRules(evidence.copy(source = workGroup.source), emptyList(), listOf(batch), null).chat)

            assertEquals(id, rules.saveFromActiveEntry(renamed, now, DeliveryMode.MUTE, exceptions))
            val muted = rules.rules(sample.sourcePackage, 0).single().captureRule()
            assertEquals(DeliveryMode.MUTE, muted.mode.mode)
            assertTrue(muted.enabledBatchExceptions.isEmpty())
            assertNull(matchVerifiedChatRules(evidence, emptyList(), listOf(muted), null).chat?.groupBatchMatch)

            store.markHandled(renamed, now)
            assertNull(rules.saveFromActiveEntry(renamed, now, DeliveryMode.INSTANT))
            val workId = checkNotNull(rules.saveFromActiveEntry(work, now, DeliveryMode.INSTANT))
            assertTrue(id != workId)
            assertEquals(
                workGroup,
                rules
                    .rules(sample.sourcePackage, 10)
                    .single()
                    .captureRule()
                    .group,
            )
            rules.remove(id, sample.sourcePackage, 10)
            assertEquals(id, rules.rules(sample.sourcePackage, 0).single().id)
            rules.remove(id, sample.sourcePackage, 0)
            assertTrue(rules.rules(sample.sourcePackage, 0).isEmpty())

            SavedDataStore(database).delete()
            assertTrue(rules.rules(sample.sourcePackage, 10).isEmpty())
        }

    @Test
    fun retainedExportCountIncludesActiveAndHandledRowsWithinTheSameCutoff() =
        runBlocking {
            store.save(sample)
            val handled = checkNotNull(store.save(sample.copy(sourceKey = "handled")))
            store.markHandled(handled, now)
            val cutoff = now.minus(7, ChronoUnit.DAYS).toEpochMilli()
            store.save(sample.copy(sourceKey = "boundary", savedAtMillis = cutoff))
            store.save(sample.copy(sourceKey = "within-retention", savedAtMillis = cutoff + 1))

            assertEquals(3, store.retainedCount(now, retentionDays = 7))
            assertEquals(store.retainedCount(now, retentionDays = 7), store.exportMetadata(now, retentionDays = 7).size)
        }

    @Test
    fun clearAppScopesByPackageProfileAndCurrentSection() =
        runBlocking {
            val target = checkNotNull(store.save(sample))
            val moved = checkNotNull(store.save(sample.copy(sourceKey = "moved")))
            val otherProfile = checkNotNull(store.save(sample.copy(profileId = 12)))
            val otherPackage = checkNotNull(store.save(sample.copy(sourcePackage = "com.example.other")))
            val historyOtherProfile = checkNotNull(store.save(sample.copy(profileId = 12, sourceKey = "handled")))
            store.markHandled(moved, now)
            store.markHandled(historyOtherProfile, now)

            store.clearApp(sample.sourcePackage, sample.profileId, history = false)

            assertEquals(setOf(otherProfile, otherPackage), store.active(now).map(InboxEntry::id).toSet())
            assertEquals(setOf(moved, historyOtherProfile), store.history(now).map(InboxEntry::id).toSet())
            assertEquals(setOf(otherProfile, otherPackage), store.search("synthetic", history = false, now).map(InboxEntry::id).toSet())
            assertNull(store.activeEntry(target, now))

            val newActive = checkNotNull(store.save(sample.copy(sourceKey = "new-active")))
            store.clearApp(sample.sourcePackage, sample.profileId, history = true)

            assertEquals(setOf(otherProfile, otherPackage, newActive), store.active(now).map(InboxEntry::id).toSet())
            assertEquals(listOf(historyOtherProfile), store.search("synthetic", history = true, now).map(InboxEntry::id))
        }

    @Test
    fun sameGenerationIsIdempotentWhileOtherGenerationsAndProfilesRemainDistinct() =
        runBlocking {
            val first = store.save(sample)
            assertNull(store.save(sample.copy(title = "Retry should not overwrite")))
            val otherGeneration = store.save(sample.copy(generation = 2))
            val otherProfile = store.save(sample.copy(profileId = 10))

            assertEquals(listOf(otherProfile, otherGeneration, first), store.active(now).map(InboxEntry::id))
            assertEquals(3, store.unreadCount(now))
        }

    @Test
    fun pagingPreservesTimestampTiesAcrossActiveHistoryAndSearch() =
        runBlocking {
            val ids = (1L..4L).map { checkNotNull(store.save(sample.copy(generation = it))) }

            suspend fun assertPages(history: Boolean) {
                for (query in listOf("", "synthetic")) {
                    val first = store.page(query, history, now, pageSize = 2)
                    val second = store.page(query, history, now, first.entries.last(), pageSize = 2)
                    assertEquals(true, first.hasMore)
                    assertEquals(false, second.hasMore)
                    assertEquals(ids.reversed(), (first.entries + second.entries).map(InboxEntry::id))
                }
            }

            assertPages(history = false)
            ids.forEach { store.markHandled(it, now) }
            assertPages(history = true)
        }

    @Test
    fun compressedPreviewRoundTripsAndRemainsSearchableThroughEditsAndDeletes() =
        runBlocking {
            val original = "Café भारत 🌧️ Locker reference. ".repeat(40)
            val id = checkNotNull(store.save(sample.copy(preview = original)))
            val stored = database.inboxDao().activeEntry(id, 0)!!
            assertTrue(requireNotNull(stored.compressedPreview).size < original.toByteArray().size)
            assertEquals(original, store.activeEntry(id, now)?.preview)
            assertEquals(
                original,
                store
                    .page("cafe lock", false, now)
                    .entries
                    .single()
                    .preview,
            )

            val rolledBack =
                runCatching {
                    database.writeTransaction {
                        store.save(sample.copy(generation = 2, preview = "Rollback marker. ".repeat(40)))
                        error("Synthetic rollback")
                    }
                }
            assertEquals("Synthetic rollback", rolledBack.exceptionOrNull()?.message)
            assertTrue(store.search("rollback", false, now).isEmpty())
            val retried = checkNotNull(store.save(sample.copy(generation = 2, preview = "Retry marker")))
            store.clear(retried)

            store.markRead(id, now)
            store.markHandled(id, now)
            assertEquals(original, store.search("cafe lock", true, now).single().preview)
            store.clear(id)
            assertTrue(store.search("cafe lock", true, now).isEmpty())
            database.fixtureQuery("PRAGMA integrity_check") { rows ->
                assertTrue(rows.step())
                assertEquals("ok", rows.getText(0))
            }
        }

    @Test
    fun readingAndHandlingAreIdempotentAndKeepHistoryUntilCleared() =
        runBlocking {
            val id = checkNotNull(store.save(sample))
            val readAt = now.plusSeconds(1)
            val handledAt = now.plusSeconds(2)
            store.markRead(id, readAt)
            store.markRead(id, handledAt)
            assertEquals(0, store.unreadCount(handledAt))
            assertEquals(id, store.active(handledAt).single().id)

            store.markHandled(id, handledAt)
            store.markHandled(id, handledAt.plusSeconds(1))
            assertEquals(emptyList<InboxEntry>(), store.active(handledAt))
            val historical = store.history(handledAt).single()
            assertEquals(readAt.toEpochMilli(), historical.readAtMillis)
            assertEquals(handledAt.toEpochMilli(), historical.handledAtMillis)

            store.clear(id)
            assertEquals(emptyList<InboxEntry>(), store.history(handledAt))
        }

    @Test
    fun retentionHidesAndPrunesRowsAtTheExactCutoff() =
        runBlocking {
            val old = now.minus(7, ChronoUnit.DAYS)
            store.save(sample.copy(savedAtMillis = old.toEpochMilli()))
            val fresh = store.save(sample.copy(generation = 2))

            var days = 30
            val configured = InboxStore(database) { days }
            assertEquals(2, configured.active(now).size)
            days = 7
            assertEquals(listOf(fresh), configured.active(now).map(InboxEntry::id))
            assertEquals(listOf(fresh), configured.search("synthetic", history = false, now).map(InboxEntry::id))
            assertEquals(1, configured.prune(now))
            days = 90
            assertEquals(listOf(fresh), configured.active(now).map(InboxEntry::id))
        }

    @Test
    fun failedExpiryBatchKeepsEarlierProgressAndCanRetry() =
        runBlocking {
            val expired = sample.copy(savedAtMillis = now.minus(7, ChronoUnit.DAYS).toEpochMilli())
            database.writeTransaction {
                repeat(51) { offset -> store.save(expired.copy(generation = offset + 1L)) }
            }
            val fresh = requireNotNull(store.save(sample.copy(generation = 52)))
            database.fixtureExec(
                """
                CREATE TRIGGER fail_expiry_batch BEFORE DELETE ON inbox_entry
                WHEN OLD.generation = 51 BEGIN
                    SELECT RAISE(ABORT, 'synthetic expiry failure');
                END
                """.trimIndent(),
            )

            val failure = runCatching { store.prune(now, retentionDays = 7) }.exceptionOrNull()
            assertTrue(failure is SQLException && failure.message.orEmpty().contains("synthetic expiry failure"))
            assertEquals(setOf(51L, 52L), store.active(now).map(InboxEntry::generation).toSet())

            database.fixtureExec("DROP TRIGGER fail_expiry_batch")
            assertEquals(1, store.prune(now, retentionDays = 7))
            assertEquals(listOf(fresh), store.search("synthetic", history = false, now).map(InboxEntry::id))
        }

    @Test
    fun pruningCommitsWithAReaderAndTruncatesWalWhenAvailable() =
        runBlocking {
            val file = File.createTempFile("inbox-prune-", ".db", context.noBackupFilesDir)
            val wal = File(file.path + "-wal")
            val onDisk = ManagerDatabase.open(context, file)
            try {
                val persisted = InboxStore(onDisk) { 7 }
                val expired = sample.copy(savedAtMillis = now.minus(7, ChronoUnit.DAYS).toEpochMilli())
                persisted.save(expired)
                onDisk.fixtureExec("PRAGMA busy_timeout = 500")
                BundledSQLiteDriver().open(file.path).use { reader ->
                    reader.execSQL("BEGIN")
                    reader.prepare("SELECT count(*) FROM inbox_entry").use {
                        assertTrue(it.step())
                        assertEquals(1, it.getInt(0))
                    }
                    assertEquals(1, persisted.prune(now))
                    assertTrue(wal.length() > 0)
                    reader.execSQL("ROLLBACK")
                }
                persisted.save(expired.copy(generation = 2))
                assertEquals(1, persisted.prune(now))
                assertEquals(0L, wal.length())
                onDisk.fixtureQuery("PRAGMA busy_timeout") {
                    assertTrue(it.step())
                    assertEquals(500, it.getInt(0))
                }
                assertTrue(persisted.active(now, retentionDays = 90).isEmpty())
            } finally {
                onDisk.close()
                SQLiteDatabase.deleteDatabase(file)
            }
        }

    @Test
    fun searchUsesLiteralTokensAcrossLabelsAndTextAndExcludesDeletedRows() =
        runBlocking {
            val id =
                checkNotNull(
                    store.save(
                        sample.copy(
                            sourceLabel = "Synthetic Mail",
                            senderLabel = "Example Sender",
                            preview = "Quarterly report or memo",
                        ),
                    ),
                )
            assertEquals(listOf(id), store.search("mail, quart", false, now).map(InboxEntry::id))
            assertEquals(listOf(id), store.search("sender?", false, now).map(InboxEntry::id))
            assertEquals(listOf(id), store.search("OR", false, now).map(InboxEntry::id))
            assertEquals(emptyList<InboxEntry>(), store.search("*", false, now))

            store.markHandled(id, now)
            assertEquals(emptyList<InboxEntry>(), store.search("report", false, now))
            assertEquals(listOf(id), store.search("report", true, now).map(InboxEntry::id))
            store.clear(id)
            assertEquals(emptyList<InboxEntry>(), store.search("report", true, now))
        }
}
