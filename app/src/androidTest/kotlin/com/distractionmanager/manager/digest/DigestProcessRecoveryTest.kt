package com.distractionmanager.manager.digest

import android.app.NotificationManager
import android.database.sqlite.SQLiteDatabase
import android.os.Process
import androidx.test.platform.app.InstrumentationRegistry
import com.distractionmanager.domain.digest.DigestClockReading
import com.distractionmanager.domain.digest.DigestHoldKind
import com.distractionmanager.domain.digest.DigestSlotSchedule
import com.distractionmanager.manager.storage.DigestClaimStore
import com.distractionmanager.manager.storage.DigestClockStore
import com.distractionmanager.manager.storage.FocusScheduleStore
import com.distractionmanager.manager.storage.InboxEntry
import com.distractionmanager.manager.storage.InboxStore
import com.distractionmanager.manager.storage.ManagerDatabase
import com.distractionmanager.manager.storage.fixtureExec
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset

class DigestProcessRecoveryTest {
    @Test
    fun recoversAfterProcessDiesAtPostingBoundary() =
        runBlocking {
            val arguments = InstrumentationRegistry.getArguments()
            val phase = arguments.getString("digestCrashPhase")
            assumeTrue(phase == "crash" || phase == "recover")
            val afterPost = arguments.getString("digestCrashAfterPost") == "true"
            val token = requireNotNull(arguments.getString("digestCrashToken"))
            require(token.matches(Regex("[a-zA-Z0-9-]+")))
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val file = File(context.noBackupFilesDir, "digest-crash-$token.db")
            check(file.exists() == (phase == "recover"))

            val publisher = AndroidDigestPublisher(context)
            val manager = requireNotNull(context.getSystemService(NotificationManager::class.java))
            val createdChannel = File(file.path + ".channel")
            val database = ManagerDatabase.open(context, file)
            try {
                val cutoff = Instant.parse("2026-11-11T09:00:00Z")
                val savedAt = cutoff.minusSeconds(1)
                val inbox = InboxStore(database)
                val clock = DigestClockStore(database, Duration.ZERO)
                val reading = DigestClockReading(cutoff, 11_000, 1)
                if (afterPost) {
                    if (phase == "crash") {
                        check(manager.activeNotifications.none { it.notification.channelId == DIGEST_CHANNEL_ID })
                        if (manager.getNotificationChannel(DIGEST_CHANNEL_ID) == null) {
                            check(createdChannel.createNewFile())
                            publisher.createChannelForOptIn()
                        }
                        check(publisher.canPost() == DigestPostingGate.ALLOWED)
                    } else {
                        withTimeout(5_000) {
                            var summary = manager.activeNotifications.singleOrNull { it.notification.channelId == DIGEST_CHANNEL_ID }
                            while (summary == null) {
                                delay(50)
                                summary = manager.activeNotifications.singleOrNull { it.notification.channelId == DIGEST_CHANNEL_ID }
                            }
                            manager.cancel(summary.tag, summary.id)
                            while (manager.activeNotifications.any { it.key == summary.key }) delay(50)
                        }
                    }
                }
                if (phase == "crash") {
                    clock.checkpoint(DigestClockReading(savedAt, 10_000, 1))
                    val id =
                        requireNotNull(
                            inbox.save(
                                InboxEntry(
                                    sourcePackage = "com.example.synthetic",
                                    profileId = 0,
                                    sourceKey = "synthetic-crash-recovery",
                                    generation = 1,
                                    postedAtMillis = savedAt.toEpochMilli(),
                                    savedAtMillis = savedAt.toEpochMilli(),
                                    title = "Synthetic recovery message",
                                    preview = null,
                                    reason = "APP_MODE",
                                    ordinaryDisposition = "BATCH",
                                    digestHoldKind = DigestHoldKind.ORDINARY_BATCH.name,
                                ),
                            ),
                        )
                    database.fixtureExec("INSERT INTO confirmed_inbox_removal (inboxId) VALUES (?)", id)
                }

                val ledger = DigestClaimStore(database)
                val schedules = FocusScheduleStore(database, clock)
                val coordinator =
                    DigestDispatchCoordinator(
                        mutationMutex = Mutex(),
                        terminalAliases = ledger::terminalAliases,
                        focusGates = { sources, state, due ->
                            schedules.digestGates(sources, state.clockReading, due.nominalAt, state.clockEpoch.id, state.zone)
                        },
                        claim = ledger::claim,
                        canPost = { if (afterPost) publisher.canPost() else DigestPostingGate.ALLOWED },
                        post = {
                            check(phase == "crash") { "Recovery tried to post an already claimed item" }
                            assertEquals(1, it.itemCount)
                            if (afterPost) assertEquals(DigestPostResult.Requested, publisher.post(it))
                            Process.killProcess(Process.myPid())
                            error("Process survived the deliberate kill")
                        },
                    )
                val date = cutoff.atOffset(ZoneOffset.UTC).toLocalDate()
                val state =
                    DigestDispatchState(
                        schedule = DigestSlotSchedule(true, setOf(9 * 60, 10 * 60), emptySet()),
                        dates = date..date,
                        zone = ZoneOffset.UTC,
                        clockReading = reading,
                        clockEpoch = clock.checkpoint(reading).epoch,
                        resumeAfter = null,
                        retentionDays = 30,
                    )
                val recovered = coordinator.reconcile({ state }, ledger::candidates)
                check(phase == "recover") { "The initial run did not reach the committed posting boundary" }
                assertEquals(DigestDispatchOutcome.NoDueSlot, recovered.outcome)

                val nextReading = reading.copy(wallTime = cutoff.plusSeconds(3600), elapsedRealtimeMillis = 3_611_000)
                val next = coordinator.reconcile({ state.copy(clockReading = nextReading) }, ledger::candidates)
                assertEquals(DigestDispatchOutcome.Empty, next.outcome)
                assertEquals(1, inbox.unreadCount(nextReading.wallTime))
                assertEquals("Synthetic recovery message", inbox.active(nextReading.wallTime).single().title)
                if (afterPost) assertTrue(manager.activeNotifications.none { it.notification.channelId == DIGEST_CHANNEL_ID })
            } finally {
                if (createdChannel.delete()) manager.deleteNotificationChannel(DIGEST_CHANNEL_ID)
                database.close()
                SQLiteDatabase.deleteDatabase(file)
                File(file.path + ".lck").delete()
            }
        }
}
