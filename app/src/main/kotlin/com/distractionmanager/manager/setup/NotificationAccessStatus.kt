package com.distractionmanager.manager.setup

internal enum class NotificationAccessStatus {
    OFF,
    DISCONNECTED,
    CONNECTED,
}

internal fun notificationAccessStatus(
    granted: Boolean,
    connected: Boolean,
): NotificationAccessStatus =
    when {
        !granted -> NotificationAccessStatus.OFF
        !connected -> NotificationAccessStatus.DISCONNECTED
        else -> NotificationAccessStatus.CONNECTED
    }
