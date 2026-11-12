package com.distractionmanager.manager.settings

import android.view.accessibility.AccessibilityNodeInfo
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry
import com.distractionmanager.manager.setup.ManagerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.time.format.DateTimeFormatter

class DigestSlotListTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun identicalTimesHaveDistinctRemovalActions() {
        val weekdays = mutableStateOf(setOf(18 * 60))
        val weekends = mutableStateOf(setOf(18 * 60))
        val formatter = DateTimeFormatter.ofPattern("HH:mm")
        compose.setContent {
            ManagerTheme {
                Column {
                    DigestSlotList("Weekdays", weekdays.value, formatter, editable = true) { weekdays.value = it }
                    DigestSlotList("Weekends", weekends.value, formatter, editable = true) { weekends.value = it }
                }
            }
        }

        compose.onNodeWithText("Remove 18:00 · Weekends").performClick()
        compose.onNodeWithText("Remove 18:00 · Weekends").assertDoesNotExist()
        compose.onNodeWithText("Remove 18:00 · Weekdays").assertIsDisplayed()
    }

    @Test
    fun leavingTheSlotEditorClosesThePickerWithoutSaving() {
        val showing = mutableStateOf(true)
        val selected = mutableStateOf(emptySet<Int>())
        val formatter = DateTimeFormatter.ofPattern("HH:mm")
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        compose.setContent {
            ManagerTheme {
                if (showing.value) {
                    DigestSlotList("Weekdays", selected.value, formatter, editable = true) { selected.value = it }
                }
            }
        }

        fun pickerIsOpen(): Boolean =
            automation.rootInActiveWindow?.findAccessibilityNodeInfosByViewId("android:id/timePicker")?.isNotEmpty() == true

        compose.onNodeWithText("Add time for Weekdays").performClick()
        compose.waitUntil(timeoutMillis = 5_000) { pickerIsOpen() }
        compose.runOnIdle { showing.value = false }
        compose.waitUntil(timeoutMillis = 5_000) { !pickerIsOpen() }
        compose.runOnIdle { assertEquals(emptySet<Int>(), selected.value) }

        compose.runOnIdle { showing.value = true }
        compose.onNodeWithText("Add time for Weekdays").performClick()
        compose.waitUntil(timeoutMillis = 5_000) { pickerIsOpen() }
        val confirm = automation.rootInActiveWindow.findAccessibilityNodeInfosByViewId("android:id/button1").single()
        assertTrue(confirm.performAction(AccessibilityNodeInfo.ACTION_CLICK))
        compose.waitUntil(timeoutMillis = 5_000) { selected.value.size == 1 && !pickerIsOpen() }
    }
}
