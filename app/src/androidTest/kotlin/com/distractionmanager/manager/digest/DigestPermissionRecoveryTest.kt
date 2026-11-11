package com.distractionmanager.manager.digest

import android.app.NotificationManager
import android.content.Context
import android.os.Bundle
import androidx.test.platform.app.InstrumentationRegistry
import com.distractionmanager.domain.digest.DigestHoldKind
import com.distractionmanager.domain.digest.DigestSlotSchedule
import com.distractionmanager.manager.DistractionManagerApplication
import com.distractionmanager.manager.storage.InboxEntry
import com.distractionmanager.manager.storage.fixtureExec
import com.distractionmanager.manager.storage.fixtureQuery
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit

class DigestPermissionRecoveryTest {
    @Test
    fun prepareSyntheticBacklogAndScheduleForPermissionToggle() =
        runBlocking {
            assumeTrue(InstrumentationRegistry.getArguments().getString("prepareDigestPermissionToggle") == "true")
            val instrumentation = InstrumentationRegistry.getInstrumentation()
            val app = instrumentation.targetContext.applicationContext as DistractionManagerApplication
            check(!File(app.noBackupFilesDir, "distraction-manager.db").exists()) { "Use a fresh synthetic emulator" }
            check(app.digestScheduleStore.read().revision == 0L && app.pauseStore.lastDeadline() == null)
            app.setupStore.completeManualSetup()
            // The host revokes permission as soon as this runner exits, killing the process.
            check(app.getSharedPreferences("setup", Context.MODE_PRIVATE).edit().commit())
            val publisher = AndroidDigestPublisher(app)
            val manager = requireNotNull(app.getSystemService(NotificationManager::class.java))
            check(manager.getNotificationChannel(DIGEST_CHANNEL_ID) == null)
            publisher.createChannelForOptIn()
            check(publisher.canPost() == DigestPostingGate.ALLOWED)

            val now = Instant.now()
            val zone = ZoneId.systemDefault()
            val missed =
                now
                    .plusSeconds(20)
                    .atZone(zone)
                    .truncatedTo(ChronoUnit.MINUTES)
                    .plusMinutes(1)
            val next = missed.plusMinutes(1)
            val minutes = setOf(missed.hour * 60 + missed.minute, next.hour * 60 + next.minute)
            val id =
                requireNotNull(
                    app.inboxStore.save(
                        InboxEntry(
                            sourcePackage = "com.example.synthetic",
                            profileId = 0,
                            sourceKey = "synthetic-permission-recovery",
                            generation = 1,
                            postedAtMillis = now.toEpochMilli(),
                            savedAtMillis = now.toEpochMilli(),
                            title = "Synthetic permission recovery",
                            preview = null,
                            reason = "APP_MODE",
                            ordinaryDisposition = "BATCH",
                            digestHoldKind = DigestHoldKind.ORDINARY_BATCH.name,
                        ),
                    ),
                )
            app.database.fixtureExec("INSERT INTO confirmed_inbox_removal (inboxId) VALUES (?)", id)
            assertTrue(app.digestScheduleStore.save(DigestSlotSchedule(true, minutes, minutes), now))
            val timing =
                Bundle().apply {
                    putLong("digestMissedAt", missed.toInstant().toEpochMilli())
                    putLong("digestNextAt", next.toInstant().toEpochMilli())
                }
            instrumentation.sendStatus(2, timing)
        }

    @Test
    fun cleanUpPermissionToggleFixture() =
        runBlocking {
            assumeTrue(InstrumentationRegistry.getArguments().getString("cleanDigestPermissionToggle") == "true")
            val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as DistractionManagerApplication
            val fixtureExists =
                app.database.fixtureQuery("SELECT 1 FROM inbox_entry WHERE sourceKey = 'synthetic-permission-recovery'") { it.step() }
            check(fixtureExists) { "Permission toggle fixture is missing" }
            app.withLocalDataWrite(app.resetGeneration) {
                check(app.digestScheduleStore.clear())
                DigestWorkSchedule.cancel(app)
            }
            AndroidDigestPublisher(app).cancelSummaries()
            requireNotNull(app.getSystemService(NotificationManager::class.java)).deleteNotificationChannel(DIGEST_CHANNEL_ID)
        }
}
