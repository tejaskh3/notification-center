package com.distractionmanager.manager.digest

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.content.pm.PackageManager
import android.os.Build
import androidx.test.platform.app.InstrumentationRegistry
import com.distractionmanager.domain.digest.DigestClockReading
import com.distractionmanager.domain.digest.DigestDismissalEvidence
import com.distractionmanager.domain.digest.DigestFocusGate
import com.distractionmanager.domain.digest.DigestHoldKind
import com.distractionmanager.domain.digest.DigestInboxState
import com.distractionmanager.domain.digest.DigestItemCandidate
import com.distractionmanager.domain.digest.DigestSlotSchedule
import com.distractionmanager.manager.R
import com.distractionmanager.manager.storage.DigestClaimStore
import com.distractionmanager.manager.storage.DigestClockStore
import com.distractionmanager.manager.storage.FocusScheduleStore
import com.distractionmanager.manager.storage.FocusSource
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
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset

class DigestPostingSmokeTest {
    @Test
    fun confirmedBatchPostsOnceAndDismissedSummaryDoesNotReplay() =
        runBlocking {
            assumeTrue(
                "Run only on a synthetic test device",
                InstrumentationRegistry.getArguments().getString("runDigestPostingSmoke") == "true",
            )
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            assumeTrue(
                "Grant the debug app notification permission on a synthetic device before running this smoke test",
                Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                    context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED,
            )
            val manager = requireNotNull(context.getSystemService(NotificationManager::class.java))
            val publisher = AndroidDigestPublisher(context)
            val hadChannel = manager.getNotificationChannel(DIGEST_CHANNEL_ID) != null
            assumeTrue(manager.activeNotifications.none { it.notification.channelId == DIGEST_CHANNEL_ID })
            val database = ManagerDatabase.inMemory(context)
            try {
                publisher.createChannelForOptIn()
                assumeTrue(publisher.canPost() == DigestPostingGate.ALLOWED)
                val nominal = Instant.parse("2026-11-11T09:00:00Z")
                val saved = nominal.minusSeconds(1)
                val reading = DigestClockReading(saved, 10_000, 1)
                val dispatch = reading.copy(wallTime = nominal, elapsedRealtimeMillis = 11_000)
                val clock = DigestClockStore(database, Duration.ZERO)
                val schedules = FocusScheduleStore(database, clock)
                val epoch = clock.checkpoint(reading).epoch
                val source = FocusSource("com.example.synthetic", 0)
                val inbox = InboxStore(database)
                val id =
                    requireNotNull(
                        inbox.save(
                            InboxEntry(
                                sourcePackage = source.packageName,
                                profileId = source.profileId,
                                sourceKey = "synthetic-digest",
                                generation = 1,
                                postedAtMillis = saved.toEpochMilli(),
                                savedAtMillis = saved.toEpochMilli(),
                                title = "Synthetic saved message",
                                preview = "Synthetic private text",
                                reason = "APP_MODE",
                                ordinaryDisposition = "BATCH",
                                digestHoldKind = DigestHoldKind.ORDINARY_BATCH.name,
                            ),
                        ),
                    )
                database.fixtureExec("INSERT INTO confirmed_inbox_removal (inboxId) VALUES (?)", id)
                val candidates =
                    mapOf(
                        id to
                            ScopedDigestCandidate(
                                source,
                                DigestItemCandidate(
                                    savedAt = saved,
                                    expiresAt = nominal.plusSeconds(7200),
                                    inboxState = DigestInboxState.ACTIVE_UNREAD,
                                    alreadyClaimed = false,
                                    holdKind = DigestHoldKind.ORDINARY_BATCH,
                                    focusAtCutoff = DigestFocusGate.UNKNOWN,
                                    focusAtDispatch = DigestFocusGate.UNKNOWN,
                                    dismissal = DigestDismissalEvidence.ConfirmedAppRemoval,
                                ),
                            ),
                    )
                val date = nominal.atOffset(ZoneOffset.UTC).toLocalDate()
                val state =
                    DigestDispatchState(
                        DigestSlotSchedule(true, setOf(9 * 60, 10 * 60), emptySet()),
                        date..date,
                        ZoneOffset.UTC,
                        dispatch,
                        epoch,
                        null,
                        30,
                    )
                val ledger = DigestClaimStore(database)
                val coordinator = DigestDispatchCoordinator(Mutex(), ledger, publisher, schedules)
                val result = coordinator.reconcile({ state }) { _, _ -> candidates }
                assertEquals(DigestDispatchOutcome.Committed(DigestPostResult.Requested), result.outcome)
                val summary =
                    withTimeout(5_000) {
                        var posted = manager.activeNotifications.singleOrNull { it.notification.channelId == DIGEST_CHANNEL_ID }
                        while (posted == null) {
                            delay(50)
                            posted = manager.activeNotifications.singleOrNull { it.notification.channelId == DIGEST_CHANNEL_ID }
                        }
                        posted
                    }
                assertEquals(
                    context.resources.getQuantityString(R.plurals.digest_waiting_count, 1, 1),
                    summary.notification.extras
                        .getCharSequence(Notification.EXTRA_TEXT)
                        ?.toString(),
                )
                manager.cancel(summary.tag, summary.id)
                withTimeout(5_000) {
                    while (manager.activeNotifications.any { it.key == summary.key }) delay(50)
                }

                assertEquals(DigestDispatchOutcome.NoDueSlot, coordinator.reconcile({ state }) { _, _ -> candidates }.outcome)
                val nextReading = dispatch.copy(wallTime = nominal.plusSeconds(3600), elapsedRealtimeMillis = 3_611_000)
                val next = coordinator.reconcile({ state.copy(clockReading = nextReading) }) { _, _ -> candidates }
                assertEquals(DigestDispatchOutcome.Empty, next.outcome)
                assertTrue(manager.activeNotifications.none { it.notification.channelId == DIGEST_CHANNEL_ID })
                assertEquals(1, inbox.unreadCount(nextReading.wallTime))
            } finally {
                publisher.cancelSummaries()
                if (!hadChannel) manager.deleteNotificationChannel(DIGEST_CHANNEL_ID)
                database.close()
            }
        }
}
