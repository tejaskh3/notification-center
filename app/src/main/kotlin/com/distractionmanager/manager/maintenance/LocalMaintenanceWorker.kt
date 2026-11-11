package com.distractionmanager.manager.maintenance

import android.content.Context
import android.database.sqlite.SQLiteException
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.distractionmanager.manager.DistractionManagerApplication
import com.distractionmanager.manager.setup.requestNotificationListenerRecovery

class LocalMaintenanceWorker(
    context: Context,
    parameters: WorkerParameters,
) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val app = applicationContext as DistractionManagerApplication
        if (app.writesAllowed()) app.requestNotificationListenerRecovery()
        return try {
            app.maintainLocalData(app.resetGeneration, pruneAggregateHistory = true)
            Result.success()
        } catch (_: SQLiteException) {
            if (runAttemptCount < 2) Result.retry() else Result.failure()
        }
    }
}
