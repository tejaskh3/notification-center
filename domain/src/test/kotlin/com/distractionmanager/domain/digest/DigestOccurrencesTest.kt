package com.distractionmanager.domain.digest

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class DigestOccurrencesTest {
    private val newYork = ZoneId.of("America/New_York")
    private val springDate = LocalDate.of(2026, 3, 8)
    private val skipped = DigestSlotAlias(springDate, 2 * 60 + 30)
    private val firstValid = DigestSlotAlias(springDate, 3 * 60)

    @Test
    fun normalSlotsAreResolvedAndSortedByInstant() {
        val morning = DigestSlotAlias(springDate, 9 * 60)
        val evening = DigestSlotAlias(springDate, 18 * 60)

        val occurrences = planDigestOccurrences(setOf(evening, morning), ZoneId.of("Asia/Kolkata"))

        assertEquals(
            listOf(
                DigestOccurrence(Instant.parse("2026-03-08T03:30:00Z"), setOf(morning)),
                DigestOccurrence(Instant.parse("2026-03-08T12:30:00Z"), setOf(evening)),
            ),
            occurrences,
        )
    }

    @Test
    fun springGapUsesFirstValidMinuteAndCoalescesAliases() {
        val anotherSkipped = DigestSlotAlias(springDate, 2 * 60 + 59)
        val aliases = setOf(skipped, firstValid, anotherSkipped)

        assertEquals(
            listOf(DigestOccurrence(Instant.parse("2026-03-08T07:00:00Z"), aliases)),
            planDigestOccurrences(aliases, newYork),
        )
    }

    @Test
    fun terminalAliasSuppressesTheWholeCoalescedOccurrence() {
        val next = DigestSlotAlias(springDate, 3 * 60 + 1)

        assertEquals(
            listOf(DigestOccurrence(Instant.parse("2026-03-08T07:01:00Z"), setOf(next))),
            planDigestOccurrences(setOf(skipped, firstValid, next), newYork, setOf(firstValid)),
        )
    }

    @Test
    fun removingATerminalAliasFromSettingsCannotReplayItsCoincidentSlot() {
        assertTrue(planDigestOccurrences(setOf(firstValid), newYork, setOf(skipped)).isEmpty())
    }

    @Test
    fun repeatedHourUsesTheFirstOccurrenceOnly() {
        val repeated = DigestSlotAlias(LocalDate.of(2026, 11, 1), 60 + 30)

        assertEquals(
            listOf(DigestOccurrence(Instant.parse("2026-11-01T05:30:00Z"), setOf(repeated))),
            planDigestOccurrences(setOf(repeated), newYork),
        )
    }

    @Test
    fun terminalLocalSlotDoesNotReplayInANewZone() {
        val sameLocalSlot = DigestSlotAlias(springDate, 9 * 60)

        assertTrue(planDigestOccurrences(setOf(sameLocalSlot), ZoneId.of("Asia/Kolkata"), setOf(sameLocalSlot)).isEmpty())
    }

    @Test
    fun aFullSkippedDayCanCoalesceWithAnAliasOnTheNextDay() {
        val skippedDay = DigestSlotAlias(LocalDate.of(2011, 12, 30), 12 * 60)
        val nextMidnight = DigestSlotAlias(LocalDate.of(2011, 12, 31), 0)

        assertEquals(
            listOf(DigestOccurrence(Instant.parse("2011-12-30T10:00:00Z"), setOf(skippedDay, nextMidnight))),
            planDigestOccurrences(setOf(skippedDay, nextMidnight), ZoneId.of("Pacific/Apia")),
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsAMinuteOutsideTheDay() {
        DigestSlotAlias(springDate, 24 * 60)
    }
}
