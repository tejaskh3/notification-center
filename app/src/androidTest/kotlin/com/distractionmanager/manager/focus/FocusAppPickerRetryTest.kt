package com.distractionmanager.manager.focus

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.test.platform.app.InstrumentationRegistry
import com.distractionmanager.domain.digest.DigestSlotSchedule
import com.distractionmanager.manager.rules.AppRuleStore
import com.distractionmanager.manager.setup.ManagerTheme
import com.distractionmanager.manager.storage.DigestClockStore
import com.distractionmanager.manager.storage.FocusScheduleStore
import com.distractionmanager.manager.storage.InboxEntry
import com.distractionmanager.manager.storage.InboxStore
import com.distractionmanager.manager.storage.ManagerDatabase
import com.distractionmanager.manager.storage.fixtureExec
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import java.time.Duration

class FocusAppPickerRetryTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun retryLoadsAppsWithoutDiscardingTheFocusDraft() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = ManagerDatabase.inMemory(context)
        try {
            val inbox = InboxStore(database)
            val now = System.currentTimeMillis()
            runBlocking {
                inbox.save(
                    InboxEntry(
                        sourcePackage = "app.synthetic.focus",
                        profileId = 0,
                        sourceKey = "fixture",
                        generation = 1,
                        postedAtMillis = now,
                        savedAtMillis = now,
                        title = "Synthetic alert",
                        preview = null,
                        reason = "Focus fixture",
                        ordinaryDisposition = "BATCH",
                        sourceLabel = "Synthetic Focus source",
                    ),
                )
                database.fixtureExec("ALTER TABLE inbox_entry RENAME TO unavailable_inbox_entry")
            }
            val store = FocusScheduleStore(database, DigestClockStore(database, Duration.ofSeconds(5)))
            val rules = AppRuleStore(context)
            compose.setContent {
                ManagerTheme {
                    FocusScheduleScreen(
                        store = store,
                        inboxStore = inbox,
                        appRules = rules,
                        digestSchedule = DigestSlotSchedule(false, emptySet(), emptySet()),
                        resumeRevision = 0,
                        back = { error("Unexpected navigation") },
                        saveSchedules = { _, _ -> error("Unexpected save") },
                    )
                }
            }
            compose.waitUntil(timeoutMillis = 5_000) {
                compose.onAllNodesWithText("New schedule").fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithText("New schedule").performScrollTo().performClick()
            compose.onNodeWithText("Schedule name").performScrollTo().performTextReplacement("My Focus draft")
            val list = compose.onNode(hasScrollAction())
            list.performScrollToIndex(0)
            val retry = compose.onNodeWithText("Retry")
            retry.performScrollTo().assertIsDisplayed()

            runBlocking {
                database.fixtureExec("ALTER TABLE unavailable_inbox_entry RENAME TO inbox_entry")
            }
            retry.performClick()
            compose.waitUntil(timeoutMillis = 5_000) {
                runCatching { list.performScrollToNode(hasText("Synthetic Focus source", substring = true)) }.isSuccess
            }
            list.performScrollToIndex(0)
            compose.onNodeWithText("Retry").assertDoesNotExist()
            compose.onNodeWithText("My Focus draft").performScrollTo().assertIsDisplayed()
        } finally {
            database.close()
        }
    }
}
