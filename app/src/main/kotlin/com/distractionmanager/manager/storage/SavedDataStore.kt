package com.distractionmanager.manager.storage

import android.database.SQLException
import androidx.room.execSQL
import androidx.room.useWriterConnection

internal class SavedDataStore(
    private val database: ManagerDatabase,
) {
    suspend fun delete() {
        database.writeTransaction {
            database.digestClockDao().clearRevisions()
            database.digestClockDao().clearCheckpoint()
            database.digestClaimDao().clearAttempts()
            database.inboxDao().clearAll()
            database.vipRuleDao().clear()
            database.groupRuleDao().clear()
            execSQL("INSERT INTO inbox_search(inbox_search) VALUES ('delete-all')")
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
        database.useWriterConnection { connection ->
            // Rebuild the database to discard free pages, including text from earlier clears.
            connection.execSQL("VACUUM")
            connection.usePrepared("PRAGMA wal_checkpoint(TRUNCATE)") { result ->
                if (!result.step() || result.getInt(0) != 0) {
                    throw SQLException("Could not truncate the WAL after clearing saved data")
                }
            }
        }
    }
}
