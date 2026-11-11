package com.distractionmanager.manager.storage

import androidx.room.withTransaction
import com.distractionmanager.domain.usage.DeviceDailyUsage
import com.distractionmanager.domain.usage.DeviceUsageCheckpoint
import com.distractionmanager.domain.usage.DeviceUsageSessions
import com.distractionmanager.domain.usage.ForegroundCheckpoint
import com.distractionmanager.domain.usage.ForegroundSessions
import com.distractionmanager.domain.usage.ScreenState
import com.distractionmanager.domain.usage.UsageActivity
import com.distractionmanager.domain.usage.UsageCollectionObservation
import com.distractionmanager.domain.usage.UsageCollectionResult
import com.distractionmanager.domain.usage.UsageHour
import com.distractionmanager.domain.usage.UsageInterval
import com.distractionmanager.domain.usage.aggregateDeviceUsageDays
import com.distractionmanager.domain.usage.aggregateForegroundUsage
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

internal data class UsageStoreState(
    val revision: Long,
    val observation: UsageCollectionObservation?,
    val foreground: ForegroundCheckpoint?,
    val device: DeviceUsageCheckpoint? = null,
)

internal enum class UsageWriteResult { APPLIED, STALE, OVERLAP }

internal data class UsageHourTotals(
    val coverage: Map<UsageHour, Duration>,
    val apps: List<UsageAppTotals>,
    val device: Map<LocalDate, DeviceDailyUsage> = emptyMap(),
)

internal data class UsageAppTotals(
    val hour: UsageHour,
    val packageName: String,
    val foreground: Duration,
    val launches: Long,
)

