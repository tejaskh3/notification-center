package com.distractionmanager.manager.digest

import android.app.NotificationManager
import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.await
import com.distractionmanager.manager.DistractionManagerApplication
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.time.Instant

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
    fun currentWorkSchedulesTheEndOfAnActivePause() =
        runBlocking {
            assumeTrue(InstrumentationRegistry.getArguments().getString("runPausedDigestWorkerSmoke") == "true")
            val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as DistractionManagerApplication
            check(app.writesAllowed())
            val saved = app.digestScheduleStore.read()
            check(saved.schedule.hasSlots)
            val deadline = requireNotNull(app.pauseStore.activeUntil(Instant.now()))
            val wakeup = Instant.ofEpochMilli(System.currentTimeMillis())
            val work = WorkManager.getInstance(app)
            val successorName = DigestReconciliationWorker.workName(saved.revision, deadline)
            try {
                DigestReconciliationWorker.enqueue(app, saved.revision, wakeup)
                val finished =
                    withTimeout(15_000) {
                        work
                            .getWorkInfosForUniqueWorkFlow(DigestReconciliationWorker.workName(saved.revision, wakeup))
                            .first { it.singleOrNull()?.state?.isFinished == true }
                            .single()
                    }
                assertEquals(WorkInfo.State.SUCCEEDED, finished.state)
                val successor = work.getWorkInfosForUniqueWorkFlow(successorName).first().single()
                assertEquals(WorkInfo.State.ENQUEUED, successor.state)
            } finally {
                work.cancelUniqueWork(successorName).await()
            }
        }
}
