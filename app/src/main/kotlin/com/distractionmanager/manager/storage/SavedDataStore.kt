package com.distractionmanager.manager.storage

import androidx.room.withTransaction

internal class SavedDataStore(
    private val database: ManagerDatabase,
) {
    suspend fun delete() {
        database.withTransaction {
            database.digestClockDao().clearRevisions()
            database.digestClockDao().clearCheckpoint()
            database.digestClaimDao().clearAttempts()
            database.inboxDao().clearAll()
            NotificationCountStore(database).clearForReset()
            val usage = database.usageDao()
            val revision = usage.checkpoint()?.revision ?: 0
            usage.clearWindows()
            usage.clearCheckpointActivities()
            // Keep an empty, newer checkpoint so collectors started before deletion cannot commit.
            usage.upsertCheckpoint(
                UsageCheckpointRecord(
                    revision = Math.incrementExact(revision),
                    wallTimeMillis = null,
                    elapsedRealtimeMillis = null,
                    bootCount = null,
                    zoneId = null,
                    hasForegroundState = false,
                ),
            )
        }
    }
}