internal class UsageStore(
    private val database: ManagerDatabase,
) {
    private val dao = database.usageDao()

    suspend fun readState(): UsageStoreState =
        database.withTransaction {
            val record = dao.checkpoint()
            val observation = record?.observation()
            val foreground =
                if (record?.hasForegroundState == true && observation != null) {
                    val activities =
                        dao.checkpointActivities().mapTo(mutableSetOf()) {
                            UsageActivity(it.packageName, it.className.ifEmpty { null })
                        }
                    ForegroundCheckpoint(observation.wallTime, activities)
                } else {
                    null
                }
            val device =
                if (observation != null) {
                    record?.screenInteractive?.let { interactive ->
                        val state = if (interactive) ScreenState.INTERACTIVE else ScreenState.NON_INTERACTIVE
                        DeviceUsageCheckpoint(observation.wallTime, state)
                    }
                } else {
                    null
                }
            UsageStoreState(record?.revision ?: 0, observation, foreground, device)
        }

    /** Commit one revision. A retry with the same revision cannot insert the window twice. */
    suspend fun record(
        expectedRevision: Long,
        result: UsageCollectionResult,
        sessions: ForegroundSessions? = null,
        deviceSessions: DeviceUsageSessions? = null,
    ): UsageWriteResult =
        database.withTransaction {
            val current = dao.checkpoint()
            if ((current?.revision ?: 0) != expectedRevision) return@withTransaction UsageWriteResult.STALE

            val checkpoint = result.checkpoint
            val window = result.coveredWindow
            if (window == null) {
                require(sessions == null && deviceSessions == null) { "Uncovered observations cannot commit usage sessions" }
            } else {
                requireNotNull(checkpoint)
                requireNotNull(sessions)
                require(checkpoint.wallTime == window.endExclusive && sessions.checkpoint.coveredUntil == window.endExclusive)
                val previous = requireNotNull(current?.observation())
                require(previous.wallTime == window.start && previous.zone == checkpoint.zone && previous.bootCount == checkpoint.bootCount)

                val startMillis = window.start.exactEpochMillis()
                val endMillis = window.endExclusive.exactEpochMillis()
                if (dao.overlaps(startMillis, endMillis)) return@withTransaction UsageWriteResult.OVERLAP
                insertWindow(window, checkpoint.zone, sessions, startMillis, endMillis)
                if (deviceSessions != null) {
                    val days = aggregateDeviceUsageDays(window, deviceSessions, checkpoint.zone)
                    dao.insertDeviceDays(
                        days.map { (date, day) ->
                            UsageDeviceDayRecord(
                                startMillis,
                                date.toEpochDay(),
                                day.eventCoverage.toMillis(),
                                day.screenStateCoverage.toMillis(),
                                day.interactiveTime.toMillis(),
                                day.observedUnlocks,
                            )
                        },
                    )
                }
            }

            require(checkpoint == null || checkpoint.accessVerified && checkpoint.bootCount != null)
            dao.upsertCheckpoint(
                UsageCheckpointRecord(
                    revision = Math.incrementExact(expectedRevision),
                    wallTimeMillis = checkpoint?.wallTime?.exactEpochMillis(),
                    elapsedRealtimeMillis = checkpoint?.elapsedRealtimeMillis,
                    bootCount = checkpoint?.bootCount,
                    zoneId = checkpoint?.zone?.id,
                    hasForegroundState = sessions != null,
                    screenInteractive = deviceSessions?.checkpoint?.screenState?.let { it == ScreenState.INTERACTIVE },
                ),
            )
            dao.clearCheckpointActivities()
            val activities =
                sessions?.checkpoint?.activeActivities.orEmpty().map {
                    require(it.className?.isNotEmpty() != false) { "An unknown activity class must be null" }
                    UsageCheckpointActivityRecord(packageName = it.packageName, className = it.className.orEmpty())
                }
            dao.insertCheckpointActivities(activities)
            UsageWriteResult.APPLIED
        }

    suspend fun totals(
        firstDate: LocalDate,
        lastDateInclusive: LocalDate,
        zone: ZoneId? = null,
    ): UsageHourTotals =
        database.withTransaction {
            require(firstDate <= lastDateInclusive)
            val firstDay = firstDate.toEpochDay()
            val lastDay = lastDateInclusive.toEpochDay()
            val coverage =
                dao.coverageTotals(firstDay, lastDay, zone?.id).associate {
                    usageHour(it.epochDay, it.hour, it.offsetSeconds) to Duration.ofMillis(it.coveredMillis)
                }
            val apps =
                dao.appHourTotals(firstDay, lastDay, zone?.id).map {
                    UsageAppTotals(
                        usageHour(it.epochDay, it.hour, it.offsetSeconds),
                        it.packageName,
                        Duration.ofMillis(it.foregroundMillis),
                        it.launches,
                    )
                }
            UsageHourTotals(coverage, apps, deviceTotals(firstDate, lastDateInclusive, zone))
        }

    suspend fun deviceTotals(
        firstDate: LocalDate,
        lastDateInclusive: LocalDate,
        zone: ZoneId? = null,
    ): Map<LocalDate, DeviceDailyUsage> {
        require(firstDate <= lastDateInclusive)
        return dao.deviceDayTotals(firstDate.toEpochDay(), lastDateInclusive.toEpochDay(), zone?.id).associate {
            LocalDate.ofEpochDay(it.epochDay) to
                DeviceDailyUsage(
                    Duration.ofMillis(it.eventCoverageMillis),
                    Duration.ofMillis(it.screenStateCoverageMillis),
                    Duration.ofMillis(it.interactiveMillis),
                    it.observedUnlocks,
                )
        }
    }

    suspend fun observedPackages(
        firstDate: LocalDate,
        lastDateInclusive: LocalDate,
    ): List<String> {
        require(firstDate <= lastDateInclusive)
        return dao.observedPackages(firstDate.toEpochDay(), lastDateInclusive.toEpochDay())
    }

    private suspend fun insertWindow(
        window: UsageInterval,
        zone: ZoneId,
        sessions: ForegroundSessions,
        startMillis: Long,
        endMillis: Long,
    ) {
        val usage = aggregateForegroundUsage(window, listOf(window), sessions.spans, zone)
        val launches =
            sessions.launches
                .groupingBy { launch ->
                    require(launch.at >= window.start && launch.at < window.endExclusive)
                    val local = launch.at.atZone(zone)
                    launch.packageName to UsageHour(local.toLocalDate(), local.hour, local.offset)
                }.eachCount()
        val foreground =
            usage.foregroundByPackage
                .flatMap { (packageName, hours) ->
                    hours.map { (hour, duration) -> (packageName to hour) to duration }
                }.toMap()

        dao.insertWindow(UsageWindowRecord(startMillis, endMillis, zone.id))
        dao.insertCoverage(
            usage.coverageByHour.map { (hour, duration) ->
                UsageHourCoverageRecord(startMillis, hour.date.toEpochDay(), hour.hour, hour.offset.totalSeconds, duration.toMillis())
            },
        )
        dao.insertAppHours(
            (foreground.keys + launches.keys).map { key ->
                val (packageName, hour) = key
                UsageAppHourRecord(
                    startMillis,
                    hour.date.toEpochDay(),
                    hour.hour,
                    hour.offset.totalSeconds,
                    packageName,
                    foreground[key]?.toMillis() ?: 0,
                    launches[key]?.toLong() ?: 0,
                )
            },
        )
    }
}

private fun UsageCheckpointRecord.observation(): UsageCollectionObservation? =
    wallTimeMillis?.let {
        UsageCollectionObservation(
            wallTime = Instant.ofEpochMilli(it),
            elapsedRealtimeMillis = requireNotNull(elapsedRealtimeMillis),
            bootCount = requireNotNull(bootCount),
            zone = ZoneId.of(requireNotNull(zoneId)),
            accessVerified = true,
        )
    }

private fun usageHour(
    epochDay: Long,
    hour: Int,
    offsetSeconds: Int,
): UsageHour = UsageHour(LocalDate.ofEpochDay(epochDay), hour, ZoneOffset.ofTotalSeconds(offsetSeconds))

private fun Instant.exactEpochMillis(): Long =
    toEpochMilli().also { require(Instant.ofEpochMilli(it) == this) { "Usage samples use millisecond timestamps" } }
