package com.distractionmanager.manager.usage

import com.distractionmanager.domain.usage.DeviceUsageCheckpoint
import com.distractionmanager.domain.usage.DeviceUsageEvent
import com.distractionmanager.domain.usage.DeviceUsageSessions
import com.distractionmanager.domain.usage.ForegroundCheckpoint
import com.distractionmanager.domain.usage.ForegroundEvent
import com.distractionmanager.domain.usage.ForegroundSessions
import com.distractionmanager.domain.usage.ForegroundSpan
import com.distractionmanager.domain.usage.ScreenState
import com.distractionmanager.domain.usage.UsageActivity
import com.distractionmanager.domain.usage.UsageCollectionObservation
import com.distractionmanager.domain.usage.UsageCollectionResult
import com.distractionmanager.domain.usage.UsageInterval
import com.distractionmanager.manager.storage.UsageStoreState
import com.distractionmanager.manager.storage.UsageWriteResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset

class UsageCollectorTest {
    private val start = Instant.parse("2026-11-11T09:00:00Z")
    private val activity = UsageActivity("com.example.synthetic", "Activity")
    private val startObservation = observation(0)
    private val endObservation = observation(15)
    private val window = UsageInterval(start, endObservation.wallTime)

    @Test
    fun establishesFirstBaselineWithoutReadingHistory() =
        runBlocking {
            val fixture = Fixture(UsageStoreState(0, null, null), startObservation)
            assertEquals(UsageRefreshResult.BASELINED, fixture.collector.refresh())
            assertTrue(fixture.queries.isEmpty())
            assertEquals(Write(0, UsageCollectionResult(null, startObservation), null), fixture.writes.single())
        }

    @Test
    fun successfulReadContinuesAnAdjacentForegroundSession() =
        runBlocking {
            val fixture = Fixture(activeCheckpoint(), endObservation, endObservation)
            val pausedAt = start.plusSeconds(5)
            fixture.read = UsageEventRead.Observed(listOf(ForegroundEvent.Paused(pausedAt, activity)))

            assertEquals(UsageRefreshResult.COLLECTED, fixture.collector.refresh())
            assertEquals(window, fixture.queries.single())
            assertEquals(
                Write(
                    7,
                    UsageCollectionResult(window, endObservation),
                    ForegroundSessions(
                        listOf(ForegroundSpan(activity.packageName, UsageInterval(start, pausedAt))),
                        emptyList(),
                        ForegroundCheckpoint(endObservation.wallTime, emptySet()),
                    ),
                    DeviceUsageSessions(null, emptyList(), emptySet(), DeviceUsageCheckpoint(endObservation.wallTime, null)),
                ),
                fixture.writes.single(),
            )
        }

    @Test
    fun carriesVerifiedDeviceStateAndWritesUnlocksWithTheForegroundBatch() =
        runBlocking {
            val previousDevice = DeviceUsageCheckpoint(start, ScreenState.INTERACTIVE)
            val fixture = Fixture(activeCheckpoint().copy(device = previousDevice), endObservation, endObservation)
            val screenOffAt = start.plusSeconds(5)
            val unlockedAt = start.plusSeconds(3)
            fixture.read =
                UsageEventRead.Observed(
                    emptyList(),
                    listOf(
                        DeviceUsageEvent.ScreenChanged(screenOffAt, ScreenState.NON_INTERACTIVE),
                        DeviceUsageEvent.KeyguardHidden(unlockedAt),
                    ),
                )

            assertEquals(UsageRefreshResult.COLLECTED, fixture.collector.refresh())
            assertEquals(
                DeviceUsageSessions(
                    window,
                    listOf(UsageInterval(start, screenOffAt)),
                    setOf(unlockedAt),
                    DeviceUsageCheckpoint(endObservation.wallTime, ScreenState.NON_INTERACTIVE),
                ),
                fixture.writes.single().device,
            )
        }

    @Test
    fun unavailableReadClearsCheckpointAndRequiresNewBaseline() =
        runBlocking {
            val fixture = Fixture(activeCheckpoint(), endObservation, observation(30))
            fixture.read = UsageEventRead.Unavailable.QUERY_UNAVAILABLE

            assertEquals(UsageRefreshResult.UNAVAILABLE, fixture.collector.refresh())
            assertEquals(Write(7, UsageCollectionResult(null, null), null), fixture.writes.single())
            fixture.state = UsageStoreState(8, null, null)
            assertEquals(UsageRefreshResult.BASELINED, fixture.collector.refresh())
            assertEquals(Write(8, UsageCollectionResult(null, observation(30)), null), fixture.writes.last())
            assertEquals(listOf(window), fixture.queries)
        }

