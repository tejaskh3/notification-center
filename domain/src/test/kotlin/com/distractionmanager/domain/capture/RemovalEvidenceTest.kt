package com.distractionmanager.domain.capture

import org.junit.Assert.assertEquals
import org.junit.Test

class RemovalEvidenceTest {
    @Test
    fun matchingListenerRemovalIsOnlyCorrelated() {
        assertEquals(
            RemovalEvidence.LISTENER_REMOVAL_MATCHED_REQUEST,
            classifyRemovalEvidence(RemovalReason.SINGLE_LISTENER_DISMISSAL, 42, 42),
        )
    }

    @Test
    fun newerGenerationCannotInheritAnOlderRequest() {
        assertEquals(
            RemovalEvidence.LISTENER_REMOVAL_UNMATCHED,
            classifyRemovalEvidence(RemovalReason.SINGLE_LISTENER_DISMISSAL, 43, 42),
        )
    }

    @Test
    fun missingRequestAfterDisconnectOrRestartCannotBeCorrelated() {
        assertEquals(
            RemovalEvidence.LISTENER_REMOVAL_UNMATCHED,
            classifyRemovalEvidence(RemovalReason.SINGLE_LISTENER_DISMISSAL, 42, null),
        )
    }

    @Test
    fun nonListenerRemovalStaysSeparateEvenWithAMatchingRequest() {
        assertEquals(
            RemovalEvidence.OTHER_REMOVAL,
            classifyRemovalEvidence(RemovalReason.OTHER, 42, 42),
        )
    }
}
