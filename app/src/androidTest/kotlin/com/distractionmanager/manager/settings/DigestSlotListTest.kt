package com.distractionmanager.manager.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.distractionmanager.manager.setup.ManagerTheme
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
}
