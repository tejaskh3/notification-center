package com.distractionmanager.manager.focus

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.distractionmanager.manager.setup.ManagerTheme
import org.junit.Rule
import org.junit.Test

class FocusScheduleFieldsTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun timeFieldsHaveRoomForEditingAtLargeTextSize() {
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale = 2f)) {
                ManagerTheme {
                    Column(Modifier.width(172.dp).verticalScroll(rememberScrollState())) {
                        var draft by remember { mutableStateOf(FocusDraft(id = 1)) }
                        FocusScheduleFields(draft, enabled = true) { draft = it }
                    }
                }
            }
        }

        compose
            .onNodeWithText("22:00")
            .performScrollTo()
            .assertWidthIsAtLeast(170.dp)
            .performTextReplacement("21:15")
        compose
            .onNodeWithText("07:00")
            .performScrollTo()
            .assertWidthIsAtLeast(170.dp)
            .performTextReplacement("06:30")
        compose.onNodeWithText("21:15").assertExists()
        compose.onNodeWithText("06:30").assertExists()
    }
}
