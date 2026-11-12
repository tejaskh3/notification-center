package com.distractionmanager.manager.digest

import com.distractionmanager.domain.capture.RemovalEvidence
import com.distractionmanager.domain.digest.DigestClockEpoch
import com.distractionmanager.domain.digest.DigestClockReading
import com.distractionmanager.domain.digest.DigestDismissalEvidence
import com.distractionmanager.domain.digest.DigestFocusGate
import com.distractionmanager.domain.digest.DigestHoldKind
import com.distractionmanager.domain.digest.DigestInboxState
import com.distractionmanager.domain.digest.DigestItemCandidate
import com.distractionmanager.domain.digest.DigestOccurrence
import com.distractionmanager.domain.digest.DigestSlotAlias
import com.distractionmanager.domain.digest.DigestSlotSchedule
import com.distractionmanager.domain.digest.FocusHeldDigestPolicy
import com.distractionmanager.manager.storage.DigestClaimResult
import com.distractionmanager.manager.storage.DigestFocusGates
import com.distractionmanager.manager.storage.FocusSource
import com.distractionmanager.manager.storage.ScopedDigestCandidate
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

class DigestDispatchCoordinatorTest {
    private val date = LocalDate.of(2026, 11, 9)
    private val nominalAt = date.atTime(10, 0).toInstant(ZoneOffset.UTC)
    private val state =
        DigestDispatchState(
            schedule = DigestSlotSchedule(true, setOf(9 * 60, 10 * 60, 11 * 60), emptySet()),
            dates = date..date,
            zone = ZoneOffset.UTC,
            clockReading = DigestClockReading(nominalAt, 1000, 1),
            clockEpoch = DigestClockEpoch(1, Instant.EPOCH),
            resumeAfter = null,
            retentionDays = 30,
        )
    private val source = FocusSource("com.example.synthetic", 0)
    private val closedSource = source.copy(profileId = 10)
    private val candidate =
        DigestItemCandidate(
            savedAt = nominalAt.minusSeconds(60),
            expiresAt = nominalAt.plusSeconds(60),
            inboxState = DigestInboxState.ACTIVE_UNREAD,
            alreadyClaimed = false,
            holdKind = DigestHoldKind.ORDINARY_BATCH,
            focusAtCutoff = DigestFocusGate.UNKNOWN,
            focusAtDispatch = DigestFocusGate.UNKNOWN,
            dismissal = DigestDismissalEvidence.ConfirmedAppRemoval,
        )

    @Test
    fun skipsEarlierSlotAndClaimsOnlyIndependentlyConfirmedOrdinaryBatchItems() =
        runBlocking {
            val ledger = FakeLedger()
            val posted = mutableListOf<DigestClaimResult.Ready>()
            val coordinator =
                ledger.coordinator(post = {
                    posted.add(it)
                    DigestPostResult.Requested
                })

            val result =
                coordinator.reconcile({ state }) { due, observedAt, retentionDays ->
                    assertEquals(nominalAt, due.nominalAt)
                    assertEquals(state.now, observedAt)
                    assertEquals(state.retentionDays, retentionDays)
                    mapOf(
                        1L to candidate,
                        2L to
                            candidate.copy(
                                dismissal = DigestDismissalEvidence.Observed(RemovalEvidence.LISTENER_REMOVAL_MATCHED_REQUEST),
                            ),
                        3L to candidate.copy(holdKind = DigestHoldKind.FOCUS_HELD_ORDINARY_BATCH),
                        4L to candidate.copy(savedAt = due.nominalAt),
                        5L to candidate,
                        6L to candidate.copy(dismissal = DigestDismissalEvidence.Unavailable),
                    ).mapValues { (id, item) -> ScopedDigestCandidate(if (id == 5L) closedSource else source, item) }
                }

            assertEquals(listOf(emptySet<Long>(), setOf(1L)), ledger.claimedItems)
            assertEquals(setOf(DigestSlotAlias(date, 9 * 60), DigestSlotAlias(date, 10 * 60)), ledger.aliases)
            assertEquals(listOf(DigestClaimResult.Ready(2L, 1)), posted)
            assertEquals(DigestDispatchOutcome.Committed(DigestPostResult.Requested), result.outcome)
            assertEquals(nominalAt.plusSeconds(3600), result.nextFuture?.nominalAt)
        }

    @Test
    fun explicitFocusPolicyStillRequiresBothFocusGatesAndConfirmedRemoval() =
        runBlocking {
            val ledger = FakeLedger()
            val coordinator =
                ledger.coordinator(
                    focusHeldPolicy = FocusHeldDigestPolicy.INCLUDE_ORDINARY_INSTANT_AND_BATCH,
                    post = { DigestPostResult.Requested },
                )
            val held = candidate.copy(holdKind = DigestHoldKind.FOCUS_HELD_ORDINARY_INSTANT)
            val result =
                coordinator.reconcile({ state }) { _, _, _ ->
                    mapOf(
                        1L to ScopedDigestCandidate(source, held),
                        2L to ScopedDigestCandidate(closedSource, held),
                        3L to ScopedDigestCandidate(source, held.copy(dismissal = DigestDismissalEvidence.Unavailable)),
                    )
                }

            assertEquals(listOf(emptySet<Long>(), setOf(1L)), ledger.claimedItems)
            assertEquals(DigestDispatchOutcome.Committed(DigestPostResult.Requested), result.outcome)
        }

