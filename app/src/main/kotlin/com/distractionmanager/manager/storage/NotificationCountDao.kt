package com.distractionmanager.manager.storage

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Entity(
    tableName = "notification_daily",
    primaryKeys = ["localEpochDay", "sourcePackage", "profileId"],
)
internal data class DailyNotificationCountRecord(
    val sourcePackage: String,
    val profileId: Long,
    val localEpochDay: Long,
    val observed: Long,
    val leftToAndroid: Long,
    val confirmedHeld: Long,
) {
    init {
        require(sourcePackage.isNotBlank() && profileId >= 0) { "A notification count needs a scoped app" }
        require(observed >= 0 && leftToAndroid in 0..observed && confirmedHeld in 0..(observed - leftToAndroid)) {
            "Notification outcomes must fit within observed notifications"
        }
    }
}

@Entity(tableName = "notification_count_checkpoint")
internal data class NotificationCountCheckpointRecord(
    val revision: Long,
    @PrimaryKey val id: Int = 1,
) {
    init {
        require(revision > 0 && id == 1)
    }
}

@Dao
internal interface NotificationCountDao {
    @Query("SELECT revision FROM notification_count_checkpoint WHERE id = 1")
    suspend fun revision(): Long?

    @Query(
        """
        SELECT * FROM notification_daily
        WHERE sourcePackage = :sourcePackage AND profileId = :profileId AND localEpochDay = :localEpochDay
        """,
    )
    suspend fun count(
        sourcePackage: String,
        profileId: Long,
        localEpochDay: Long,
    ): DailyNotificationCountRecord?

    @Query(
        """
        SELECT * FROM notification_daily WHERE localEpochDay >= :startInclusive AND localEpochDay < :endExclusive
        ORDER BY localEpochDay, sourcePackage, profileId
        """,
    )
    suspend fun counts(
        startInclusive: Long,
        endExclusive: Long,
    ): List<DailyNotificationCountRecord>

    @Query(
        "SELECT DISTINCT localEpochDay FROM notification_daily WHERE localEpochDay < :today AND observed > 0 ORDER BY localEpochDay DESC",
    )
    fun observedDaysBefore(today: Long): Flow<List<Long>>

    @Upsert
    suspend fun upsertCounts(rows: List<DailyNotificationCountRecord>)

    @Upsert
    suspend fun upsertCheckpoint(checkpoint: NotificationCountCheckpointRecord)

    @Query("DELETE FROM notification_daily")
    suspend fun clearCounts()

    @Query("DELETE FROM notification_daily WHERE localEpochDay < :oldestDay")
    suspend fun pruneCounts(oldestDay: Long)
}
