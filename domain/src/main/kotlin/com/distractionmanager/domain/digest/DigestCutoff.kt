package com.distractionmanager.domain.digest

import java.time.Instant

data class DigestClockEpoch(
    val id: Long,
    val trustworthyCutoffFrom: Instant,
)

/** The id is the increasing commit sequence used to break ties in effective time. */
data class FocusRevision(
    val id: Long,
    val clockEpochId: Long,
    val effectiveAt: Instant,
)

private val focusRevisionOrder = compareBy(FocusRevision::effectiveAt, FocusRevision::id)

/**
 * Resolves a nominal slot's revision from a trusted clock epoch. The caller supplies persisted
 * clock checkpoints and a baseline revision for the epoch. Returning null leaves the queue
 * for a later slot and does not authorize dispatch.
 */
fun focusRevisionAtDigestCutoff(
    nominalAt: Instant,
    plannedClockEpochId: Long,
    currentClockEpoch: DigestClockEpoch,
    revisions: Collection<FocusRevision>,
): FocusRevision? {
    if (plannedClockEpochId != currentClockEpoch.id || nominalAt < currentClockEpoch.trustworthyCutoffFrom) {
        return null
    }
    return revisions
        .asSequence()
        .filter { it.clockEpochId == currentClockEpoch.id && it.effectiveAt <= nominalAt }
        .maxWithOrNull(focusRevisionOrder)
}
