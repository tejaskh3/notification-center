package com.distractionmanager.manager.maintenance

import android.content.Context
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.time.Duration

internal object LocalMaintenanceSchedule {
    fun ensureScheduled(context: Context) {
        val request =
            PeriodicWorkRequestBuilder<LocalMaintenanceWorker>(interval)
                .setInitialDelay(interval)
                .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    fun cancel(context: Context) = WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)

    private val interval = Duration.ofHours(24)
    private const val WORK_NAME = "local-data-maintenance"
}
