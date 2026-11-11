package com.distractionmanager.manager.storage

import androidx.room.withTransaction
import com.distractionmanager.domain.digest.DigestClockCheckpoint
import com.distractionmanager.domain.digest.DigestClockReading
import com.distractionmanager.domain.digest.advanceDigestClockCheckpoint
import com.distractionmanager.domain.digest.focusRevisionAtDigestCutoff
import java.time.Duration
import java.time.Instant

internal class DigestClockStore(
    private val database: ManagerDatabase,
    private val allowedSkew: Duration,
) {
    private val dao = database.digestClockDao()

    suspend fun recordFocusEdit(
        reading: DigestClockReading,
        snapshot: String?,
    ) {
        database.withTransaction {
            val checkpoint = reconcile(reading)
            dao.insertRevision(FocusRevisionRecord(checkpoint.epoch.id, reading.wallTime.toString(), snapshot))
        }
    }

    suspend fun checkpoint(reading: DigestClockReading): DigestClockCheckpoint = database.withTransaction { reconcile(reading) }

    suspend fun revisionAtCutoff(
        reading: DigestClockReading,
        nominalAt: Instant,
        plannedClockEpochId: Long,
    ): FocusRevisionRecord? =
        database.withTransaction {
            val checkpoint = reconcile(reading)
            val revisions = dao.revisionsInEpoch(checkpoint.epoch.id)
            val revision =
                focusRevisionAtDigestCutoff(
                    nominalAt,
                    plannedClockEpochId,
                    checkpoint.epoch,
                    revisions.map(FocusRevisionRecord::toDomain),
                )
            revisions.firstOrNull { it.id == revision?.id }
        }

    private suspend fun reconcile(reading: DigestClockReading): DigestClockCheckpoint {
        val previous = dao.checkpoint()?.toDomain()
        val checkpoint = advanceDigestClockCheckpoint(previous, reading, allowedSkew)
        dao.saveCheckpoint(DigestClockRecord.from(checkpoint))
        if (checkpoint.epoch.id != previous?.epoch?.id) {
            val activeSnapshot = dao.latestRevision()?.snapshot
            dao.insertRevision(FocusRevisionRecord(checkpoint.epoch.id, reading.wallTime.toString(), activeSnapshot))
        }
        return checkpoint
    }
}
