package com.distractionmanager.manager.storage

import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.temporal.ChronoUnit

class InboxStoreTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val database = Room.inMemoryDatabaseBuilder(context, ManagerDatabase::class.java).build()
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
                    database.withTransaction {
                        store.save(sample.copy(generation = 2, preview = "Rollback marker. ".repeat(40)))
                        error("Synthetic rollback")
                    }
                }
            assertEquals("Synthetic rollback", rolledBack.exceptionOrNull()?.message)
            assertTrue(store.search("rollback", false, now).isEmpty())

            store.markRead(id, now)
            store.markHandled(id, now)
            assertEquals(original, store.search("cafe lock", true, now).single().preview)
            store.clear(id)
            assertTrue(store.search("cafe lock", true, now).isEmpty())
            database.openHelper.readableDatabase.query("PRAGMA integrity_check").use { rows ->
                assertTrue(rows.moveToFirst())
                assertEquals("ok", rows.getString(0))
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
