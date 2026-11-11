package com.distractionmanager.domain.digest

import com.distractionmanager.domain.capture.RemovalEvidence
import java.time.Instant

enum class DigestInboxState {
    ACTIVE_UNREAD,
    ACTIVE_READ,
    HANDLED,
}

enum class DigestHoldKind {
    ORDINARY_BATCH,
    FOCUS_HELD_ORDINARY_INSTANT,
    FOCUS_HELD_ORDINARY_BATCH,
    INBOX_ONLY,
}

enum class DigestFocusGate {
    OPEN,
    CLOSED,
    UNKNOWN,
}

sealed interface DigestDismissalEvidence {
    /** Independent evidence that this app removed the alert. An Android reason code alone cannot supply it. */
    data object ConfirmedAppRemoval : DigestDismissalEvidence

    data class Observed(
        val removal: RemovalEvidence,
    ) : DigestDismissalEvidence

    data object Unavailable : DigestDismissalEvidence
}

enum class DigestRemovalPolicy {
    UNDECIDED,
    REQUIRE_CONFIRMED_APP_REMOVAL,
    ACCEPT_CORRELATED_LISTENER_REMOVAL,
}

enum class FocusHeldDigestPolicy {
    UNDECIDED,
    INBOX_ONLY,
    INCLUDE_ORDINARY_INSTANT_AND_BATCH,
}

data class DigestEligibilityPolicy(
    val removal: DigestRemovalPolicy,
    val focusHeld: FocusHeldDigestPolicy,
)

data class DigestItemCandidate(
    val savedAt: Instant,
    val expiresAt: Instant,
    val inboxState: DigestInboxState,
    val alreadyClaimed: Boolean,
    val holdKind: DigestHoldKind,
    val focusAtCutoff: DigestFocusGate,
    val focusAtDispatch: DigestFocusGate,
    val dismissal: DigestDismissalEvidence,
)

/**
 * Evaluates a current inbox row for one slot without claiming it. Supply the hold-time rule
 * outcome, both Focus checks for its source, and dismissal evidence for its saved generation.
 * A cleared row has no candidate. The caller must check the global posting gates and recheck
 * eligibility while claiming the slot and items atomically.
 */
fun isDigestItemEligible(
    item: DigestItemCandidate,
    nominalCutoff: Instant,
    dispatchAt: Instant,
    policy: DigestEligibilityPolicy,
): Boolean {
    if (dispatchAt < nominalCutoff || item.savedAt >= nominalCutoff || item.expiresAt <= dispatchAt) return false
    if (item.inboxState != DigestInboxState.ACTIVE_UNREAD || item.alreadyClaimed) return false
    if (item.focusAtCutoff != DigestFocusGate.OPEN || item.focusAtDispatch != DigestFocusGate.OPEN) return false
    if (!policy.removal.accepts(item.dismissal)) return false

    return when (item.holdKind) {
        DigestHoldKind.ORDINARY_BATCH -> true
        DigestHoldKind.FOCUS_HELD_ORDINARY_INSTANT, DigestHoldKind.FOCUS_HELD_ORDINARY_BATCH ->
            policy.focusHeld == FocusHeldDigestPolicy.INCLUDE_ORDINARY_INSTANT_AND_BATCH
        DigestHoldKind.INBOX_ONLY -> false
    }
}

private fun DigestRemovalPolicy.accepts(evidence: DigestDismissalEvidence): Boolean =
    when (this) {
        DigestRemovalPolicy.UNDECIDED -> false
        DigestRemovalPolicy.REQUIRE_CONFIRMED_APP_REMOVAL ->
            evidence == DigestDismissalEvidence.ConfirmedAppRemoval
        DigestRemovalPolicy.ACCEPT_CORRELATED_LISTENER_REMOVAL ->
            evidence == DigestDismissalEvidence.ConfirmedAppRemoval ||
                (evidence is DigestDismissalEvidence.Observed && evidence.removal == RemovalEvidence.LISTENER_REMOVAL_MATCHED_REQUEST)
    }
