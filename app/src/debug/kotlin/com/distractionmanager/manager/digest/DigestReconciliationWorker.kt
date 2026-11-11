package com.distractionmanager.manager.digest

import android.content.Context
import android.database.SQLException
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.await
import androidx.work.workDataOf
import com.distractionmanager.manager.DistractionManagerApplication
import java.time.Duration
import java.time.Instant

class DigestReconciliationWorker(
    context: Context,
    parameters: WorkerParameters,
) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val revision = inputData.getLong(SCHEDULE_REVISION, -1)
        if (revision < 0) return Result.failure()
        val app = applicationContext as DistractionManagerApplication
        val generation = app.resetGeneration
        return try {
            val nextWakeup = app.reconcileDigest(revision)
            // A backwards clock change can make the same wakeup future again.
            if (nextWakeup?.toEpochMilli() == inputData.getLong(WAKEUP_MILLIS, Long.MIN_VALUE)) return Result.retry()
            if (nextWakeup != null) {
                app.withLocalDataWrite(generation) {
                    if (app.digestScheduleStore.read().revision == revision) enqueue(app, revision, nextWakeup)
                }
            }
            Result.success()
        } catch (_: SQLException) {
            if (runAttemptCount == 0) Result.retry() else Result.failure()
        }
    }

    internal companion object {
        private const val SCHEDULE_REVISION = "schedule_revision"
        private const val WAKEUP_MILLIS = "wakeup_millis"

        fun workName(
            revision: Long,
            wakeup: Instant,
        ): String = "digest-$revision-${wakeup.toEpochMilli()}"

        suspend fun enqueue(
            context: Context,
            revision: Long,
            wakeup: Instant,
        ) {
            val delay = Duration.between(Instant.ofEpochMilli(System.currentTimeMillis()), wakeup).coerceAtLeast(Duration.ZERO)
            val request =
                OneTimeWorkRequestBuilder<DigestReconciliationWorker>()
                    .addTag(DIGEST_WORK_TAG)
                    .setInputData(workDataOf(SCHEDULE_REVISION to revision, WAKEUP_MILLIS to wakeup.toEpochMilli()))
                    .setInitialDelay(delay)
                    .build()
            // Distinct wakeups let a running worker enqueue its successor without replacing itself.
            WorkManager
                .getInstance(context)
                .enqueueUniqueWork(workName(revision, wakeup), ExistingWorkPolicy.KEEP, request)
                .await()
        }
    }
}
