package com.distractionmanager.manager.focus

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextReplacement
import androidx.test.platform.app.InstrumentationRegistry
import com.distractionmanager.manager.platform.readAndroidClock
import com.distractionmanager.manager.rules.AppRuleStore
import com.distractionmanager.manager.setup.ManagerTheme
import com.distractionmanager.manager.storage.DigestClockStore
import com.distractionmanager.manager.storage.FocusScheduleStore
import com.distractionmanager.manager.storage.FocusSource
import com.distractionmanager.manager.storage.InboxStore
import com.distractionmanager.manager.storage.ManagerDatabase
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import java.time.Duration

class FocusScheduleSaveTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun restoredDraftCanBeCorrectedAndRetriedAfterFailedSave() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = ManagerDatabase.inMemory(context)
        val finishSave = CompletableDeferred<Boolean>()
        try {
            val store = FocusScheduleStore(database, DigestClockStore(database, Duration.ofSeconds(5)))
            val validDraft = FocusDraft(id = 1, name = "Synthetic window", sources = setOf(FocusSource("app.synthetic.focus", 0)))
            val schedule = (validDraft.validate() as FocusDraftValidation.Ready).schedule
            val other = schedule.copy(name = "Another window", window = schedule.window.copy(scheduleId = 2, enabled = false))
            runBlocking { store.save(readAndroidClock(context), listOf(schedule, other)) }
            val inbox = InboxStore(database)
            val appRules = AppRuleStore(context)
            val saveStarted = CompletableDeferred<Unit>()
            val restoration = StateRestorationTester(compose)
            restoration.setContent {
                ManagerTheme {
                    FocusScheduleScreen(
                        store = store,
                        inboxStore = inbox,
                        appRules = appRules,
                        resumeRevision = 0,
                        back = { error("Unexpected navigation") },
                        saveSchedules = { _, _ ->
                            saveStarted.complete(Unit)
                            finishSave.await()
                        },
                    )
                }
            }
            compose.waitUntil(timeoutMillis = 5_000) {
                compose.onAllNodes(hasContentDescription("Edit Synthetic window")).fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithContentDescription("Disable Synthetic window").performScrollTo().assertIsDisplayed()
            compose.onNode(hasScrollAction()).performScrollToIndex(3)
            compose.onNodeWithContentDescription("Enable Another window").performScrollTo().assertIsDisplayed()
            compose.onNode(hasScrollAction()).performScrollToIndex(2)
            compose.onNodeWithContentDescription("Edit Synthetic window").performScrollTo().performClick()
            compose.onNodeWithText("Synthetic window").assertIsDisplayed()
            compose.onNodeWithText("22:00").performScrollTo().performTextReplacement("07:00")
            compose.onNodeWithText("Save schedule").performScrollTo().assertIsNotEnabled()
            compose.onNodeWithText("Start and end times must be different.").performScrollTo().assertIsDisplayed()
            restoration.emulateSavedInstanceStateRestore()
            compose.onNode(hasScrollAction()).performScrollToIndex(0)
            compose.waitUntil(timeoutMillis = 5_000) {
                compose.onAllNodesWithText("Edit Focus schedule").fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithText("Start and end times must be different.").performScrollTo().assertIsDisplayed()
            compose.onAllNodesWithText("07:00")[0].performScrollTo().performTextReplacement("21:15")
            compose.onNodeWithText("Start and end times must be different.").assertDoesNotExist()
            compose.onNodeWithText("Save schedule").performScrollTo().performClick()
            compose.waitUntil(timeoutMillis = 5_000) { saveStarted.isCompleted }

            compose.onNodeWithText("21:15").performScrollTo().assertIsNotEnabled()
            compose.onNodeWithText("Save schedule").performScrollTo().assertIsNotEnabled()

            finishSave.complete(false)
            compose.onNode(hasScrollAction()).performScrollToIndex(0)
            compose.waitUntil(timeoutMillis = 5_000) {
                compose.onAllNodesWithText("Couldn’t update Focus schedules. Try again.").fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithText("Couldn’t update Focus schedules. Try again.").assertIsDisplayed()
            compose.onNodeWithText("21:15").performScrollTo().assertIsEnabled()
            compose.onNodeWithText("Save schedule").performScrollTo().assertIsEnabled()
        } finally {
            finishSave.cancel()
            database.close()
        }
    }
}
