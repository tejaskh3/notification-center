package com.distractionmanager.manager.storage

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Upsert

@Entity(tableName = "usage_window", primaryKeys = ["startMillis"])
internal data class UsageWindowRecord(
    val startMillis: Long,
    val endMillis: Long,
    val zoneId: String,
)

@Entity(
    tableName = "usage_hour_coverage",
    primaryKeys = ["windowStartMillis", "epochDay", "hour", "offsetSeconds"],
    foreignKeys = [
        ForeignKey(
            entity = UsageWindowRecord::class,
            parentColumns = ["startMillis"],
            childColumns = ["windowStartMillis"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("epochDay")],
)
internal data class UsageHourCoverageRecord(
    val windowStartMillis: Long,
    val epochDay: Long,
    val hour: Int,
    val offsetSeconds: Int,
    val coveredMillis: Long,
)

@Entity(
    tableName = "usage_app_hour",
    primaryKeys = ["windowStartMillis", "epochDay", "hour", "offsetSeconds", "packageName"],
    foreignKeys = [
        ForeignKey(
            entity = UsageHourCoverageRecord::class,
            parentColumns = ["windowStartMillis", "epochDay", "hour", "offsetSeconds"],
            childColumns = ["windowStartMillis", "epochDay", "hour", "offsetSeconds"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("epochDay")],
)
internal data class UsageAppHourRecord(
    val windowStartMillis: Long,
    val epochDay: Long,
    val hour: Int,
    val offsetSeconds: Int,
    val packageName: String,
    val foregroundMillis: Long,
    val launches: Long,
)

@Entity(
    tableName = "usage_device_day",
    primaryKeys = ["windowStartMillis", "epochDay"],
    foreignKeys = [
        ForeignKey(
            entity = UsageWindowRecord::class,
            parentColumns = ["startMillis"],
            childColumns = ["windowStartMillis"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("epochDay")],
)
internal data class UsageDeviceDayRecord(
    val windowStartMillis: Long,
    val epochDay: Long,
    val eventCoverageMillis: Long,
    val screenStateCoverageMillis: Long,
    val interactiveMillis: Long,
    val observedUnlocks: Long,
)

@Entity(tableName = "usage_checkpoint", primaryKeys = ["id"])
internal data class UsageCheckpointRecord(
    val id: Int = 1,
    val revision: Long,
    val wallTimeMillis: Long?,
    val elapsedRealtimeMillis: Long?,
    val bootCount: Int?,
    val zoneId: String?,
    val hasForegroundState: Boolean,
    val screenInteractive: Boolean? = null,
)

@Entity(
    tableName = "usage_checkpoint_activity",
    primaryKeys = ["checkpointId", "packageName", "className"],
    foreignKeys = [
        ForeignKey(
            entity = UsageCheckpointRecord::class,
            parentColumns = ["id"],
            childColumns = ["checkpointId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
internal data class UsageCheckpointActivityRecord(
    val checkpointId: Int = 1,
    val packageName: String,
    val className: String,
)

internal data class UsageHourCoverageTotal(
    val epochDay: Long,
    val hour: Int,
    val offsetSeconds: Int,
    val coveredMillis: Long,
)

internal data class UsageAppHourTotal(
    val epochDay: Long,
    val hour: Int,
    val offsetSeconds: Int,
    val packageName: String,
    val foregroundMillis: Long,
    val launches: Long,
)

internal data class UsageDeviceDayTotal(
    val epochDay: Long,
    val eventCoverageMillis: Long,
    val screenStateCoverageMillis: Long,
    val interactiveMillis: Long,
    val observedUnlocks: Long,
)

@Dao
internal interface UsageDao {
    @Query("SELECT * FROM usage_checkpoint WHERE id = 1")
    suspend fun checkpoint(): UsageCheckpointRecord?

    @Query("SELECT * FROM usage_checkpoint_activity WHERE checkpointId = 1")
    suspend fun checkpointActivities(): List<UsageCheckpointActivityRecord>

    @Upsert
    suspend fun upsertCheckpoint(checkpoint: UsageCheckpointRecord)

    @Query("DELETE FROM usage_checkpoint_activity WHERE checkpointId = 1")
    suspend fun clearCheckpointActivities()

    // Window coverage and per-app totals are deleted by foreign key cascades.
    @Query("DELETE FROM usage_window")
    suspend fun clearWindows()

    @Query("DELETE FROM usage_window WHERE endMillis <= :cutoffMillis")
    suspend fun pruneWindows(cutoffMillis: Long)

    @Insert
    suspend fun insertCheckpointActivities(activities: List<UsageCheckpointActivityRecord>)

    // With disjoint windows, the latest start before the candidate end is the only possible conflict.
    @Query(
        """
        SELECT COALESCE((
            SELECT endMillis > :startMillis
            FROM usage_window
            WHERE startMillis < :endMillis
            ORDER BY startMillis DESC LIMIT 1
        ), 0)
        """,
    )
    suspend fun overlaps(
        startMillis: Long,
        endMillis: Long,
    ): Boolean

    @Insert
    suspend fun insertWindow(window: UsageWindowRecord)

    @Insert
    suspend fun insertCoverage(coverage: List<UsageHourCoverageRecord>)

    @Insert
    suspend fun insertAppHours(appHours: List<UsageAppHourRecord>)

    @Insert
    suspend fun insertDeviceDays(deviceDays: List<UsageDeviceDayRecord>)

    @Query(
        """
        SELECT epochDay, SUM(eventCoverageMillis) AS eventCoverageMillis,
            SUM(screenStateCoverageMillis) AS screenStateCoverageMillis,
            SUM(interactiveMillis) AS interactiveMillis, SUM(observedUnlocks) AS observedUnlocks
        FROM usage_device_day
        INNER JOIN usage_window ON usage_window.startMillis = usage_device_day.windowStartMillis
        WHERE epochDay >= :firstDay AND epochDay <= :lastDay AND (:zoneId IS NULL OR usage_window.zoneId = :zoneId)
        GROUP BY epochDay
        """,
    )
    suspend fun deviceDayTotals(
        firstDay: Long,
        lastDay: Long,
        zoneId: String? = null,
    ): List<UsageDeviceDayTotal>

    @Query(
        """
        SELECT epochDay, hour, offsetSeconds, SUM(coveredMillis) AS coveredMillis
        FROM usage_hour_coverage
        INNER JOIN usage_window ON usage_window.startMillis = usage_hour_coverage.windowStartMillis
        WHERE epochDay >= :firstDay AND epochDay <= :lastDay AND (:zoneId IS NULL OR usage_window.zoneId = :zoneId)
        GROUP BY epochDay, hour, offsetSeconds
        """,
    )
    suspend fun coverageTotals(
        firstDay: Long,
        lastDay: Long,
        zoneId: String? = null,
    ): List<UsageHourCoverageTotal>

    @Query(
        """
        SELECT epochDay, hour, offsetSeconds, packageName, SUM(foregroundMillis) AS foregroundMillis, SUM(launches) AS launches
        FROM usage_app_hour
        INNER JOIN usage_window ON usage_window.startMillis = usage_app_hour.windowStartMillis
        WHERE epochDay >= :firstDay AND epochDay <= :lastDay AND (:zoneId IS NULL OR usage_window.zoneId = :zoneId)
        GROUP BY epochDay, hour, offsetSeconds, packageName
        """,
    )
    suspend fun appHourTotals(
        firstDay: Long,
        lastDay: Long,
        zoneId: String? = null,
    ): List<UsageAppHourTotal>

    @Query(
        """
        SELECT DISTINCT packageName FROM usage_app_hour
        WHERE epochDay >= :firstDay AND epochDay <= :lastDay
        """,
    )
    suspend fun observedPackages(
        firstDay: Long,
        lastDay: Long,
    ): List<String>
}
