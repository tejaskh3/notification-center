package com.distractionmanager.domain.digest

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

class DigestDispatchPlanTest {
    private val friday = LocalDate.of(2026, 11, 6)
    private val saturday = friday.plusDays(1)
    private val monday = friday.plusDays(3)
    private val slots = DigestSlotSchedule(true, setOf(9 * 60, 10 * 60), setOf(8 * 60))

    @Test
    fun latestDueUsesInclusiveGraceAndPreservesItsNominalCutoff() {
        val plan = plan(at(friday, 12))
        assertEquals(occurrence(friday, 10), plan.due)
        assertEquals(listOf(occurrence(friday, 9)), plan.skipped)
        assertEquals(occurrence(saturday, 8), plan.nextFuture)

        val tooLate = plan(at(friday, 12).plusNanos(1))
        assertNull(tooLate.due)
        assertEquals(listOf(occurrence(friday, 9), occurrence(friday, 10)), tooLate.skipped)
        assertEquals(occurrence(saturday, 8), tooLate.nextFuture)
    }

    @Test
    fun exactNominalCutoffIsDueAndWeekdaysAndWeekendsUseSeparateSlots() {
        val plan = plan(at(saturday, 8))
        assertEquals(occurrence(saturday, 8), plan.due)
        assertEquals(listOf(occurrence(friday, 9), occurrence(friday, 10)), plan.skipped)
        assertEquals(occurrence(saturday.plusDays(1), 8), plan.nextFuture)
    }

    @Test
    fun recoverySkipsAtItsAnchorAndRetainsTheFirstFutureSlotWhenTheWorkerIsLate() {
        val recovery = at(friday, 10)
        val resumed = plan(recovery, resumeAfter = recovery)
        assertNull(resumed.due)
        assertEquals(listOf(occurrence(friday, 9), occurrence(friday, 10)), resumed.skipped)
        assertEquals(occurrence(saturday, 8), resumed.nextFuture)

        val delayed = plan(at(saturday, 9), resumeAfter = recovery)
        assertEquals(occurrence(saturday, 8), delayed.due)
    }

    @Test
    fun rollbackSkipsTheUntrustedIntervalAndHonorsAliasesAfterTravel() {
        val rollback = DigestClockEpoch(2, at(friday, 10).plusNanos(1))
        val now = at(friday, 10)
        val plan = plan(now, clock = rollback)
        assertNull(plan.due)
        assertEquals(listOf(occurrence(friday, 9), occurrence(friday, 10)), plan.skipped)
        assertEquals(occurrence(saturday, 8), plan.nextFuture)

        val ist = ZoneId.of("Asia/Kolkata")
        val terminal = DigestSlotAlias(friday, 10 * 60)
        val afterTravel = plan(at(friday, 5), zone = ist, terminal = setOf(terminal))
        assertNull(afterTravel.due)
        assertEquals(
            listOf(DigestOccurrence(Instant.parse("2026-11-06T03:30:00Z"), setOf(DigestSlotAlias(friday, 9 * 60)))),
            afterTravel.skipped,
        )
        assertEquals(Instant.parse("2026-11-07T02:30:00Z"), afterTravel.nextFuture?.nominalAt)
    }

    @Test
    fun removedTerminalSlotDoesNotAllowAnEarlierSlotToReplay() {
        val laterTerminal = DigestSlotAlias(friday, 10 * 60)
        val settingsAfterDispatch = slots.copy(weekdayMinutes = setOf(9 * 60))

        val plan = plan(at(friday, 10), schedule = settingsAfterDispatch, terminal = setOf(laterTerminal))
        assertNull(plan.due)
        assertEquals(listOf(occurrence(friday, 9)), plan.skipped)
    }

    @Test
    fun gapAliasesStayTogetherUntilAPartialTerminalClaimSuppressesTheOccurrence() {
        val date = LocalDate.of(2026, 3, 8)
        val missing = DigestSlotAlias(date, 2 * 60 + 30)
        val firstValid = DigestSlotAlias(date, 3 * 60)
        val schedule = DigestSlotSchedule(true, emptySet(), setOf(missing.minuteOfDay, firstValid.minuteOfDay))
        val newYork = ZoneId.of("America/New_York")
        val gapEnd = Instant.parse("2026-03-08T07:00:00Z")

        val due = plan(gapEnd, schedule = schedule, dates = date..date, zone = newYork)
        assertEquals(DigestOccurrence(gapEnd, setOf(missing, firstValid)), due.due)

        val terminal = plan(gapEnd, schedule = schedule, dates = date..date, zone = newYork, terminal = setOf(missing))
        assertNull(terminal.due)
        assertEquals(listOf(DigestOccurrence(gapEnd, setOf(firstValid))), terminal.skipped)
    }

    @Test
    fun repeatedHourDoesNotCreateASecondNominalCutoff() {
        val date = LocalDate.of(2026, 11, 1)
        val alias = DigestSlotAlias(date, 90)
        val schedule = DigestSlotSchedule(true, emptySet(), setOf(alias.minuteOfDay))
        val newYork = ZoneId.of("America/New_York")
        val secondOccurrence = Instant.parse("2026-11-01T06:30:00Z")

        val plan = plan(secondOccurrence, schedule = schedule, dates = date..date, zone = newYork)
        assertEquals(DigestOccurrence(Instant.parse("2026-11-01T05:30:00Z"), setOf(alias)), plan.due)
        assertNull(plan.nextFuture)
    }

    @Test
    fun disabledOrEmptyScheduleDoesNotResolveAnything() {
        val none = DigestDispatchPlan(null, emptyList(), null)
        assertEquals(none, plan(at(friday, 10), schedule = slots.copy(enabled = false)))
        assertEquals(none, plan(at(friday, 10), schedule = DigestSlotSchedule(true, emptySet(), emptySet())))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsMoreThanFourSlotsInOneProfile() {
        DigestSlotSchedule(true, setOf(0, 1, 2, 3, 4), emptySet())
    }

    private fun plan(
        now: Instant,
        schedule: DigestSlotSchedule = slots,
        dates: ClosedRange<LocalDate> = friday..monday,
        zone: ZoneId = ZoneOffset.UTC,
        clock: DigestClockEpoch = DigestClockEpoch(1, Instant.EPOCH),
        terminal: Set<DigestSlotAlias> = emptySet(),
        resumeAfter: Instant? = null,
    ) = planDigestDispatch(schedule, dates, zone, now, clock, terminal, resumeAfter)

    private fun occurrence(
        date: LocalDate,
        hour: Int,
    ) = DigestOccurrence(at(date, hour), setOf(DigestSlotAlias(date, hour * 60)))

    private fun at(
        date: LocalDate,
        hour: Int,
    ) = date.atTime(hour, 0).toInstant(ZoneOffset.UTC)
}
