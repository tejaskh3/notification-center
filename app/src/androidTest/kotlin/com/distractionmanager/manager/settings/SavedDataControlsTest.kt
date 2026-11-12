package com.distractionmanager.manager.settings

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import com.distractionmanager.manager.setup.ManagerTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class SavedDataControlsTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun resetScopeCanScrollWithoutHidingConfirmationActionsAtLargeTextSize() {
        var deletions = 0
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale = 2f)) {
                ManagerTheme {
                    SavedDataControls(deleteAllData = { deletions++ })
                }
            }
        }

        compose.onNodeWithText("Delete all data").performClick()
        compose.onNode(isDialog()).assertIsDisplayed()
        compose.onNode(hasScrollAction()).assertIsDisplayed()
        compose.onNodeWithText("Delete").assertIsDisplayed()
        compose.onNodeWithText("Cancel").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(0, deletions) }

        compose.onNodeWithText("Delete all data").performClick()
        compose.onNodeWithText("Delete").performClick()
        compose.onNode(isDialog()).assertDoesNotExist()
        compose.runOnIdle { assertEquals(1, deletions) }
    }
}
