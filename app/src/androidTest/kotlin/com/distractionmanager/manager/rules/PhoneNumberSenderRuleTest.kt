package com.distractionmanager.manager.rules

import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.time.Instant

class PhoneNumberSenderRuleTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun onlyVerifiedProfileCanOptInAndSettingSurvivesReopen() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val rules = AppRuleStore(context)
        val database = ManagerDatabase.inMemory(context)
        val personal = AppSource("com.example.synthetic.phonefilter", 991)
        val work = personal.copy(profileId = 992)
        val switchLabel = "Filter phone-number senders"
        try {
            val inbox = InboxStore(database)
            val now = Instant.now().toEpochMilli()
            runBlocking {
                for ((source, label) in listOf(personal to "Synthetic personal chat", work to "Synthetic work chat")) {
                    inbox.save(
                        InboxEntry(
                            sourcePackage = source.packageName,
                            profileId = source.profileId,
                            sourceKey = "phone-filter-fixture",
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
            }
            compose.setContent {
                ManagerTheme {
                    AppRulesScreen(
                        inbox,
                        rules,
                        resumeRevision = 0,
                        phoneNumberSenderRoutingVerified = { it == personal },
                        backToInbox = {},
                    )
                }
            }
            compose.onNodeWithText("Find an app").performTextReplacement(personal.packageName)
            compose.waitUntil(timeoutMillis = 5_000) {
                compose.onAllNodesWithText("Synthetic personal chat").fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithText("Synthetic personal chat").performScrollTo().performClick()
            compose
                .onNodeWithText(switchLabel)
                .performScrollTo()
                .assertIsOff()
                .performClick()
            compose.onNodeWithText("Save rule").performScrollTo().performClick()
            compose.waitUntil(timeoutMillis = 5_000) {
                compose.onAllNodesWithText("Save rule").fetchSemanticsNodes().isEmpty()
            }
            assertTrue(AppRuleStore(context).get(personal).phoneNumberSendersEnabled)
            assertTrue(personal in rules.configuredSources())
            assertFalse(rules.get(work).phoneNumberSendersEnabled)

            compose.onNodeWithText("Synthetic work chat").performScrollTo().performClick()
            compose.onNodeWithText(switchLabel).assertDoesNotExist()
            compose.onNodeWithText("Back to app rules").performScrollTo().performClick()
            compose.onNodeWithText("Synthetic personal chat").performScrollTo().performClick()
            compose
                .onNodeWithText(switchLabel)
                .performScrollTo()
                .assertIsOn()
                .performClick()
            compose.onNodeWithText("Save rule").performScrollTo().performClick()
            compose.waitUntil(timeoutMillis = 5_000) {
                compose.onAllNodesWithText("Save rule").fetchSemanticsNodes().isEmpty()
            }
            assertFalse(AppRuleStore(context).get(personal).phoneNumberSendersEnabled)
            assertFalse(personal in rules.configuredSources())
        } finally {
            rules.save(personal, AppRuleSettings())
            rules.save(work, AppRuleSettings())
            database.close()
        }
    }
}