    @Test
    fun knownDenialSkipsDueSlotAndPreservesItemsForNextFutureSlot() =
        runBlocking {
            for (initialDenial in listOf(true, false)) {
                val ledger = FakeLedger()
                val denied = if (initialDenial) DigestPostingGate.CHANNEL_BLOCKED else DigestPostingGate.PERMISSION_DENIED
                var gate = if (initialDenial) denied else DigestPostingGate.ALLOWED
                val posted = mutableListOf<DigestClaimResult.Ready>()
                val coordinator =
                    ledger.coordinator(canPost = { gate }, post = {
                        posted.add(it)
                        DigestPostResult.Requested
                    })
                val backlog = mapOf(1L to ScopedDigestCandidate(source, candidate.copy(expiresAt = nominalAt.plusSeconds(7200))))
                val blocked =
                    coordinator.reconcile({ state }) { _, _, _ ->
                        assertFalse(initialDenial)
                        gate = denied
                        backlog
                    }
                assertEquals(DigestDispatchOutcome.Blocked(denied), blocked.outcome)
                assertEquals(nominalAt.plusSeconds(3600), blocked.nextFuture?.nominalAt)
                assertEquals(setOf(DigestSlotAlias(date, 9 * 60), DigestSlotAlias(date, 10 * 60)), ledger.aliases)
                assertEquals(listOf(emptySet<Long>(), emptySet()), ledger.claimedItems)
                assertTrue(posted.isEmpty())

                gate = DigestPostingGate.ALLOWED
                val recovery = coordinator.reconcile({ state }) { _, _, _ -> error("A skipped slot must not be replayed") }
                assertEquals(DigestDispatchOutcome.NoDueSlot, recovery.outcome)
                assertTrue(posted.isEmpty())

                val next =
                    state.copy(
                        clockReading = state.clockReading.copy(wallTime = nominalAt.plusSeconds(3600), elapsedRealtimeMillis = 3_601_000),
                    )
                val later = coordinator.reconcile({ next }) { _, _, _ -> backlog }
                assertEquals(DigestDispatchOutcome.Committed(DigestPostResult.Requested), later.outcome)
                assertEquals(listOf(DigestClaimResult.Ready(3L, 1)), posted)
                assertEquals(setOf(1L), ledger.claimedItems.last())
            }
        }

    @Test
    fun observedPostingRecoveryWaitsForNextFutureSlot() =
        runBlocking {
            val ledger = FakeLedger()
            val recoveredAt = nominalAt.plusSeconds(15)
            var gate = DigestPostingGate.PERMISSION_DENIED
            var wasDenied = false
            var recovery: Instant? = null
            val coordinator =
                ledger.coordinator(
                    canPost = { gate },
                    recordPostingGate = { observed, at ->
                        if (observed == DigestPostingGate.ALLOWED && wasDenied) recovery = at
                        wasDenied = observed != DigestPostingGate.ALLOWED
                        recovery
                    },
                    post = { DigestPostResult.Requested },
                )
            val beforeSlot = state.copy(clockReading = state.clockReading.copy(wallTime = nominalAt.minusSeconds(1)))
            val blocked = coordinator.reconcile({ beforeSlot }) { _, _, _ -> error("Posting was denied") }
            assertEquals(DigestDispatchOutcome.Blocked(gate), blocked.outcome)
            assertFalse(DigestSlotAlias(date, 10 * 60) in ledger.aliases)

            gate = DigestPostingGate.ALLOWED
            val restored = state.copy(clockReading = state.clockReading.copy(wallTime = recoveredAt))
            val resumed = coordinator.reconcile({ restored }) { _, _, _ -> error("Recovery must skip the overdue slot") }
            assertEquals(DigestDispatchOutcome.NoDueSlot, resumed.outcome)
            assertEquals(nominalAt.plusSeconds(3600), resumed.nextFuture?.nominalAt)

            val next = state.copy(clockReading = state.clockReading.copy(wallTime = nominalAt.plusSeconds(3600)))
            val backlog = candidate.copy(expiresAt = nominalAt.plusSeconds(7200))
            val dispatched = coordinator.reconcile({ next }) { _, _, _ -> mapOf(1L to ScopedDigestCandidate(source, backlog)) }
            assertEquals(DigestDispatchOutcome.Committed(DigestPostResult.Requested), dispatched.outcome)
            assertEquals(setOf(1L), ledger.claimedItems.last())
        }

