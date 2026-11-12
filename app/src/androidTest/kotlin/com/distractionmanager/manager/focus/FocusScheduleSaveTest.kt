package com.distractionmanager.manager.focus

import androidx.compose.runtime.mutableStateOf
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
import com.distractionmanager.domain.digest.DigestSlotSchedule
import com.distractionmanager.domain.focus.FocusWindowKind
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
import java.time.DayOfWeek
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
            val other =
                schedule.copy(
                    name = "Another window",
                    window =
                        schedule.window.copy(
                            scheduleId = 2,
                            enabled = false,
                            kind = FocusWindowKind.DELIVERY,
                            startDays = setOf(DayOfWeek.MONDAY),
                        ),
                )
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
                        digestSchedule = DigestSlotSchedule(false, emptySet(), emptySet()),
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
            compose.onNodeWithText("Hold during window").performScrollTo().assertIsDisplayed()
            compose.onNodeWithText("Starts every day").performScrollTo().assertIsDisplayed()
            compose.onNode(hasScrollAction()).performScrollToIndex(3)
            compose.onNodeWithContentDescription("Enable Another window").performScrollTo().assertIsDisplayed()
            compose.onNodeWithText("Allow only during window").performScrollTo().assertIsDisplayed()
            compose.onNodeWithText("Starts on Monday").performScrollTo().assertIsDisplayed()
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

    @Test
    fun showsClosedDatesAndWarnsOnlyWhileEveryUpcomingDigestIsBlocked() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = ManagerDatabase.inMemory(context)
        try {
            val store = FocusScheduleStore(database, DigestClockStore(database, Duration.ofSeconds(5)))
            val source = FocusSource("app.synthetic.focus", 0)
            val draft =
                FocusDraft(
                    id = 1,
                    name = "Weekday delivery",
                    kind = FocusWindowKind.DELIVERY,
                    days = DayOfWeek.entries.take(5).toSet(),
                    start = "07:00",
                    end = "22:00",
                    sources = setOf(source),
                )
            val schedule = (draft.validate() as FocusDraftValidation.Ready).schedule
            runBlocking { store.save(readAndroidClock(context), listOf(schedule)) }
            val inbox = InboxStore(database)
            val rules = AppRuleStore(context)
            val digest = mutableStateOf(DigestSlotSchedule(true, setOf(23 * 60), setOf(23 * 60)))
            compose.setContent {
                ManagerTheme {
                    FocusScheduleScreen(
                        store = store,
                        inboxStore = inbox,
                        appRules = rules,
                        digestSchedule = digest.value,
                        resumeRevision = 0,
                        back = {},
                        saveSchedules = { _, _ -> error("Unexpected save") },
                    )
                }
            }
            compose.waitUntil(timeoutMillis = 5_000) {
                compose.onAllNodesWithText("New schedule").fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNode(hasScrollAction()).performScrollToIndex(3)
            compose.onNodeWithText("No delivery time for ${source.packageName}", substring = true).performScrollTo().assertIsDisplayed()
            val warning = "Focus would block every scheduled digest time for ${source.packageName} in the next 7 days."
            compose.onNodeWithText(warning).performScrollTo().assertIsDisplayed()

            compose.runOnIdle {
                digest.value = DigestSlotSchedule(true, setOf(23 * 60, 7 * 60), setOf(23 * 60))
            }
            compose.onNodeWithText(warning).assertDoesNotExist()

            compose.runOnIdle { digest.value = DigestSlotSchedule(false, setOf(23 * 60), setOf(23 * 60)) }
            compose.onNodeWithText(warning).assertDoesNotExist()
        } finally {
            database.close()
        }
    }
}
