package com.distractionmanager.manager.capture

import androidx.test.platform.app.InstrumentationRegistry
import com.distractionmanager.domain.capture.CapturePolicyInput
import com.distractionmanager.domain.capture.DeliveryMode
import com.distractionmanager.domain.capture.DeliveryModeRule
import com.distractionmanager.domain.capture.NotificationSafetyInput
import com.distractionmanager.domain.capture.SafetyEvidence
import com.distractionmanager.domain.capture.SourceSafetyContext
import com.distractionmanager.domain.digest.DigestHoldKind
import com.distractionmanager.manager.storage.InboxStore
import com.distractionmanager.manager.storage.ManagerDatabase
import com.distractionmanager.manager.storage.fixtureExec
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.util.UUID

/** Uses the release coordinator and real Room/FTS transaction; requires Android to execute. */
class MuteInboxPersistenceTest {
    @Test
    fun committedInboxOnlyRowIsReadableBeforeRequestAndRollbackLeavesOriginalAlone() =
        runBlocking {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val name = "mute-fixture-${UUID.randomUUID()}.db"
            val file = context.getDatabasePath(name)
            var database = ManagerDatabase.open(context, file)
            val now = Instant.now()
            val safety =
                NotificationSafetyInput(SourceSafetyContext.NO_CREDIBLE_SAFETY_SIGNAL, SafetyEvidence.INCONCLUSIVE, emptyList(), false)
            val observation = AndroidObservedAlert(ObservedAlertSource("com.example.synthetic", 0), "key", now.toEpochMilli(), safety)
            val policy = CapturePolicyInput(safety, appRule = DeliveryModeRule(1, DeliveryMode.MUTE))
            try {
                val result =
                    captureMute(
                        { policy },
                        {
                            InboxStore(
                                database,
                            ).saveObservedHold(observation, 1, now, ObservedInboxContent("Synthetic", "Routine fixture"), it)
                        },
                        { true },
                        {
                            database.close()
                            database = ManagerDatabase.open(context, file)
                            val entry = runBlocking { InboxStore(database).search("Routine", false, now).single() }
                            assertEquals(DigestHoldKind.INBOX_ONLY.name, entry.digestHoldKind)
                            assertEquals("MUTE", entry.ordinaryDisposition)
                        },
                    )
                assertEquals(MuteCaptureResult.DISMISSAL_REQUESTED, result)
                database.fixtureExec(
                    "CREATE TRIGGER reject_mute BEFORE INSERT ON inbox_entry " +
                        "BEGIN SELECT RAISE(ABORT, 'fixture rollback'); END",
                )
                var requested = false
                val failed =
                    captureMute(
                        { policy },
                        {
                            InboxStore(
                                database,
                            ).saveObservedHold(observation, 2, now, ObservedInboxContent("Rollback", "Not committed"), it)
                        },
                        { true },
                        { requested = true },
                    )
                assertEquals(MuteCaptureResult.LEFT_TO_ANDROID, failed)
                assertFalse(requested)
                assertTrue(InboxStore(database).search("committed", false, now).isEmpty())
                assertEquals(1, InboxStore(database).active(now).size)
            } finally {
                database.close()
                context.deleteDatabase(name)
            }
        }
}
