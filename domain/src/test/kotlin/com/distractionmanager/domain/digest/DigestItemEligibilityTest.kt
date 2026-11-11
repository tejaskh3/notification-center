package com.distractionmanager.domain.digest

import com.distractionmanager.domain.capture.RemovalEvidence
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class DigestItemEligibilityTest {
    private val cutoff = Instant.parse("2026-11-11T04:00:00Z")
    private val dispatch = cutoff.plusSeconds(60)
    private val confirmedOnly =
        DigestEligibilityPolicy(
            removal = DigestRemovalPolicy.REQUIRE_CONFIRMED_APP_REMOVAL,
            focusHeld = FocusHeldDigestPolicy.INBOX_ONLY,
        )
    private val allowCorrelated = confirmedOnly.copy(removal = DigestRemovalPolicy.ACCEPT_CORRELATED_LISTENER_REMOVAL)
    private val eligible =
        DigestItemCandidate(
            savedAt = cutoff.minusSeconds(1),
            expiresAt = dispatch.plusSeconds(1),
            inboxState = DigestInboxState.ACTIVE_UNREAD,
            alreadyClaimed = false,
            holdKind = DigestHoldKind.ORDINARY_BATCH,
            focusAtCutoff = DigestFocusGate.OPEN,
            focusAtDispatch = DigestFocusGate.OPEN,
            dismissal = DigestDismissalEvidence.ConfirmedAppRemoval,
        )

    @Test
    fun ordinaryBatchCanJoinWhenAllChecksPass() {
        assertTrue(isEligible(eligible))
    }

    @Test
    fun cutoffExcludesSavesAtOrAfterItsInstant() {
        assertFalse(isEligible(eligible.copy(savedAt = cutoff)))
        assertFalse(isEligible(eligible.copy(savedAt = cutoff.plusNanos(1))))
        assertTrue(isEligible(eligible.copy(savedAt = cutoff.minusNanos(1))))
    }

    @Test
    fun expiryIsCheckedAtDispatchAndTheSlotCannotRunEarly() {
        assertFalse(isEligible(eligible.copy(expiresAt = dispatch)))
        assertFalse(isEligible(eligible.copy(expiresAt = cutoff.plusNanos(1))))
        assertTrue(isEligible(eligible.copy(expiresAt = dispatch.plusNanos(1))))
        assertFalse(isDigestItemEligible(eligible, cutoff, cutoff.minusNanos(1), confirmedOnly))
    }

    @Test
    fun readHandledAndAlreadyClaimedRowsStayOutOfTheDigest() {
        assertFalse(isEligible(eligible.copy(inboxState = DigestInboxState.ACTIVE_READ)))
        assertFalse(isEligible(eligible.copy(inboxState = DigestInboxState.HANDLED)))
        assertFalse(isEligible(eligible.copy(alreadyClaimed = true)))
    }

    @Test
    fun focusMustBeOpenAtBothCutoffAndDispatchEvenForOrdinaryBatch() {
        for (gate in listOf(DigestFocusGate.CLOSED, DigestFocusGate.UNKNOWN)) {
            assertFalse(isEligible(eligible.copy(focusAtCutoff = gate)))
            assertFalse(isEligible(eligible.copy(focusAtDispatch = gate)))
        }
    }

    @Test
    fun focusHeldInstantAndBatchRequireAnExplicitPolicyChoice() {
        val includeFocusHeld = confirmedOnly.copy(focusHeld = FocusHeldDigestPolicy.INCLUDE_ORDINARY_INSTANT_AND_BATCH)
        val undecided = confirmedOnly.copy(focusHeld = FocusHeldDigestPolicy.UNDECIDED)

        for (kind in listOf(DigestHoldKind.FOCUS_HELD_ORDINARY_INSTANT, DigestHoldKind.FOCUS_HELD_ORDINARY_BATCH)) {
            val item = eligible.copy(holdKind = kind)
            assertFalse(isEligible(item))
            assertFalse(isEligible(item, undecided))
            assertTrue(isEligible(item, includeFocusHeld))
            assertFalse(isEligible(item.copy(focusAtDispatch = DigestFocusGate.CLOSED), includeFocusHeld))
        }
        assertTrue(isEligible(eligible, undecided))
        assertFalse(isEligible(eligible.copy(holdKind = DigestHoldKind.INBOX_ONLY), includeFocusHeld))
    }

    @Test
    fun correlatedRemovalIsNotConfirmationAndRequiresAnExplicitPolicyChoice() {
        val correlated = eligible.copy(dismissal = DigestDismissalEvidence.Observed(RemovalEvidence.LISTENER_REMOVAL_MATCHED_REQUEST))
        val undecided = confirmedOnly.copy(removal = DigestRemovalPolicy.UNDECIDED)

        assertFalse(isEligible(correlated))
        assertFalse(isEligible(correlated, undecided))
        assertFalse(isEligible(eligible, undecided))
        assertTrue(isEligible(correlated, allowCorrelated))
        assertTrue(isEligible(eligible, allowCorrelated))
    }

    @Test
    fun failedUnobservedOrUnmatchedRemovalsStayOutEvenWhenCorrelationIsAccepted() {
        val insufficient =
            listOf(
                DigestDismissalEvidence.Unavailable,
                DigestDismissalEvidence.Observed(RemovalEvidence.OTHER_REMOVAL),
                DigestDismissalEvidence.Observed(RemovalEvidence.LISTENER_REMOVAL_UNMATCHED),
            )

        for (dismissal in insufficient) {
            assertFalse(isEligible(eligible.copy(dismissal = dismissal), allowCorrelated))
        }
    }

    private fun isEligible(
        item: DigestItemCandidate,
        policy: DigestEligibilityPolicy = confirmedOnly,
    ): Boolean = isDigestItemEligible(item, cutoff, dispatch, policy)
}
