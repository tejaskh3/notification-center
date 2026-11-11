package com.distractionmanager.manager.inbox

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.distractionmanager.manager.storage.InboxEntry
import com.distractionmanager.manager.storage.InboxStore
import com.distractionmanager.manager.storage.ManagerDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit

class InboxHandoffTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val database = Room.inMemoryDatabaseBuilder(context, ManagerDatabase::class.java).build()
    private val store = InboxStore(database.inboxDao())
    private val now = Instant.parse("2026-11-11T09:00:00Z")
    private val clock = Clock.fixed(now, ZoneOffset.UTC)
    private val entry =
        InboxEntry(
            sourcePackage = "com.example.synthetic",
            profileId = 0,
            sourceKey = "test-source",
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
    fun unavailableHandoffKeepsItemUnreadAndAcceptedRetryMovesItToHistory() =
        runBlocking(Dispatchers.Main) {
            val id = checkNotNull(store.save(entry))
            val unavailable =
                openActiveInboxEntry(store, id, clock) { fresh ->
                    assertEquals(id, fresh.id)
                    SourceHandoffResult.UNAVAILABLE
                }
            assertEquals(InboxOpenResult.UNAVAILABLE, unavailable)
            assertEquals(id, store.active(now).single().id)
            assertEquals(1, store.unreadCount(now))
            assertEquals(emptyList<InboxEntry>(), store.history(now))

            val opened = openActiveInboxEntry(store, id, clock) { SourceHandoffResult.APP_LAUNCHER }
            assertEquals(InboxOpenResult.OPENED, opened)
            assertEquals(emptyList<InboxEntry>(), store.active(now))
            val handled = store.history(now).single()
            assertEquals(id, handled.id)
            assertEquals(now.toEpochMilli(), handled.handledAtMillis)
        }

    @Test
    fun expiredHandledAndClearedRowsCannotLaunchFromStaleTaps() =
        runBlocking(Dispatchers.Main) {
            val expired = checkNotNull(store.save(entry.copy(savedAtMillis = now.minus(30, ChronoUnit.DAYS).toEpochMilli())))
            val handled = checkNotNull(store.save(entry.copy(generation = 2)))
            val cleared = checkNotNull(store.save(entry.copy(generation = 3)))
            store.markHandled(handled, now)
            store.clear(cleared)

            for (id in listOf(expired, handled, cleared)) {
                assertEquals(
                    InboxOpenResult.INACTIVE,
                    openActiveInboxEntry(store, id, clock) { error("Inactive row attempted to launch") },
                )
            }
        }

    @Test
    fun rowThatExpiresWhileLoadingCannotLaunch() =
        runBlocking(Dispatchers.Main) {
            val id = checkNotNull(store.save(entry.copy(savedAtMillis = now.minus(30, ChronoUnit.DAYS).toEpochMilli())))
            val expiryClock =
                object : Clock() {
                    private val times = listOf(now.minusMillis(1), now).iterator()

                    override fun instant(): Instant = times.next()

                    override fun getZone(): ZoneId = ZoneOffset.UTC

                    override fun withZone(zone: ZoneId): Clock = Clock.fixed(now, zone)
                }

            assertEquals(
                InboxOpenResult.INACTIVE,
                openActiveInboxEntry(store, id, expiryClock) { error("Expired row attempted to launch") },
            )
        }
}
