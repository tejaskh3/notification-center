package com.distractionmanager.manager.setup

import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.service.notification.NotificationListenerService

internal fun Context.hasNotificationListenerAccess(): Boolean =
    try {
        getSystemService(NotificationManager::class.java)?.isNotificationListenerAccessGranted(listenerComponent()) == true
    } catch (_: SecurityException) {
        false
    }

/** Android reports the actual connection separately through the listener callback. */
internal fun Context.requestNotificationListenerRecovery(): Boolean {
    if (AccessStatusNotificationListener.connected.value || !hasNotificationListenerAccess()) return false
    return try {
        NotificationListenerService.requestRebind(listenerComponent())
        true
    } catch (_: SecurityException) {
        false
    }
}

private fun Context.listenerComponent() = ComponentName(this, AccessStatusNotificationListener::class.java)
