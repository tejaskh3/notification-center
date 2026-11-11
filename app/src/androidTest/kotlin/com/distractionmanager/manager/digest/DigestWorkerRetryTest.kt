package com.distractionmanager.manager.digest

import android.app.NotificationManager
import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.distractionmanager.domain.digest.DigestHoldKind
import com.distractionmanager.domain.digest.DigestSlotSchedule
import com.distractionmanager.manager.DistractionManagerApplication
import com.distractionmanager.manager.platform.readAndroidClock
import com.distractionmanager.manager.storage.DigestClaimStore
import com.distractionmanager.manager.storage.DigestClockStore
import com.distractionmanager.manager.storage.InboxEntry
import com.distractionmanager.manager.storage.fixtureExec
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit

class DigestWorkerRetryTest {
    @Test
    fun workManagerRetriesOneRolledBackClaimAndPostsOnce() =
        runBlocking {
            val instrumentation = InstrumentationRegistry.getInstrumentation()
            assumeTrue(InstrumentationRegistry.getArguments().getString("runDigestWorkerRetry") == "true")
            val app = instrumentation.targetContext.applicationContext as DistractionManagerApplication
            check(!File(app.noBackupFilesDir, "distraction-manager.db").exists()) { "Use a fresh synthetic emulator" }
            check(app.digestScheduleStore.read().revision == 0L && app.pauseStore.lastDeadline() == null)
            app.setupStore.completeManualSetup()
            check(app.writesAllowed())

            val manager = requireNotNull(app.getSystemService(NotificationManager::class.java))
            val publisher = AndroidDigestPublisher(app)
            val hadChannel = manager.getNotificationChannel(DIGEST_CHANNEL_ID) != null
            check(manager.activeNotifications.none { it.notification.channelId == DIGEST_CHANNEL_ID })
            val database = app.database
            val work = WorkManager.getInstance(app)
            try {
                publisher.createChannelForOptIn()
                check(publisher.canPost() == DigestPostingGate.ALLOWED)
                val reading = readAndroidClock(app)
                val localSlot = reading.wallTime.atZone(ZoneId.systemDefault()).truncatedTo(ChronoUnit.MINUTES)
                val nominal = localSlot.toInstant()
                val savedAt = nominal.minusSeconds(1)
                val minute = localSlot.hour * 60 + localSlot.minute
                val slots = DigestSlotSchedule(true, setOf(minute), setOf(minute))
                val clock = DigestClockStore(database, Duration.ofSeconds(2))
                clock.checkpoint(
                    reading.copy(
                        wallTime = savedAt,
                        elapsedRealtimeMillis = reading.elapsedRealtimeMillis - Duration.between(savedAt, reading.wallTime).toMillis(),
                    ),
                )
                val id =
                    requireNotNull(
                        app.inboxStore.save(
                            InboxEntry(
                                sourcePackage = "com.example.synthetic",
                                profileId = 0,
                                sourceKey = "synthetic-worker-retry",
                                generation = 1,
                                postedAtMillis = savedAt.toEpochMilli(),
                                savedAtMillis = savedAt.toEpochMilli(),
                                title = "Synthetic worker retry",
                                preview = null,
                                reason = "APP_MODE",
                                ordinaryDisposition = "BATCH",
                                digestHoldKind = DigestHoldKind.ORDINARY_BATCH.name,
                            ),
                        ),
                    )
                database.fixtureExec("INSERT INTO confirmed_inbox_removal (inboxId) VALUES (?)", id)
                assertTrue(app.digestScheduleStore.save(slots, savedAt))
                val revision = app.digestScheduleStore.read().revision
                val ledger = DigestClaimStore(database)
                val date = localSlot.toLocalDate()
                val wakeup = Instant.ofEpochMilli(System.currentTimeMillis())
                val name = DigestReconciliationWorker.workName(revision, wakeup)
                database.fixtureExec(
                    """
                    CREATE TRIGGER reject_worker_claim BEFORE INSERT ON digest_item_claim
                    BEGIN SELECT RAISE(ABORT, 'synthetic worker failure'); END
                    """.trimIndent(),
                )
                try {
                    DigestReconciliationWorker.enqueue(app, revision, wakeup)
                    val retry =
                        withTimeout(15_000) {
                            work
                                .getWorkInfosForUniqueWorkFlow(name)
                                .first {
                                    it.singleOrNull()?.let { info -> info.state.isFinished || info.runAttemptCount > 0 } == true &&
                                        it.single().state != WorkInfo.State.RUNNING
                                }.single()
                        }
                    assertEquals(WorkInfo.State.ENQUEUED, retry.state)
                    assertEquals(1, retry.runAttemptCount)
                    assertTrue(ledger.terminalAliases(date, date).isEmpty())
                    assertTrue(manager.activeNotifications.none { it.notification.channelId == DIGEST_CHANNEL_ID })
                    assertEquals(1, app.inboxStore.unreadCount(Instant.now()))
                } finally {
                    database.fixtureExec("DROP TRIGGER reject_worker_claim")
                }

                val finished =
                    withTimeout(70_000) {
                        work.getWorkInfosForUniqueWorkFlow(name).first { it.singleOrNull()?.state?.isFinished == true }.single()
                    }
                assertEquals(WorkInfo.State.SUCCEEDED, finished.state)
                assertEquals(2, finished.runAttemptCount)
                withTimeout(5_000) {
                    while (manager.activeNotifications.none { it.notification.channelId == DIGEST_CHANNEL_ID }) delay(50)
                }
                assertEquals(1, manager.activeNotifications.count { it.notification.channelId == DIGEST_CHANNEL_ID })
                assertEquals(1, app.inboxStore.unreadCount(Instant.now()))
            } finally {
                DigestWorkSchedule.cancel(app)
                publisher.cancelSummaries()
                if (!hadChannel) manager.deleteNotificationChannel(DIGEST_CHANNEL_ID)
            }
        }
}
