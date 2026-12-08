package com.distractionmanager.domain.lock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.LocalTime

class AppLockScheduleTest {
    private val instagram = "com.instagram.android"
    private val evening = AppLockWindow(21 * 60, 0)
    private val night = AppLockWindow(0, 9 * 60)
    private val policy = AppLockPolicy(setOf(instagram), listOf(evening, night), strict = true)

    @Test
    fun eveningAndNightWindowsBlockFromNineAtNightUntilNineInTheMorning() {
        assertFalse(policy.isBlocked(instagram, LocalTime.of(20, 59)))
        assertTrue(policy.isBlocked(instagram, LocalTime.of(21, 0)))
        assertTrue(policy.isBlocked(instagram, LocalTime.of(23, 59)))
        assertTrue(policy.isBlocked(instagram, LocalTime.MIDNIGHT))
        assertTrue(policy.isBlocked(instagram, LocalTime.of(8, 59)))
        assertFalse(policy.isBlocked(instagram, LocalTime.of(9, 0)))
        assertFalse(policy.isBlocked("com.whatsapp", LocalTime.of(22, 0)))
    }

    @Test
    fun overnightWindowWrapsPastMidnight() {
        val window = AppLockWindow(22 * 60, 6 * 60)
        assertTrue(window.contains(LocalTime.of(23, 0)))
        assertTrue(window.contains(LocalTime.of(5, 59)))
        assertFalse(window.contains(LocalTime.of(6, 0)))
        assertFalse(window.contains(LocalTime.of(21, 59)))
    }

    @Test
    fun unlockTimeSkipsAdjacentWindows() {
        assertEquals(
            LocalDateTime.of(2026, 12, 9, 9, 0),
            policy.unlocksAt(LocalDateTime.of(2026, 12, 8, 22, 30, 15)),
        )
        assertNull(policy.unlocksAt(LocalDateTime.of(2026, 12, 8, 12, 0)))
    }

    @Test
    fun nextChangeIsTheNextLockStartOrEnd() {
        assertEquals(LocalDateTime.of(2026, 12, 8, 21, 0), policy.nextChangeAt(LocalDateTime.of(2026, 12, 8, 12, 0)))
        assertEquals(LocalDateTime.of(2026, 12, 9, 9, 0), policy.nextChangeAt(LocalDateTime.of(2026, 12, 8, 23, 0)))
        assertNull(policy.copy(lockedPackages = emptySet()).nextChangeAt(LocalDateTime.of(2026, 12, 8, 12, 0)))
    }

    @Test
    fun activeLockOnlyAcceptsTighterChanges() {
        val locked = LocalTime.of(23, 0)
        val open = LocalTime.of(12, 0)
        val fewerApps = policy.copy(lockedPackages = emptySet())
        val fewerWindows = policy.copy(windows = listOf(evening))
        val notStrict = policy.copy(strict = false)
        val moreApps = policy.copy(lockedPackages = setOf(instagram, "com.google.android.youtube"))

        assertFalse(policy.allowsChange(fewerApps, locked))
        assertFalse(policy.allowsChange(fewerWindows, locked))
        assertFalse(policy.allowsChange(notStrict, locked))
        assertTrue(policy.allowsChange(moreApps, locked))
        assertTrue(policy.allowsChange(fewerApps, open))
    }

    @Test
    fun windowsRoundTripThroughStorageAndRejectInvalidValues() {
        assertEquals(evening, AppLockWindow.decode(evening.encode()))
        assertNull(AppLockWindow.decode("60-60"))
        assertNull(AppLockWindow.decode("1440-0"))
        assertNull(AppLockWindow.decode("garbage"))
    }
}
