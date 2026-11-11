package com.distractionmanager.manager.usage

import android.content.Context
import com.distractionmanager.domain.usage.DeviceUsageSessions
import com.distractionmanager.domain.usage.ForegroundEvent
import com.distractionmanager.domain.usage.ForegroundSessions
import com.distractionmanager.domain.usage.UsageCollectionObservation
import com.distractionmanager.domain.usage.UsageCollectionResult
import com.distractionmanager.domain.usage.UsageInterval
import com.distractionmanager.domain.usage.finishUsageCollection
import com.distractionmanager.domain.usage.planUsageCollection
import com.distractionmanager.domain.usage.reduceDeviceUsageSessions
import com.distractionmanager.domain.usage.reduceForegroundSessions
import com.distractionmanager.manager.storage.UsageStore
import com.distractionmanager.manager.storage.UsageStoreState
import com.distractionmanager.manager.storage.UsageWriteResult
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.Duration

internal enum class UsageRefreshResult {
    COLLECTED,
    BASELINED,
    UNAVAILABLE,
    UNCHANGED,
    STALE,
}

internal class UsageCollector(
    private val observe: () -> UsageCollectionObservation,
    private val query: (UsageInterval) -> UsageEventRead,
    private val readState: suspend () -> UsageStoreState,
    private val record: suspend (Long, UsageCollectionResult, ForegroundSessions?, DeviceUsageSessions?) -> UsageWriteResult,
    private val io: CoroutineDispatcher,
) {
    private val refreshMutex = Mutex()

    suspend fun refresh(knownGapSinceCheckpoint: Boolean = false): UsageRefreshResult =
        withContext(io) {
            refreshMutex.withLock {
                val previous = readState()
                val current = observe()
                ensureActive()
                if (!knownGapSinceCheckpoint && current == previous.observation) return@withLock UsageRefreshResult.UNCHANGED
                val plan =
                    planUsageCollection(
                        previous.observation,
                        current,
                        knownGapSinceCheckpoint,
                        maximumInterval,
                        allowedClockSkew,
                    )
                val window = plan.readWindow
                if (window == null) {
                    val baseline = finishUsageCollection(plan, readSucceeded = false)
                    val status = if (baseline.checkpoint == null) UsageRefreshResult.UNAVAILABLE else UsageRefreshResult.BASELINED
                    return@withLock write(previous.revision, baseline, status)
                }

                val read = query(window)
                ensureActive()
                if (read !is UsageEventRead.Observed ||
                    read.events.any { it is ForegroundEvent.Startup || it is ForegroundEvent.Shutdown } ||
                    !isContinuousAfterRead(current, observe())
                ) {
                    return@withLock write(
                        previous.revision,
                        finishUsageCollection(plan, readSucceeded = false),
                        UsageRefreshResult.UNAVAILABLE,
                    )
                }

                val sessions = reduceForegroundSessions(window, read.events, previous.foreground)
                val deviceSessions = reduceDeviceUsageSessions(window, read.deviceEvents, previous.device)
                val completed = finishUsageCollection(plan, readSucceeded = true)
                when (record(previous.revision, completed, sessions, deviceSessions)) {
                    UsageWriteResult.APPLIED -> UsageRefreshResult.COLLECTED
                    UsageWriteResult.STALE -> UsageRefreshResult.STALE
                    UsageWriteResult.OVERLAP ->
                        write(
                            previous.revision,
                            UsageCollectionResult(null, completed.checkpoint),
                            UsageRefreshResult.BASELINED,
                        )
                }
            }
        }

    private suspend fun write(
        revision: Long,
        baseline: UsageCollectionResult,
        status: UsageRefreshResult,
    ): UsageRefreshResult =
        when (record(revision, baseline, null, null)) {
            UsageWriteResult.APPLIED -> status
            UsageWriteResult.STALE -> UsageRefreshResult.STALE
            UsageWriteResult.OVERLAP -> error("A baseline has no coverage window")
        }

    private fun isContinuousAfterRead(
        before: UsageCollectionObservation,
        after: UsageCollectionObservation,
    ): Boolean {
        if (!after.accessVerified || after.bootCount != before.bootCount || after.zone != before.zone) return false
        val wallAdvance = Duration.between(before.wallTime, after.wallTime)
        val elapsedAdvance = Duration.ofMillis(after.elapsedRealtimeMillis - before.elapsedRealtimeMillis)
        return !wallAdvance.isNegative &&
            !elapsedAdvance.isNegative &&
            wallAdvance.minus(elapsedAdvance).abs() <= allowedClockSkew
    }

    companion object {
        // Leave scheduling slack for a daily read while staying within Android's recent event history.
        private val maximumInterval = Duration.ofHours(36)
        private val allowedClockSkew = Duration.ofSeconds(1)

        fun create(
            context: Context,
            store: UsageStore,
        ): UsageCollector {
            val reader = AndroidUsageEventReader(context)
            return UsageCollector(reader::observe, reader::query, store::readState, store::record, Dispatchers.IO)
        }
    }
}
