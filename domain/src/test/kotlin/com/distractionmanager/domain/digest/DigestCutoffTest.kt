package com.distractionmanager.domain.digest

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant

class DigestCutoffTest {
    private val nominalAt = Instant.parse("2026-11-11T09:00:00Z")
    private val epoch = DigestClockEpoch(id = 1, trustworthyCutoffFrom = nominalAt.minusSeconds(3600))
    private val baseline = FocusRevision(id = 1, clockEpochId = epoch.id, effectiveAt = epoch.trustworthyCutoffFrom)

    @Test
    fun changesAfterNominalCutoffDoNotBecomeHistoricalPolicy() {
        val after = FocusRevision(id = 3, clockEpochId = epoch.id, effectiveAt = nominalAt.plusSeconds(1))
        val before = FocusRevision(id = 2, clockEpochId = epoch.id, effectiveAt = nominalAt.minusSeconds(1))

        assertEquals(before, focusRevisionAtDigestCutoff(nominalAt, epoch.id, epoch, listOf(after, baseline, before)))
    }

    @Test
    fun latestRevisionAtTheExactCutoffWinsWithTiedWallTimes() {
        val first = FocusRevision(id = 2, clockEpochId = epoch.id, effectiveAt = nominalAt)
        val second = first.copy(id = 3)

        assertEquals(second, focusRevisionAtDigestCutoff(nominalAt, epoch.id, epoch, listOf(second, first, baseline)))
    }

    @Test
    fun lateWorkFromBeforeARollbackCannotApplyPostRollbackEditsRetroactively() {
        val rolledBack = DigestClockEpoch(id = 2, trustworthyCutoffFrom = nominalAt.plusSeconds(600))
        val edit = FocusRevision(id = 2, clockEpochId = rolledBack.id, effectiveAt = nominalAt.minusSeconds(600))

        assertNull(focusRevisionAtDigestCutoff(nominalAt, epoch.id, rolledBack, listOf(baseline, edit)))
    }

    @Test
    fun replanningInTheRolledBackIntervalDoesNotMakeItsCutoffTrustworthy() {
        val rolledBack = DigestClockEpoch(id = 2, trustworthyCutoffFrom = nominalAt.plusSeconds(600))
        val edit = FocusRevision(id = 2, clockEpochId = rolledBack.id, effectiveAt = nominalAt.minusSeconds(600))

        assertNull(focusRevisionAtDigestCutoff(nominalAt, rolledBack.id, rolledBack, listOf(baseline, edit)))
        assertEquals(
            edit,
            focusRevisionAtDigestCutoff(rolledBack.trustworthyCutoffFrom, rolledBack.id, rolledBack, listOf(baseline, edit)),
        )
    }

    @Test
    fun missingEpochBaselineDoesNotFallBackToARevisionFromAnotherEpoch() {
        val newEpoch = DigestClockEpoch(id = 2, trustworthyCutoffFrom = nominalAt.minusSeconds(300))

        assertNull(focusRevisionAtDigestCutoff(nominalAt, newEpoch.id, newEpoch, listOf(baseline)))
    }
}
