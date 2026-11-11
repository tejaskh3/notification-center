package com.distractionmanager.domain.capture

enum class RemovalReason {
    SINGLE_LISTENER_DISMISSAL,
    OTHER,
}

enum class RemovalEvidence {
    LISTENER_REMOVAL_MATCHED_REQUEST,
    LISTENER_REMOVAL_UNMATCHED,
    OTHER_REMOVAL,
}

/**
 * The Android listener removal reason carries no actor identity. A matching request is
 * correlation only and must not be presented as confirmed removal by this app.
 */
fun classifyRemovalEvidence(
    reason: RemovalReason,
    observedGeneration: Long,
    requestedGeneration: Long?,
): RemovalEvidence =
    when {
        reason == RemovalReason.OTHER -> RemovalEvidence.OTHER_REMOVAL
        observedGeneration == requestedGeneration -> RemovalEvidence.LISTENER_REMOVAL_MATCHED_REQUEST
        else -> RemovalEvidence.LISTENER_REMOVAL_UNMATCHED
    }
