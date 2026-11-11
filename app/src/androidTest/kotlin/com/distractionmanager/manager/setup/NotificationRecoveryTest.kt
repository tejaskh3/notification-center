package com.distractionmanager.manager.setup

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Rule
import org.junit.Test

class NotificationRecoveryTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun reconnectRequestKeepsDisconnectedStatusUntilAndroidConnects() {
        val status = mutableStateOf(NotificationAccessStatus.DISCONNECTED)
        compose.setContent {
            ManagerTheme {
                NotificationAccessCard(status.value, settingsUnavailable = false, openSettings = {}, reconnect = { true })
            }
        }

        compose.onNodeWithText("Reconnect listener").performClick()
        compose.onNodeWithText("Reconnect requested. Android will update the connection status.").assertIsDisplayed()
        compose.onNodeWithText("Allowed · listener disconnected").assertIsDisplayed()

        compose.runOnIdle { status.value = NotificationAccessStatus.CONNECTED }
        compose.onNodeWithText("Allowed · listener connected").assertIsDisplayed()
        compose.onNodeWithText("Reconnect listener").assertDoesNotExist()

        compose.runOnIdle { status.value = NotificationAccessStatus.OFF }
        compose.onNodeWithText("Open notification access").assertIsDisplayed()
        compose.onNodeWithText("Reconnect listener").assertDoesNotExist()
    }
}
