package com.distractionmanager.domain.usage

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class DeviceDailyUsageTest {
    @Test
    fun repeatedLocalHourContributesBothOccurrencesToTheSameDate() {
        val zone = ZoneId.of("America/New_York")
        val date = LocalDate.of(2026, 11, 1)
        val start = date.atStartOfDay(zone).toInstant()
        val end = date.plusDays(1).atStartOfDay(zone).toInstant()
        val window = UsageInterval(start, end)
        val off = Instant.parse("2026-11-01T06:30:00Z")
        val sessions =
            reduceDeviceUsageSessions(
                window,
                listOf(
                    DeviceUsageEvent.KeyguardHidden(Instant.parse("2026-11-01T05:15:00Z")),
                    DeviceUsageEvent.KeyguardHidden(Instant.parse("2026-11-01T06:15:00Z")),
                    DeviceUsageEvent.ScreenChanged(off, ScreenState.NON_INTERACTIVE),
                ),
                DeviceUsageCheckpoint(start, ScreenState.INTERACTIVE),
            )

        assertEquals(
            mapOf(date to DeviceDailyUsage(Duration.ofHours(25), Duration.ofHours(25), Duration.ofMinutes(150), 2)),
            aggregateDeviceUsageDays(window, sessions, zone),
        )
    }
}
