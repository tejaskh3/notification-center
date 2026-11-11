package com.distractionmanager.manager.setup

import org.junit.Assert.assertEquals
import org.junit.Test

class NotificationAccessStatusTest {
    @Test
    fun revokedGrantOverridesAStaleConnection() {
        assertEquals(NotificationAccessStatus.OFF, notificationAccessStatus(granted = false, connected = true))
        assertEquals(NotificationAccessStatus.OFF, notificationAccessStatus(granted = false, connected = false))
    }

    @Test
    fun grantedAccessDistinguishesDisconnectedAndConnectedListener() {
        assertEquals(NotificationAccessStatus.DISCONNECTED, notificationAccessStatus(granted = true, connected = false))
        assertEquals(NotificationAccessStatus.CONNECTED, notificationAccessStatus(granted = true, connected = true))
    }
}
