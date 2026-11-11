package com.distractionmanager.manager.setup

import android.service.notification.NotificationListenerService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

class AccessStatusNotificationListener : NotificationListenerService() {
    override fun onListenerConnected() {
        connection.value = true
    }

    override fun onListenerDisconnected() {
        connection.value = false
    }

    override fun onDestroy() {
        connection.value = false
        super.onDestroy()
    }

    companion object {
        // This component reports access health only. It does not handle notification callbacks.
        private val connection = MutableStateFlow(false)
        internal val connected = connection.asStateFlow()
    }
}
