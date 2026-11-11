package com.distractionmanager.manager.storage

import androidx.room.withTransaction
import com.distractionmanager.domain.digest.DigestOccurrence
import com.distractionmanager.domain.digest.DigestSlotAlias
import java.time.Instant
import java.time.LocalDate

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
) {
    private val dao = database.digestClaimDao()

    suspend fun terminalAliases(
        start: LocalDate,
        endInclusive: LocalDate,
    ): Set<DigestSlotAlias> {
        require(start <= endInclusive) { "Terminal alias range must be ordered" }
        return dao.terminalAliases(start.toString(), endInclusive.toString()).mapTo(mutableSetOf()) {
            DigestSlotAlias(LocalDate.parse(it.localDate), it.minuteOfDay)
        }
    }

    /**
     * Resolves one occurrence in the ledger. The caller must supply policy-eligible IDs after
     * checking the nominal/live Focus gate, dismissal evidence and posting permissions under
     * the dispatch coordinator. This transaction rechecks durable confirmed removal for the
     * saved generation, current inbox state, and uniqueness.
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

        return database.withTransaction {
            for (alias in occurrence.aliases) {
                if (dao.hasAlias(alias.date.toString(), alias.minuteOfDay)) return@withTransaction DigestClaimResult.AlreadyResolved
            }
            val items =
                eligibleIds.chunked(CANDIDATE_QUERY_SIZE).flatMap { ids ->
                    dao.unclaimedUnreadIds(ids, nominalMillis, retentionCutoff)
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