    @Test
    fun revokedAccessDiscardsEventsFromAnOtherwiseSuccessfulRead() =
        runBlocking {
            val fixture = Fixture(activeCheckpoint(), endObservation, endObservation.copy(accessVerified = false))

            assertEquals(UsageRefreshResult.UNAVAILABLE, fixture.collector.refresh())
            assertEquals(window, fixture.queries.single())
            assertEquals(Write(7, UsageCollectionResult(null, null), null), fixture.writes.single())
        }

    @Test
    fun clockOrBootDiscontinuityDuringReadClearsCheckpoint() =
        runBlocking {
            val discontinuities =
                listOf(
                    endObservation.copy(wallTime = start),
                    endObservation.copy(bootCount = 2),
                    endObservation.copy(zone = ZoneOffset.ofHours(2)),
                )
            for (afterRead in discontinuities) {
                val fixture = Fixture(activeCheckpoint(), endObservation, afterRead)
                assertEquals(UsageRefreshResult.UNAVAILABLE, fixture.collector.refresh())
                assertEquals(Write(7, UsageCollectionResult(null, null), null), fixture.writes.single())
            }
        }

    @Test
    fun reportedGapSeedsAReplacementBaselineWithoutCarryingForeground() =
        runBlocking {
            val fixture = Fixture(activeCheckpoint(), endObservation)

            assertEquals(UsageRefreshResult.BASELINED, fixture.collector.refresh(knownGapSinceCheckpoint = true))
            assertTrue(fixture.queries.isEmpty())
            assertEquals(Write(7, UsageCollectionResult(null, endObservation), null), fixture.writes.single())
        }

    @Test
    fun rollbackOverlapAdvancesOnlyTheBaseline() =
        runBlocking {
            val fixture = Fixture(activeCheckpoint(), endObservation, endObservation)
            fixture.results.add(UsageWriteResult.OVERLAP)

            assertEquals(UsageRefreshResult.BASELINED, fixture.collector.refresh())
            assertEquals(
                window,
                fixture.writes
                    .first()
                    .result.coveredWindow,
            )
            assertEquals(Write(7, UsageCollectionResult(null, endObservation), null), fixture.writes.last())
            assertEquals(2, fixture.writes.size)
        }

    @Test
    fun staleResultDoesNotRebaseOnAConcurrentWrite() =
        runBlocking {
            val fixture = Fixture(activeCheckpoint(), endObservation, endObservation)
            fixture.results.add(UsageWriteResult.STALE)

            assertEquals(UsageRefreshResult.STALE, fixture.collector.refresh())
            assertEquals(7L, fixture.writes.single().revision)
        }

    @Test
    fun unchangedObservationPreservesForegroundCheckpoint() =
        runBlocking {
            val fixture = Fixture(activeCheckpoint(), startObservation)
            assertEquals(UsageRefreshResult.UNCHANGED, fixture.collector.refresh())
            assertTrue(fixture.queries.isEmpty())
            assertTrue(fixture.writes.isEmpty())
        }

    @Test
    fun startupEventDisqualifiesTheWindowDespiteMatchingBootSamples() =
        runBlocking {
            val fixture = Fixture(activeCheckpoint(), endObservation)
            fixture.read = UsageEventRead.Observed(listOf(ForegroundEvent.Startup(start.plusSeconds(1))))

            assertEquals(UsageRefreshResult.UNAVAILABLE, fixture.collector.refresh())
            val write = fixture.writes.single()
            assertEquals(UsageCollectionResult(null, null), write.result)
            assertNull(write.sessions)
        }

    private fun observation(seconds: Long): UsageCollectionObservation =
        UsageCollectionObservation(start.plusSeconds(seconds), 10_000 + seconds * 1_000, 1, ZoneOffset.UTC, true)

    private fun activeCheckpoint(): UsageStoreState = UsageStoreState(7, startObservation, ForegroundCheckpoint(start, setOf(activity)))

    private data class Write(
        val revision: Long,
        val result: UsageCollectionResult,
        val sessions: ForegroundSessions?,
        val device: DeviceUsageSessions? = null,
    )

    private class Fixture(
        var state: UsageStoreState,
        vararg observations: UsageCollectionObservation,
    ) {
        val writes = mutableListOf<Write>()
        val queries = mutableListOf<UsageInterval>()
        val results = ArrayDeque<UsageWriteResult>()
        var read: UsageEventRead = UsageEventRead.Observed(emptyList())
        private val samples = ArrayDeque(observations.toList())

        val collector =
            UsageCollector(
                observe = samples::removeFirst,
                query = { window ->
                    queries.add(window)
                    read
                },
                readState = { state },
                record = { revision, result, sessions, device ->
                    writes.add(Write(revision, result, sessions, device))
                    results.removeFirstOrNull() ?: UsageWriteResult.APPLIED
                },
                io = Dispatchers.Unconfined,
            )
    }
}