    @Test
    fun failureBeforeCommitRetriesButFailureAfterCommitDoesNotRepost() =
        runBlocking {
            val ledger = FakeLedger()
            var failBeforeCommit = true
            var postCalls = 0
            ledger.beforeCommit = { ids -> if (ids.isNotEmpty() && failBeforeCommit) throw IOException("Synthetic claim failure") }
            val coordinator =
                ledger.coordinator(post = {
                    postCalls++
                    throw IOException("Synthetic interruption after claim")
                })

            suspend fun dispatch() = coordinator.reconcile({ state }) { _, _, _ -> mapOf(1L to ScopedDigestCandidate(source, candidate)) }

            val before = runCatching { dispatch() }
            assertTrue(before.exceptionOrNull() is IOException)
            assertFalse(DigestSlotAlias(date, 10 * 60) in ledger.aliases)
            assertEquals(0, postCalls)

            failBeforeCommit = false
            val after = runCatching { dispatch() }
            assertTrue(after.exceptionOrNull() is IOException)
            assertTrue(DigestSlotAlias(date, 10 * 60) in ledger.aliases)
            assertEquals(1, postCalls)

            assertEquals(DigestDispatchOutcome.NoDueSlot, dispatch().outcome)
            assertEquals(1, postCalls)
        }

    @Test
    fun concurrentWakeupsAndResetObserveTheSameClaimAndPostBoundary() =
        runBlocking {
            val mutex = Mutex()
            val ledger = FakeLedger()
            val claimEntered = CompletableDeferred<Unit>()
            val releaseClaim = CompletableDeferred<Unit>()
            ledger.beforeCommit = { ids ->
                if (ids.isNotEmpty()) {
                    claimEntered.complete(Unit)
                    releaseClaim.await()
                }
            }
            val operations = mutableListOf<String>()
            var active = true
            val coordinator =
                ledger.coordinator(mutex, post = {
                    operations.add("post")
                    DigestPostResult.Requested
                })
            val first = async { coordinator.reconcile({ state }) { _, _, _ -> mapOf(1L to ScopedDigestCandidate(source, candidate)) } }
            claimEntered.await()
            val duplicate =
                async(start = CoroutineStart.UNDISPATCHED) {
                    coordinator.reconcile({ state.takeIf { active } }) { _, _, _ -> error("Duplicate dispatch read candidates") }
                }
            val reset =
                async(start = CoroutineStart.UNDISPATCHED) {
                    mutex.withLock {
                        active = false
                        ledger.aliases.clear()
                        operations.add("reset")
                    }
                }

            assertFalse(reset.isCompleted)
            releaseClaim.complete(Unit)
            assertEquals(DigestDispatchOutcome.Committed(DigestPostResult.Requested), first.await().outcome)
            assertEquals(DigestDispatchOutcome.NoDueSlot, duplicate.await().outcome)
            reset.await()
            assertEquals(listOf("post", "reset"), operations)
            assertEquals(
                DigestDispatchOutcome.Inactive,
                coordinator.reconcile({ state.takeIf { active } }) { _, _, _ -> error("Stale wakeup read candidates") }.outcome,
            )
        }

    private inner class FakeLedger {
        val aliases = mutableSetOf<DigestSlotAlias>()
        val claimedItems = mutableListOf<Set<Long>>()
        var beforeCommit: suspend (Set<Long>) -> Unit = {}

        fun coordinator(
            mutex: Mutex = Mutex(),
            canPost: () -> DigestPostingGate = { DigestPostingGate.ALLOWED },
            post: (DigestClaimResult.Ready) -> DigestPostResult = { error("Unexpected post") },
            recordPostingGate: (DigestPostingGate, Instant) -> Instant? = { _, _ -> null },
            focusHeldPolicy: FocusHeldDigestPolicy = FocusHeldDigestPolicy.INBOX_ONLY,
        ) = DigestDispatchCoordinator(
            mutex,
            { _, _ -> aliases.toSet() },
            { sources, _, _ ->
                sources.associateWith { source ->
                    DigestFocusGates(
                        DigestFocusGate.OPEN,
                        if (source == closedSource) DigestFocusGate.CLOSED else DigestFocusGate.OPEN,
                    )
                }
            },
            ::claim,
            canPost,
            post,
            recordPostingGate,
            focusHeldPolicy,
        )

        private suspend fun claim(
            occurrence: DigestOccurrence,
            itemIds: Set<Long>,
            dispatchAt: Instant,
            retentionDays: Int,
        ): DigestClaimResult {
            assertTrue(dispatchAt >= occurrence.nominalAt)
            assertEquals(30, retentionDays)
            if (occurrence.aliases.any { it in aliases }) return DigestClaimResult.AlreadyResolved
            beforeCommit(itemIds)
            aliases.addAll(occurrence.aliases)
            claimedItems.add(itemIds)
            return if (itemIds.isEmpty()) {
                DigestClaimResult.Empty
            } else {
                DigestClaimResult.Ready(claimedItems.size.toLong(), itemIds.size)
            }
        }
    }
}
