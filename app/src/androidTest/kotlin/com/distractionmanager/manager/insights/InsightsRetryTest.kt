package com.distractionmanager.manager.insights

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.platform.app.InstrumentationRegistry
import com.distractionmanager.manager.setup.ManagerTheme
import com.distractionmanager.manager.storage.ManagerDatabase
import com.distractionmanager.manager.storage.NotificationCountStore
import com.distractionmanager.manager.storage.UsageStore
import com.distractionmanager.manager.storage.fixtureExec
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate

class InsightsRetryTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun usageRetryRecoversWithoutLeavingInsights() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = ManagerDatabase.inMemory(context)
        try {
            runBlocking {
                database.fixtureExec(
                    "INSERT INTO notification_daily VALUES ('app.synthetic.insights', 0, ?, 4, 0, 0)",
                    LocalDate.now().toEpochDay(),
                )
                database.fixtureExec("ALTER TABLE usage_window RENAME TO unavailable_usage_window")
            }
            val usage = UsageStore(database)
            val counts = NotificationCountStore(database)
            val display = InsightsDisplayStore(context.getSharedPreferences("insights_retry_test", Context.MODE_PRIVATE))
            compose.setContent {
                ManagerTheme {
                    InsightsRoute(
                        store = usage,
                        notificationCounts = counts,
                        notificationRefreshRevision = 0,
                        notificationCoverageInterrupted = false,
                        prepareWeeklyShare = { null },
                        displayStore = display,
                        saveHidden = { _, _ -> false },
                        refreshRevision = 0,
                        usageGranted = true,
                        usageSettingsUnavailable = false,
                        openUsageSettings = {},
                        backToInbox = { error("The user should remain in Insights") },
                    )
                }
            }

            val list = compose.onNode(hasScrollAction())
            compose.waitUntil(timeoutMillis = 5_000) {
                runCatching { list.performScrollToNode(hasText("Couldn’t load usage.", substring = true)) }.isSuccess
            }
            list.performScrollToNode(hasText("Observed notifications: 4"))
            compose.onNodeWithText("Observed notifications: 4").assertIsDisplayed()

            runBlocking {
                database.fixtureExec("ALTER TABLE unavailable_usage_window RENAME TO usage_window")
            }
            list.performScrollToNode(hasText("Retry loading usage"))
            compose.onNodeWithText("Retry loading usage").performClick()
            compose.waitUntil(timeoutMillis = 5_000) {
                runCatching { list.performScrollToNode(hasText("Recent coverage")) }.isSuccess
            }
            compose.onNodeWithText("Recent coverage").assertIsDisplayed()
            compose.onNodeWithText("Retry loading usage").assertDoesNotExist()
        } finally {
            database.close()
        }
    }
}
