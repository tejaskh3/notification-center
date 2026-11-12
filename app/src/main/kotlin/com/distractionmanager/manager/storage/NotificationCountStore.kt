package com.distractionmanager.manager.storage

import com.distractionmanager.domain.capture.NotificationCountSource
import com.distractionmanager.domain.capture.ObservedNotificationCount
import com.distractionmanager.domain.digest.DigestDismissalEvidence
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.LocalDate

internal sealed interface NotificationCountOutcome {
    data object LeftToAndroid : NotificationCountOutcome

    data class Removal(
        val saved: Boolean,
        val evidence: DigestDismissalEvidence,
    ) : NotificationCountOutcome
}

internal data class NotificationCountOutcomeIncrement(
    val source: NotificationCountSource,
    val firstObservedDate: LocalDate,
    val count: Int,
    val outcome: NotificationCountOutcome,
) {
    init {
        require(count > 0)
    }
}

internal data class NotificationCountSnapshot(
    val revision: Long,
    val rows: List<DailyNotificationCountRecord>,
)

internal enum class NotificationCountWriteResult {
    APPLIED,
    STALE,
}

internal class NotificationCountStore(
    private val database: ManagerDatabase,
) {
    private val dao = database.notificationCountDao()

    suspend fun snapshot(
        startInclusive: LocalDate,
        endExclusive: LocalDate,
    ): NotificationCountSnapshot {
        require(startInclusive < endExclusive) { "Notification count dates must be ordered" }
        return database.writeTransaction {
            NotificationCountSnapshot(revision(), dao.counts(startInclusive.toEpochDay(), endExclusive.toEpochDay()))
        }
    }

    fun observeDailyCounts(date: LocalDate): Flow<List<DailyNotificationCountRecord>> =
        database.invalidationTracker.createFlow("notification_daily").map {
            val day = date.toEpochDay()
            dao.counts(day, day + 1)
        }

    fun observePastDays(today: LocalDate): Flow<List<Long>> = dao.observedDaysBefore(today.toEpochDay())

    suspend fun revision(): Long = dao.revision() ?: 0

    /**
     * Pass reducer increments once with the revision used to prepare them. Reusing that revision
     * after a committed write or reset is stale. Do not attach a newer revision to old increments.
     * Outcomes must be emitted once per underlying event across successful revisions. This
     * checkpoint orders aggregate writes and does not persist the reducer's identity state.
     */
    suspend fun record(
        expectedRevision: Long,
        observed: List<ObservedNotificationCount>,
        outcomes: List<NotificationCountOutcomeIncrement> = emptyList(),
    ): NotificationCountWriteResult =
        database.writeTransaction {
            val currentRevision = revision()
            if (currentRevision != expectedRevision) return@writeTransaction NotificationCountWriteResult.STALE
            val pending = mutableMapOf<CountDay, DailyNotificationCountRecord>()

            suspend fun current(day: CountDay): DailyNotificationCountRecord =
                pending[day] ?: dao.count(day.source.packageName, day.source.profileId, day.localEpochDay)
                    ?: DailyNotificationCountRecord(day.source.packageName, day.source.profileId, day.localEpochDay, 0, 0, 0)

            for (increment in observed) {
                require(increment.count > 0)
                val day = CountDay(increment.source, increment.firstObservedDate.toEpochDay())
                val row = current(day)
                pending[day] = row.copy(observed = Math.addExact(row.observed, increment.count.toLong()))
            }
            for (increment in outcomes) {
                val day = CountDay(increment.source, increment.firstObservedDate.toEpochDay())
                val updated =
                    when (val outcome = increment.outcome) {
                        NotificationCountOutcome.LeftToAndroid -> {
                            val row = current(day)
                            row.copy(leftToAndroid = Math.addExact(row.leftToAndroid, increment.count.toLong()))
                        }
                        is NotificationCountOutcome.Removal -> {
                            if (!outcome.saved || outcome.evidence != DigestDismissalEvidence.ConfirmedAppRemoval) continue
                            val row = current(day)
                            row.copy(confirmedHeld = Math.addExact(row.confirmedHeld, increment.count.toLong()))
                        }
                    }
                pending[day] = updated
            }
            dao.upsertCounts(pending.values.toList())
            advanceRevision(currentRevision)
            NotificationCountWriteResult.APPLIED
        }

    suspend fun clearForReset() {
        database.writeTransaction {
            val currentRevision = revision()
            dao.clearCounts()
            advanceRevision(currentRevision)
        }
    }

    private suspend fun advanceRevision(currentRevision: Long) {
        dao.upsertCheckpoint(NotificationCountCheckpointRecord(Math.incrementExact(currentRevision)))
    }

    private data class CountDay(
        val source: NotificationCountSource,
        val localEpochDay: Long,
    )
}
