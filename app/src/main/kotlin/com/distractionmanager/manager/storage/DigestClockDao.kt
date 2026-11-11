package com.distractionmanager.manager.storage

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import com.distractionmanager.domain.digest.DigestClockCheckpoint
import com.distractionmanager.domain.digest.DigestClockEpoch
import com.distractionmanager.domain.digest.DigestClockReading
import com.distractionmanager.domain.digest.FocusRevision
import java.time.Instant

@Entity(tableName = "digest_clock_checkpoint")
internal data class DigestClockRecord(
    val epochId: Long,
    val trustworthyCutoffFrom: String,
    val wallTime: String,
    val elapsedRealtimeMillis: Long,
    val bootCount: Int?,
    val latestObservedWallTime: String,
    @PrimaryKey val singletonId: Int = 1,
) {
    fun toDomain() =
        DigestClockCheckpoint(
            DigestClockEpoch(epochId, Instant.parse(trustworthyCutoffFrom)),
            DigestClockReading(Instant.parse(wallTime), elapsedRealtimeMillis, bootCount),
            Instant.parse(latestObservedWallTime),
        )

    companion object {
        fun from(checkpoint: DigestClockCheckpoint) =
            DigestClockRecord(
                epochId = checkpoint.epoch.id,
                trustworthyCutoffFrom = checkpoint.epoch.trustworthyCutoffFrom.toString(),
                wallTime = checkpoint.lastReading.wallTime.toString(),
                elapsedRealtimeMillis = checkpoint.lastReading.elapsedRealtimeMillis,
                bootCount = checkpoint.lastReading.bootCount,
                latestObservedWallTime = checkpoint.latestObservedWallTime.toString(),
            )
    }
}

@Entity(tableName = "focus_revision", indices = [Index("clockEpochId")])
internal data class FocusRevisionRecord(
    val clockEpochId: Long,
    val effectiveAt: String,
    // Null means Focus has no configured rules.
    val snapshot: String?,
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
) {
    fun toDomain() = FocusRevision(id, clockEpochId, Instant.parse(effectiveAt))
}

@Dao
internal interface DigestClockDao {
    @Query("DELETE FROM digest_clock_checkpoint")
    suspend fun clearCheckpoint()

    @Query("DELETE FROM focus_revision")
    suspend fun clearRevisions()

    @Query("SELECT * FROM digest_clock_checkpoint WHERE singletonId = 1")
    suspend fun checkpoint(): DigestClockRecord?

    @Upsert
    suspend fun saveCheckpoint(checkpoint: DigestClockRecord)

    @Query("SELECT * FROM focus_revision ORDER BY id DESC LIMIT 1")
    suspend fun latestRevision(): FocusRevisionRecord?

    @Query("SELECT * FROM focus_revision WHERE clockEpochId = :epochId")
    suspend fun revisionsInEpoch(epochId: Long): List<FocusRevisionRecord>

    @Insert
    suspend fun insertRevision(revision: FocusRevisionRecord)
}
