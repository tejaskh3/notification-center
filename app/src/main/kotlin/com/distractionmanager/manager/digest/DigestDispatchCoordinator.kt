package com.distractionmanager.manager.digest

import com.distractionmanager.domain.digest.DigestClockEpoch
import com.distractionmanager.domain.digest.DigestEligibilityPolicy
import com.distractionmanager.domain.digest.DigestItemCandidate
import com.distractionmanager.domain.digest.DigestOccurrence
import com.distractionmanager.domain.digest.DigestRemovalPolicy
import com.distractionmanager.domain.digest.DigestSlotAlias
import com.distractionmanager.domain.digest.DigestSlotSchedule
import com.distractionmanager.domain.digest.FocusHeldDigestPolicy
import com.distractionmanager.domain.digest.isDigestItemEligible
import com.distractionmanager.domain.digest.planDigestDispatch
import com.distractionmanager.manager.storage.DigestClaimResult
import com.distractionmanager.manager.storage.DigestClaimStore
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

internal data class DigestDispatchState(
    val schedule: DigestSlotSchedule,
    val dates: ClosedRange<LocalDate>,
    val zone: ZoneId,
    val now: Instant,
    val clockEpoch: DigestClockEpoch,
    val resumeAfter: Instant?,
    val retentionDays: Int,
)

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
    private val claim: suspend (DigestOccurrence, Set<Long>, Instant, Int) -> DigestClaimResult,
    private val canPost: () -> DigestPostingGate,
    private val post: (DigestClaimResult.Ready) -> DigestPostResult,
) {
    constructor(
        mutationMutex: Mutex,
        ledger: DigestClaimStore,
        publisher: AndroidDigestPublisher,
    ) : this(mutationMutex, ledger::terminalAliases, ledger::claim, publisher::canPost, publisher::post)

    /**
     * Return null from [readState] for a stale work generation, Pause, or disabled dispatch.
     * [readCandidates] must supply current rows with evidence for their saved generations
     * and both Focus gates at the nominal cutoff and the supplied observation time.
     */
    suspend fun reconcile(
        readState: suspend () -> DigestDispatchState?,
        readCandidates: suspend (DigestOccurrence, Instant) -> Map<Long, DigestItemCandidate>,
    ): DigestDispatchResult =
        mutationMutex.withLock {
            val state = readState() ?: return@withLock DigestDispatchResult(DigestDispatchOutcome.Inactive, null)
            if (!state.schedule.enabled || (state.schedule.weekdayMinutes.isEmpty() && state.schedule.weekendMinutes.isEmpty())) {
                return@withLock DigestDispatchResult(DigestDispatchOutcome.Inactive, null)
            }
            val plan =
                planDigestDispatch(
                    state.schedule,
                    state.dates,
                    state.zone,
                    state.now,
                    state.clockEpoch,
                    terminalAliases(state.dates.start, state.dates.endInclusive),
                    state.resumeAfter,
                )
            val initialGate = canPost()
            if (initialGate != DigestPostingGate.ALLOWED) {
                return@withLock DigestDispatchResult(DigestDispatchOutcome.Blocked(initialGate), plan.nextFuture)
            }
            for (skipped in plan.skipped) {
                claim(skipped, emptySet(), state.now, state.retentionDays)
            }

            val due = plan.due ?: return@withLock DigestDispatchResult(DigestDispatchOutcome.NoDueSlot, plan.nextFuture)
            val eligibleIds =
                readCandidates(due, state.now)
                    .filterValues { isDigestItemEligible(it, due.nominalAt, state.now, eligibilityPolicy) }
                    .keys
            val claimGate = canPost()
            if (claimGate != DigestPostingGate.ALLOWED) {
                return@withLock DigestDispatchResult(DigestDispatchOutcome.Blocked(claimGate), plan.nextFuture)
            }
            val outcome =
                when (val result = claim(due, eligibleIds, state.now, state.retentionDays)) {
                    DigestClaimResult.AlreadyResolved -> DigestDispatchOutcome.AlreadyResolved
                    DigestClaimResult.Empty -> DigestDispatchOutcome.Empty
                    // A crash, rejection or unknown posting outcome never reopens a durable attempt.
                    is DigestClaimResult.Ready -> DigestDispatchOutcome.Committed(post(result))
                }
            DigestDispatchResult(outcome, plan.nextFuture)
        }

    private companion object {
        val eligibilityPolicy =
            DigestEligibilityPolicy(
                removal = DigestRemovalPolicy.REQUIRE_CONFIRMED_APP_REMOVAL,
                focusHeld = FocusHeldDigestPolicy.INBOX_ONLY,
            )
    }
}
