package com.distractionmanager.domain.focus

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

class FocusScheduleTest {
    private val newYork = ZoneId.of("America/New_York")
    private val friday = setOf(DayOfWeek.FRIDAY)
    private val sunday = setOf(DayOfWeek.SUNDAY)

    @Test
    fun deliveryWindowStartsInclusivelyAndEndsExclusively() {
        val delivery = window(FocusWindowKind.DELIVERY, start = 4 * 60, end = 5 * 60)

        assertEquals(FocusGate.OutsideDeliveryWindows, gate(listOf(delivery), "2026-11-13T03:59:59.999Z"))
        assertEquals(FocusGate.Open, gate(listOf(delivery), "2026-11-13T04:00:00Z"))
        assertEquals(FocusGate.Open, gate(listOf(delivery), "2026-11-13T04:59:59.999Z"))
        assertEquals(FocusGate.OutsideDeliveryWindows, gate(listOf(delivery), "2026-11-13T05:00:00Z"))
    }

    @Test
    fun overnightHoldUsesTheSelectedStartDay() {
        val sleep = window(FocusWindowKind.HOLD, start = 22 * 60, end = 7 * 60)

        assertEquals(FocusGate.Open, gate(listOf(sleep), "2026-11-13T21:59:59Z"))
        assertEquals(FocusGate.HoldWindow(1), gate(listOf(sleep), "2026-11-13T22:00:00Z"))
        assertEquals(FocusGate.HoldWindow(1), gate(listOf(sleep), "2026-11-14T06:59:59Z"))
        assertEquals(FocusGate.Open, gate(listOf(sleep), "2026-11-14T07:00:00Z"))
        assertEquals(FocusGate.Open, gate(listOf(sleep), "2026-11-14T22:00:00Z"))
    }

    @Test
    fun sundayOvernightDeliveryCarriesIntoMonday() {
        val delivery = window(FocusWindowKind.DELIVERY, start = 23 * 60, end = 60, days = sunday)

        assertEquals(FocusGate.Open, gate(listOf(delivery), "2026-11-15T23:00:00Z"))
        assertEquals(FocusGate.Open, gate(listOf(delivery), "2026-11-16T00:30:00Z"))
        assertEquals(FocusGate.OutsideDeliveryWindows, gate(listOf(delivery), "2026-11-16T01:00:00Z"))
    }

    @Test
    fun overlappingAndDisjointDeliveryWindowsFormAUnionWithClosedDays() {
        val morning = window(FocusWindowKind.DELIVERY, start = 4 * 60, end = 5 * 60)
        val extension = window(FocusWindowKind.DELIVERY, start = 4 * 60 + 30, end = 6 * 60, id = 2)
        val evening = window(FocusWindowKind.DELIVERY, start = 18 * 60, end = 19 * 60, id = 3)
        val windows = listOf(morning, extension, evening)

        assertEquals(FocusGate.Open, gate(windows, "2026-11-13T04:45:00Z"))
        assertEquals(FocusGate.Open, gate(windows, "2026-11-13T05:30:00Z"))
        assertEquals(FocusGate.OutsideDeliveryWindows, gate(windows, "2026-11-13T12:00:00Z"))
        assertEquals(FocusGate.Open, gate(windows, "2026-11-13T18:00:00Z"))
        assertEquals(FocusGate.OutsideDeliveryWindows, gate(windows, "2026-11-14T18:00:00Z"))
    }

    @Test
    fun holdWinsDuringDeliveryAndChoosesAStableReason() {
        val delivery = window(FocusWindowKind.DELIVERY, start = 4 * 60, end = 5 * 60, id = 3)
        val firstHold = window(FocusWindowKind.HOLD, start = 3 * 60, end = 4 * 60 + 30)
        val secondHold = window(FocusWindowKind.HOLD, start = 4 * 60, end = 4 * 60 + 45, id = 2)

        val windows = listOf(delivery, secondHold, firstHold)

        assertEquals(FocusGate.HoldWindow(1), gate(windows, "2026-11-13T04:00:00Z"))
        assertEquals(FocusGate.HoldWindow(1), gate(windows.reversed(), "2026-11-13T04:00:00Z"))
        assertEquals(FocusGate.HoldWindow(2), gate(windows, "2026-11-13T04:30:00Z"))
        assertEquals(FocusGate.Open, gate(windows, "2026-11-13T04:45:00Z"))
    }

