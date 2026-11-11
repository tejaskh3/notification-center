package com.distractionmanager.manager.digest

import android.content.Context
import android.database.SQLException
import androidx.work.WorkManager
import androidx.work.await
import com.distractionmanager.manager.settings.SavedDigestSchedule
import java.time.Instant

internal object DigestWorkSchedule {
    /** Call under the application policy lock, which also guards successor enqueue. */
    suspend fun reconcile(
        context: Context,
        saved: SavedDigestSchedule,
        replacePending: Boolean,
    ) {
        try {
            if (replacePending) cancel(context)
            if (saved.schedule.hasSlots) {
                DigestReconciliationWorker.enqueue(context, saved.revision, Instant.ofEpochMilli(System.currentTimeMillis()))
            }
        } catch (_: SQLException) {
            // The settings are already durable. The next app resume can reconcile them.
        }
    }

    suspend fun cancel(context: Context) {
        WorkManager.getInstance(context).cancelAllWorkByTag(DIGEST_WORK_TAG).await()
    }
}

internal const val DIGEST_WORK_TAG = "digest-reconciliation"
