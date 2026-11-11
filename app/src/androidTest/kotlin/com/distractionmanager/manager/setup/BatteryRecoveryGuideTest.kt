package com.distractionmanager.manager.setup

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import org.junit.Rule
import org.junit.Test

class BatteryRecoveryGuideTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun galaxyStepsAreSpecificAndManualFallbackRemainsAvailable() {
        val manufacturer = mutableStateOf("Samsung")
        compose.setContent {
            ManagerTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    BatteryRecoveryGuide(manufacturer.value, openAppInfo = { false })
                }
            }
        }

        compose.onNodeWithText("Background usage limits", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Show battery recovery steps").performClick()
        compose.onNodeWithText("Background usage limits", substring = true).performScrollTo().assertIsDisplayed()

        compose.onNodeWithText("Open app info").performScrollTo().performClick()
        compose.onNodeWithText("Follow the steps above in Settings.", substring = true).performScrollTo().assertIsDisplayed()
        compose.runOnIdle { manufacturer.value = "Google" }
        compose.onNodeWithText("Background usage limits", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Distraction Manager → Battery", substring = true).performScrollTo().assertIsDisplayed()
    }
}