    @Test
    fun disabledWindowsDoNotHoldOrRestrictDelivery() {
        val hold = window(FocusWindowKind.HOLD, start = 4 * 60, end = 5 * 60)
        val delivery = window(FocusWindowKind.DELIVERY, start = 6 * 60, end = 7 * 60, id = 2)
        val now = "2026-11-13T04:30:00Z"

        assertEquals(FocusGate.HoldWindow(1), gate(listOf(hold, delivery), now))
        assertEquals(FocusGate.OutsideDeliveryWindows, gate(listOf(hold.copy(enabled = false), delivery), now))
        assertEquals(FocusGate.Open, gate(listOf(hold.copy(enabled = false), delivery.copy(enabled = false)), now))
        assertEquals(FocusGate.Open, gate(emptyList(), now))
    }

    @Test
    fun repeatedHourUsesTheDisplayedWallTimeInBothOccurrences() {
        val delivery = window(FocusWindowKind.DELIVERY, start = 60 + 15, end = 60 + 45, days = sunday)

        assertEquals(FocusGate.Open, gate(listOf(delivery), "2026-11-01T05:30:00Z", newYork))
        assertEquals(FocusGate.OutsideDeliveryWindows, gate(listOf(delivery), "2026-11-01T05:45:00Z", newYork))
        assertEquals(FocusGate.Open, gate(listOf(delivery), "2026-11-01T06:30:00Z", newYork))
        assertEquals(FocusGate.OutsideDeliveryWindows, gate(listOf(delivery), "2026-11-01T06:45:00Z", newYork))
    }

    @Test
    fun springGapRechecksMembershipAtTheFirstRealMinute() {
        val spanning = window(FocusWindowKind.DELIVERY, start = 2 * 60 + 30, end = 3 * 60 + 30, days = sunday)
        val skipped = window(FocusWindowKind.DELIVERY, start = 2 * 60 + 30, end = 3 * 60, days = sunday)

        assertEquals(FocusGate.OutsideDeliveryWindows, gate(listOf(spanning), "2026-03-08T06:59:59Z", newYork))
        assertEquals(FocusGate.Open, gate(listOf(spanning), "2026-03-08T07:00:00Z", newYork))
        assertEquals(FocusGate.OutsideDeliveryWindows, gate(listOf(skipped), "2026-03-08T07:00:00Z", newYork))
    }

    @Test
    fun travelUsesTheCurrentZoneAndItsLocalDay() {
        val hold = window(FocusWindowKind.HOLD, start = 22 * 60, end = 23 * 60)
        val now = "2026-11-14T03:30:00Z"

        assertEquals(FocusGate.HoldWindow(1), gate(listOf(hold), now, newYork))
        assertEquals(FocusGate.Open, gate(listOf(hold), now, ZoneId.of("Asia/Kolkata")))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsZeroLengthWindows() {
        window(FocusWindowKind.HOLD, start = 240, end = 240)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsMinutesOutsideTheDay() {
        window(FocusWindowKind.DELIVERY, start = 0, end = 24 * 60)
    }

    private fun window(
        kind: FocusWindowKind,
        start: Int,
        end: Int,
        days: Set<DayOfWeek> = friday,
        id: Long = 1,
    ) = FocusWindow(id, kind, days, start, end)

    private fun gate(
        windows: List<FocusWindow>,
        at: String,
        zone: ZoneId = ZoneOffset.UTC,
    ) = evaluateFocusGate(windows, Instant.parse(at), zone)
}
