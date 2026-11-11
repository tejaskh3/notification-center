package com.distractionmanager.manager.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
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

class InboxRetentionControlsTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun retentionChoicesFitAtLargeTextSize() {
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale = 2f)) {
                ManagerTheme {
                    Box(Modifier.width(220.dp)) {
                        InboxRetentionControls()
                    }
                }
            }
        }

        var previousBottom = 0.dp
        for (label in listOf("7 days", "30 days", "90 days")) {
            val choice = compose.onNodeWithText(label).assertHeightIsAtLeast(48.dp)
            val bounds = choice.getUnclippedBoundsInRoot()
            assertTrue("$label overlaps the preceding choice", bounds.top >= previousBottom)
            previousBottom = bounds.bottom

            val layouts = mutableListOf<TextLayoutResult>()
            compose.onNodeWithText(label, useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) {
                assertTrue(it(layouts))
            }
            val layout = layouts.single()
            val lastLine = layout.lineCount - 1
            assertEquals(label.length, layout.getLineEnd(lastLine))
            assertFalse(layout.isLineEllipsized(lastLine))
            assertTrue(layout.getLineRight(lastLine) <= layout.size.width + 1f)
            assertTrue(layout.getLineBottom(lastLine) <= layout.size.height + 1f)
        }
    }
}
