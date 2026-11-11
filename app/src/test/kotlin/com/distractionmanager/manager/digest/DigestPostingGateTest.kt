package com.distractionmanager.manager.digest

import android.app.NotificationManager
import org.junit.Assert.assertEquals
import org.junit.Test

class DigestPostingGateTest {
    @Test
    fun preflightRequiresPermissionAppAndAnEnabledChannel() {
        val enabled = NotificationManager.IMPORTANCE_DEFAULT
        assertEquals(DigestPostingGate.PERMISSION_DENIED, digestPostingGate(false, true, enabled))
        assertEquals(DigestPostingGate.APP_NOTIFICATIONS_BLOCKED, digestPostingGate(true, false, enabled))
        assertEquals(DigestPostingGate.CHANNEL_UNAVAILABLE, digestPostingGate(true, true, null))
        assertEquals(
            DigestPostingGate.CHANNEL_UNAVAILABLE,
            digestPostingGate(true, true, NotificationManager.IMPORTANCE_UNSPECIFIED),
        )
        assertEquals(DigestPostingGate.CHANNEL_BLOCKED, digestPostingGate(true, true, NotificationManager.IMPORTANCE_NONE))
        assertEquals(DigestPostingGate.ALLOWED, digestPostingGate(true, true, enabled))
    }

    @Test
    fun tagIsStableForAnAttemptAndDistinctAcrossAttempts() {
        assertEquals("digest:51", digestNotificationTag(51))
        assertEquals("digest:52", digestNotificationTag(52))
    }
}
