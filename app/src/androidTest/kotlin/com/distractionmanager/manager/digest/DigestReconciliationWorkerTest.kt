package com.distractionmanager.manager.digest

import android.app.NotificationManager
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.await
import com.distractionmanager.domain.digest.DigestSlotSchedule
import com.distractionmanager.manager.DistractionManagerApplication
import com.distractionmanager.manager.MainActivity
import com.distractionmanager.manager.platform.readAndroidClock
import com.distractionmanager.manager.settings.PausePeriod
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

class DigestReconciliationWorkerTest {
    @Test
    fun staleWorkRunsAndFinishesWithoutPostingOrCreatingAChannel() =
        runBlocking {
            val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as DistractionManagerApplication
            val notifications = requireNotNull(app.getSystemService(NotificationManager::class.java))
            val beforeChannel = notifications.getNotificationChannel(DIGEST_CHANNEL_ID)
            val beforeSummaryKeys =
                notifications.activeNotifications
                    .filter {
                        it.notification.channelId == DIGEST_CHANNEL_ID
                    }.map { it.key }
            val staleRevision = app.digestScheduleStore.read().revision + 1
            val wakeup = Instant.ofEpochMilli(System.currentTimeMillis())
            DigestReconciliationWorker.enqueue(app, staleRevision, wakeup)
            val work = WorkManager.getInstance(app)
            val name = DigestReconciliationWorker.workName(staleRevision, wakeup)
            val finished =
                withTimeout(15_000) {
                    work.getWorkInfosForUniqueWorkFlow(name).first { it.singleOrNull()?.state?.isFinished == true }.single()
                }
            assertEquals(WorkInfo.State.SUCCEEDED, finished.state)
            assertEquals(beforeChannel, notifications.getNotificationChannel(DIGEST_CHANNEL_ID))
            assertEquals(
                beforeSummaryKeys,
                notifications.activeNotifications.filter { it.notification.channelId == DIGEST_CHANNEL_ID }.map { it.key },
            )
        }

    @Test
    fun appLaunchSchedulesPauseEndAndDisablingScheduleCancelsIt() =
        runBlocking {
            assumeTrue(InstrumentationRegistry.getArguments().getString("runPausedDigestWorkerSmoke") == "true")
            val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as DistractionManagerApplication
            check(!app.setupStore.isConfigured) { "Run in a fresh synthetic emulator user" }
            check(app.digestScheduleStore.read().revision == 0L && app.pauseStore.lastDeadline() == null)
            app.setupStore.completeManualSetup()
            val reading = readAndroidClock(app)
            val schedule = DigestSlotSchedule(enabled = true, weekdayMinutes = setOf(540), weekendMinutes = setOf(540))
            withContext(Dispatchers.IO) {
                assertTrue(app.digestScheduleStore.save(schedule, reading.wallTime))
                assertTrue(app.pauseStore.activate(PausePeriod.THIRTY_MINUTES, reading, ZoneId.systemDefault()))
            }
            val saved = app.digestScheduleStore.read()
            val deadline = requireNotNull(app.pauseStore.activeUntil(reading))
            val work = WorkManager.getInstance(app)
            val successorName = DigestReconciliationWorker.workName(saved.revision, deadline)
            try {
                ActivityScenario.launch(MainActivity::class.java).use {
                    val successor =
                        withTimeout(15_000) {
                            work.getWorkInfosForUniqueWorkFlow(successorName).first { it.isNotEmpty() }.single()
                        }
                    assertEquals(WorkInfo.State.ENQUEUED, successor.state)
                    assertTrue(app.saveDigestSchedule(app.resetGeneration, saved.schedule.copy(enabled = false)))
                    val cancelled =
                        withTimeout(15_000) {
                            work.getWorkInfoByIdFlow(successor.id).first { it?.state?.isFinished == true }
                        }
                    assertEquals(WorkInfo.State.CANCELLED, cancelled?.state)
                }
            } finally {
                work.cancelUniqueWork(successorName).await()
            }
        }
}
