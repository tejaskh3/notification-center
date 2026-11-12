package com.distractionmanager.manager.storage

import com.distractionmanager.domain.digest.DigestDismissalEvidence
import com.distractionmanager.domain.digest.DigestFocusGate
import com.distractionmanager.domain.digest.DigestInboxState
import com.distractionmanager.domain.digest.DigestItemCandidate
import com.distractionmanager.domain.digest.DigestOccurrence
import com.distractionmanager.domain.digest.DigestSlotAlias
import com.distractionmanager.domain.digest.FocusHeldDigestPolicy
import java.time.Instant
import java.time.LocalDate
import java.time.temporal.ChronoUnit

internal data class ScopedDigestCandidate(
    val source: FocusSource,
    val item: DigestItemCandidate,
)

internal sealed interface DigestClaimResult {
    data object AlreadyResolved : DigestClaimResult

    data object Empty : DigestClaimResult

    data class Ready(
        val attemptId: Long,
        val itemCount: Int,
    ) : DigestClaimResult
}

internal class DigestClaimStore(
    private val database: ManagerDatabase,
    val focusHeldPolicy: FocusHeldDigestPolicy = FocusHeldDigestPolicy.INBOX_ONLY,
) {
    private val dao = database.digestClaimDao()
    private val includeFocusHeld = focusHeldPolicy == FocusHeldDigestPolicy.INCLUDE_ORDINARY_INSTANT_AND_BATCH

    suspend fun terminalAliases(
        start: LocalDate,
        endInclusive: LocalDate,
    ): Set<DigestSlotAlias> {
        require(start <= endInclusive) { "Terminal alias range must be ordered" }
        return dao.terminalAliases(start.toString(), endInclusive.toString()).mapTo(mutableSetOf()) {
            DigestSlotAlias(LocalDate.parse(it.localDate), it.minuteOfDay)
        }
    }

    suspend fun candidates(
        occurrence: DigestOccurrence,
        dispatchAt: Instant,
        retentionDays: Int,
    ): Map<Long, ScopedDigestCandidate> =
        dao
            .unclaimedUnreadCandidates(
                occurrence.nominalAt.toEpochMilli(),
                inboxRetentionCutoff(dispatchAt, retentionDays),
                includeFocusHeld,
            ).associate { row ->
                val saved = Instant.ofEpochMilli(row.savedAtMillis)
                row.id to
                    ScopedDigestCandidate(
                        FocusSource(row.sourcePackage, row.profileId),
                        DigestItemCandidate(
                            savedAt = saved,
                            expiresAt = saved.plus(retentionDays.toLong(), ChronoUnit.DAYS),
                            inboxState = DigestInboxState.ACTIVE_UNREAD,
                            alreadyClaimed = false,
                            holdKind = row.holdKind,
                            focusAtCutoff = DigestFocusGate.UNKNOWN,
                            focusAtDispatch = DigestFocusGate.UNKNOWN,
                            dismissal = DigestDismissalEvidence.ConfirmedAppRemoval,
                        ),
                    )
            }

    /**
     * Resolves one occurrence in the ledger. The caller must supply policy-eligible IDs after
     * checking the nominal/live Focus gate, dismissal evidence and posting permissions under
     * the dispatch coordinator. This transaction rechecks durable confirmed removal for the
     * saved generation, the recorded hold kind, current inbox state, and uniqueness.
     * Only Ready authorizes a new posting attempt after commit; the ledger never reissues it.
     */
    suspend fun claim(
        occurrence: DigestOccurrence,
        eligibleIds: Set<Long>,
        dispatchAt: Instant,
        retentionDays: Int,
    ): DigestClaimResult {
        require(occurrence.aliases.isNotEmpty()) { "A digest occurrence needs at least one alias" }
        require(dispatchAt >= occurrence.nominalAt) { "Cannot claim a future digest occurrence" }
        val nominalMillis = occurrence.nominalAt.toEpochMilli()
        val retentionCutoff = inboxRetentionCutoff(dispatchAt, retentionDays)

        return database.writeTransaction {
            for (alias in occurrence.aliases) {
                if (dao.hasAlias(alias.date.toString(), alias.minuteOfDay)) return@writeTransaction DigestClaimResult.AlreadyResolved
            }
            val items =
                eligibleIds.chunked(CANDIDATE_QUERY_SIZE).flatMap { ids ->
                    dao.unclaimedUnreadIds(ids, nominalMillis, retentionCutoff, includeFocusHeld)
                }

            val attemptId = dao.insertAttempt(DigestAttemptRecord(nominalMillis, dispatchAt.toEpochMilli(), items.size))
            dao.insertAliases(occurrence.aliases.map { DigestAliasClaim(it.date.toString(), it.minuteOfDay, attemptId) })
            if (items.isEmpty()) {
                DigestClaimResult.Empty
            } else {
                dao.insertItems(items.map { DigestItemClaim(it, attemptId) })
                DigestClaimResult.Ready(attemptId, items.size)
            }
        }
    }

    private companion object {
        const val CANDIDATE_QUERY_SIZE = 500
    }
}
