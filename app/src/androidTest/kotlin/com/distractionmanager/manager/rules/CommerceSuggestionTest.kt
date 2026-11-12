package com.distractionmanager.manager.rules

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.platform.app.InstrumentationRegistry
import com.distractionmanager.manager.setup.ManagerTheme
import com.distractionmanager.manager.storage.InboxEntry
import com.distractionmanager.manager.storage.InboxStore
import com.distractionmanager.manager.storage.ManagerDatabase
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import java.time.Instant

class CommerceSuggestionTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun categorySurvivesFailedSaveAndCanBeSavedAndClearedWhileCommerceStaysOff() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = ManagerDatabase.inMemory(context)
        val rules = AppRuleStore(context)
        val source = AppSource("com.phonepe.app", 991)
        val label = "Synthetic payments fixture"
        try {
            val inbox = InboxStore(database)
            val now = Instant.now().toEpochMilli()
            runBlocking {
                inbox.save(
                    InboxEntry(
                        sourcePackage = source.packageName,
                        profileId = source.profileId,
                        sourceKey = "commerce-suggestion-fixture",
                        generation = 1,
                        postedAtMillis = now,
                        savedAtMillis = now,
                        title = "Synthetic alert",
                        preview = null,
                        reason = "APP_MODE",
                        ordinaryDisposition = "BATCH",
                        sourceLabel = label,
                    ),
                )
            }
            var failNextSave = true
            compose.setContent {
                ManagerTheme {
                    AppRulesScreen(
                        inbox,
                        rules,
                        resumeRevision = 0,
                        saveRule = { editedSource, settings ->
                            if (failNextSave) {
                                failNextSave = false
                                false
                            } else {
                                rules.saveDurably(editedSource, settings)
                            }
                        },
                        backToInbox = {},
                    )
                }
            }

            compose.onNodeWithText("Find an app").performTextReplacement(source.packageName)
            compose.waitUntil(timeoutMillis = 5_000) {
                compose.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithText(label).performClick()
            compose.onNodeWithText("Suggested category: Fintech").performScrollTo().assertIsDisplayed()
            compose.onNodeWithText("Filter commerce alerts").performScrollTo().assertIsOff()
            compose.onNodeWithText("Commerce category: No category").performScrollTo().performClick()
            compose.onNodeWithText("Food").performClick()
            compose.onNodeWithText("Save rule").performScrollTo().performClick()
            val saveError = "Could not save the rule. Try again."
            compose.waitUntil(timeoutMillis = 5_000) {
                compose.onAllNodesWithText(saveError).fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithText(saveError).performScrollTo().assertIsDisplayed()
            compose.onNodeWithText("Commerce category: Food").performScrollTo().assertIsDisplayed()
            assertNull(AppRuleStore(context).get(source).commerceCategory)
            compose.onNodeWithText("Save rule").performScrollTo().performClick()
            compose.waitUntil(timeoutMillis = 5_000) {
                compose.onAllNodesWithText("Save rule").fetchSemanticsNodes().isEmpty()
            }
            assertEquals(CommerceCategory.FOOD, AppRuleStore(context).get(source).commerceCategory)
            assertFalse(rules.get(source).commerceEnabled)

            compose.onNodeWithText(label).performClick()
            compose.onNodeWithText("Commerce category: Food").performScrollTo().performClick()
            compose.onNodeWithText("No category").performClick()
            compose.onNodeWithText("Save rule").performScrollTo().performClick()
            compose.waitUntil(timeoutMillis = 5_000) {
                compose.onAllNodesWithText("Save rule").fetchSemanticsNodes().isEmpty()
            }
            assertNull(AppRuleStore(context).get(source).commerceCategory)
            assertFalse(rules.get(source).commerceEnabled)
        } finally {
            rules.save(source, AppRuleSettings())
            database.close()
        }
    }
}
