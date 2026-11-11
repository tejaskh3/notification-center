package com.distractionmanager.manager.setup

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class SafetyCoverageTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun safetyCoverageIsAvailableBeforeSetupAndLinksToRulesAfterSetup() {
        val configured = mutableStateOf(false)
        var rulesOpened = 0
        compose.setContent {
            ManagerTheme {
                SafetyCoverageCard(openAppRules = if (configured.value) ({ rulesOpened++ }) else null)
            }
        }

        compose.onNodeWithText("Show safety categories").performClick()
        compose.onNodeWithText("Automatic holding is off. Android currently handles delivery.").assertIsDisplayed()
        compose.onNodeWithText("One-time codes and account verification").assertIsDisplayed()
        compose.onNodeWithText("Open App rules").assertDoesNotExist()

        compose.runOnIdle { configured.value = true }
        compose.onNodeWithText("Open App rules").performClick()
        compose.runOnIdle { assertEquals(1, rulesOpened) }
        compose.onNodeWithText("Hide safety categories").performClick()
        compose.onNodeWithText("One-time codes and account verification").assertDoesNotExist()
    }
}
