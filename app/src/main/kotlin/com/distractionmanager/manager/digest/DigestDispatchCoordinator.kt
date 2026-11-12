package com.distractionmanager.manager.digest

import com.distractionmanager.domain.digest.DigestClockEpoch
import com.distractionmanager.domain.digest.DigestClockReading
import com.distractionmanager.domain.digest.DigestEligibilityPolicy
import com.distractionmanager.domain.digest.DigestOccurrence
import com.distractionmanager.domain.digest.DigestRemovalPolicy
import com.distractionmanager.domain.digest.DigestSlotAlias
import com.distractionmanager.domain.digest.DigestSlotSchedule
import com.distractionmanager.domain.digest.FocusHeldDigestPolicy
import com.distractionmanager.domain.digest.isDigestItemEligible
import com.distractionmanager.domain.digest.planDigestDispatch
import com.distractionmanager.manager.storage.DigestClaimResult
import com.distractionmanager.manager.storage.DigestClaimStore
import com.distractionmanager.manager.storage.DigestFocusGates
import com.distractionmanager.manager.storage.FocusScheduleStore
import com.distractionmanager.manager.storage.FocusSource
import com.distractionmanager.manager.storage.ScopedDigestCandidate
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

internal data class DigestDispatchState(
    val schedule: DigestSlotSchedule,
    val dates: ClosedRange<LocalDate>,
    val zone: ZoneId,
    val clockReading: DigestClockReading,
    val clockEpoch: DigestClockEpoch,
    val resumeAfter: Instant?,
    val retentionDays: Int,
) {
    val now: Instant get() = clockReading.wallTime
}

internal sealed interface DigestDispatchOutcome {
    data object Inactive : DigestDispatchOutcome

    data object NoDueSlot : DigestDispatchOutcome

    data object AlreadyResolved : DigestDispatchOutcome

    data object Empty : DigestDispatchOutcome

    data class Blocked(
        val gate: DigestPostingGate,
    ) : DigestDispatchOutcome

    data class Committed(
        val postResult: DigestPostResult,
    ) : DigestDispatchOutcome
}

internal data class DigestDispatchResult(
    val outcome: DigestDispatchOutcome,
    val nextFuture: DigestOccurrence?,
)

/**
 * Future wiring must share [mutationMutex] with digest policy edits and reset, including
 * cancellation of owned summaries. Read all dispatch state inside the lock. The Room claim
 * separately orders durable inbox reads, opens, and clears against the eligibility update.
 */
internal class DigestDispatchCoordinator(
    private val mutationMutex: Mutex,
    private val terminalAliases: suspend (LocalDate, LocalDate) -> Set<DigestSlotAlias>,
    private val focusGates: suspend (Set<FocusSource>, DigestDispatchState, DigestOccurrence) -> Map<FocusSource, DigestFocusGates>,
    private val claim: suspend (DigestOccurrence, Set<Long>, Instant, Int) -> DigestClaimResult,
    private val canPost: () -> DigestPostingGate,
    private val post: (DigestClaimResult.Ready) -> DigestPostResult,
    private val recordPostingGate: (DigestPostingGate, Instant) -> Instant? = { _, _ -> null },
    focusHeldPolicy: FocusHeldDigestPolicy = FocusHeldDigestPolicy.INBOX_ONLY,
) {
    constructor(
        mutationMutex: Mutex,
        ledger: DigestClaimStore,
        publisher: AndroidDigestPublisher,
        schedules: FocusScheduleStore,
        recordPostingGate: (DigestPostingGate, Instant) -> Instant? = { _, _ -> null },
    ) : this(
        mutationMutex,
        ledger::terminalAliases,
        { sources, state, due -> schedules.digestGates(sources, state.clockReading, due.nominalAt, state.clockEpoch.id, state.zone) },
        ledger::claim,
        publisher::canPost,
        publisher::post,
        recordPostingGate,
        ledger.focusHeldPolicy,
    )

    /**
     * Return null from [readState] for a stale work generation, Pause, or disabled dispatch.
     * [readCandidates] must supply current rows with evidence for their saved generations.
     * The coordinator evaluates the two Focus gates using each row's scoped source.
     */
    suspend fun reconcile(
        readState: suspend () -> DigestDispatchState?,
        readCandidates: suspend (DigestOccurrence, Instant, Int) -> Map<Long, ScopedDigestCandidate>,
    ): DigestDispatchResult =
        mutationMutex.withLock {
            val state = readState() ?: return@withLock DigestDispatchResult(DigestDispatchOutcome.Inactive, null)
            if (!state.schedule.hasSlots) {
                return@withLock DigestDispatchResult(DigestDispatchOutcome.Inactive, null)
            }
            val initialGate = canPost()
            val postingRecovery = recordPostingGate(initialGate, state.now)
            val resumeAfter = listOfNotNull(state.resumeAfter, postingRecovery).maxOrNull()
            val plan =
                planDigestDispatch(
                    state.schedule,
                    state.dates,
                    state.zone,
                    state.now,
                    state.clockEpoch,
                    terminalAliases(state.dates.start, state.dates.endInclusive),
                    resumeAfter,
                )
            for (skipped in plan.skipped) {
                claim(skipped, emptySet(), state.now, state.retentionDays)
            }

            if (initialGate != DigestPostingGate.ALLOWED) {
                // A known denial skips this occurrence without consuming its unread backlog.
                plan.due?.let { claim(it, emptySet(), state.now, state.retentionDays) }
                return@withLock DigestDispatchResult(DigestDispatchOutcome.Blocked(initialGate), plan.nextFuture)
            }
            val due = plan.due ?: return@withLock DigestDispatchResult(DigestDispatchOutcome.NoDueSlot, plan.nextFuture)
            val candidates = readCandidates(due, state.now, state.retentionDays)
            val gates = if (candidates.isEmpty()) emptyMap() else focusGates(candidates.values.map { it.source }.toSet(), state, due)
            val eligibleIds =
                candidates
                    .filterValues { (source, candidate) ->
                        val gate = gates[source] ?: return@filterValues false
                        val item = candidate.copy(focusAtCutoff = gate.atCutoff, focusAtDispatch = gate.atDispatch)
                        isDigestItemEligible(item, due.nominalAt, state.now, eligibilityPolicy)
                    }.keys
            val claimGate = canPost()
            if (claimGate != DigestPostingGate.ALLOWED) {
                recordPostingGate(claimGate, state.now)
                claim(due, emptySet(), state.now, state.retentionDays)
                return@withLock DigestDispatchResult(DigestDispatchOutcome.Blocked(claimGate), plan.nextFuture)
            }
            val outcome =
                when (val result = claim(due, eligibleIds, state.now, state.retentionDays)) {
                    DigestClaimResult.AlreadyResolved -> DigestDispatchOutcome.AlreadyResolved
                    DigestClaimResult.Empty -> DigestDispatchOutcome.Empty
                    // A crash, rejection or unknown posting outcome never reopens a durable attempt.
                    is DigestClaimResult.Ready -> {
                        val posted = post(result)
                        if (posted is DigestPostResult.Blocked) recordPostingGate(posted.gate, state.now)
                        DigestDispatchOutcome.Committed(posted)
                    }
                }
            DigestDispatchResult(outcome, plan.nextFuture)
        }

    private val eligibilityPolicy =
        DigestEligibilityPolicy(
            removal = DigestRemovalPolicy.REQUIRE_CONFIRMED_APP_REMOVAL,
            focusHeld = focusHeldPolicy,
        )
}
