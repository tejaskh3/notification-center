package com.distractionmanager.manager.insights

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.distractionmanager.manager.setup.ManagerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class InsightsPeriodControlsTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun periodChoicesKeepLabelsAndSelectionAtLargeTextSize() {
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale = 2f)) {
                ManagerTheme {
                    Box(Modifier.width(172.dp)) {
                        var period by remember { mutableStateOf(InsightsPeriod.TODAY) }
                        InsightsPeriodControls(period) { period = it }
                    }
                }
            }
        }

        for (label in listOf("Today", "Week", "Month")) {
            val layouts = mutableListOf<TextLayoutResult>()
            compose.onNodeWithText(label, useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) {
                assertTrue(it(layouts))
            }
            val layout = layouts.single()
            assertEquals("$label should fit on one line", 1, layout.lineCount)
            assertEquals(label.length, layout.getLineEnd(0))
            assertFalse(layout.isLineEllipsized(0))
            compose.onNodeWithText(label).assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
        }

        compose.onNodeWithText("Today").assertIsSelected()
        compose
            .onNodeWithText("Month")
            .assertIsNotSelected()
            .performClick()
            .assertIsSelected()
        compose.onNodeWithText("Today").assertIsNotSelected()
        compose.onNodeWithText("Week").assertIsNotSelected()
    }
}
