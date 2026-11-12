package com.distractionmanager.manager.insights

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.test.platform.app.InstrumentationRegistry
import com.distractionmanager.domain.capture.NotificationCountSource
import com.distractionmanager.domain.capture.ObservedNotificationCount
import com.distractionmanager.manager.setup.ManagerTheme
import com.distractionmanager.manager.storage.ManagerDatabase
import com.distractionmanager.manager.storage.NotificationCountStore
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate

class NotificationTodayCoverageTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun interruptionAndNewSavedCountsUpdateWithoutLeavingTheCard() {
        val database = ManagerDatabase.inMemory(InstrumentationRegistry.getInstrumentation().targetContext)
        try {
            val store = NotificationCountStore(database)
            runBlocking {
                val observed = ObservedNotificationCount(NotificationCountSource("app.synthetic.coverage", 0), LocalDate.now(), 4)
                store.record(expectedRevision = 0, observed = listOf(observed))
            }

            val interrupted = mutableStateOf(false)
            compose.setContent {
                ManagerTheme {
                    NotificationTodayRoute(store, coverageInterrupted = interrupted.value)
                }
            }

            val count = "Observed notifications: 4"
            val interruption = "Notification counting is interrupted. Open Access settings to restore the connection."
            compose.waitUntil(timeoutMillis = 5_000) {
                compose.onAllNodesWithText(count).fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithText(interruption).assertDoesNotExist()

            compose.runOnIdle { interrupted.value = true }
            compose.onNodeWithText(interruption).assertIsDisplayed()
            compose.onNodeWithText(count).assertIsDisplayed()

            compose.runOnIdle { interrupted.value = false }
            compose.onNodeWithText(interruption).assertDoesNotExist()
            compose.onNodeWithText(count).assertIsDisplayed()

            runBlocking {
                val observed = ObservedNotificationCount(NotificationCountSource("app.synthetic.coverage", 0), LocalDate.now(), 1)
                store.record(expectedRevision = 1, observed = listOf(observed))
            }
            compose.waitUntil(timeoutMillis = 5_000) {
                compose.onAllNodesWithText("Observed notifications: 5").fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithText("Observed notifications: 5").assertIsDisplayed()
        } finally {
            database.close()
        }
    }
}
