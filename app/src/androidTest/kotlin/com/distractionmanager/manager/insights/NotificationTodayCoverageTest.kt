package com.distractionmanager.manager.insights

import android.os.ParcelFileDescriptor
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry
import com.distractionmanager.domain.capture.NotificationCountSource
import com.distractionmanager.domain.capture.ObservedNotificationCount
import com.distractionmanager.manager.setup.ManagerTheme
import com.distractionmanager.manager.storage.ManagerDatabase
import com.distractionmanager.manager.storage.NotificationCountStore
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

class NotificationTodayCoverageTest {
    // Queue Room's asynchronous invalidations so the test clock applies frames on the UI thread.
    @OptIn(ExperimentalTestApi::class)
    @get:Rule
    val compose = createComposeRule(effectContext = StandardTestDispatcher())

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
            val lastInterruption = mutableStateOf<Long?>(null)
            compose.setContent {
                ManagerTheme {
                    NotificationTodayRoute(
                        store,
                        coverageInterrupted = interrupted.value,
                        lastCountInterruption = lastInterruption.value,
                    )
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

            compose.runOnIdle {
                lastInterruption.value = LocalDate.now().toEpochDay()
                interrupted.value = false
            }
            compose.onNodeWithText(interruption).assertDoesNotExist()
            compose
                .onNodeWithText("Notification counting was interrupted on this date. Counts may be incomplete.")
                .assertIsDisplayed()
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

    @Test
    fun showsObservedCountsByAppOnDemand() {
        val database = ManagerDatabase.inMemory(InstrumentationRegistry.getInstrumentation().targetContext)
        try {
            val store = NotificationCountStore(database)
            val today = LocalDate.now()
            runBlocking {
                store.record(
                    expectedRevision = 0,
                    observed =
                        listOf(
                            ObservedNotificationCount(NotificationCountSource("app.synthetic.chat", 0), today, 3),
                            ObservedNotificationCount(NotificationCountSource("app.synthetic.store", 0), today, 6),
                            ObservedNotificationCount(NotificationCountSource("app.synthetic.old", 0), today.minusDays(1), 10),
                        ),
                )
            }
            compose.setContent {
                ManagerTheme { NotificationTodayRoute(store, coverageInterrupted = false) }
            }
            compose.waitUntil(timeoutMillis = 5_000) {
                compose.onAllNodesWithText("Observed notifications: 9").fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithText("app.synthetic.chat").assertDoesNotExist()
            compose.onNodeWithText("Show counts by app").performClick()

            compose.onNodeWithText("app.synthetic.chat").assertIsDisplayed()
            compose.onNodeWithText("Observed notifications: 3").assertIsDisplayed()
            compose.onNodeWithText("app.synthetic.store").assertIsDisplayed()
            compose.onNodeWithText("Observed notifications: 6").assertIsDisplayed()
            compose.onNodeWithText("app.synthetic.old").assertDoesNotExist()
            compose.onNodeWithText("Confirmed holds:", substring = true).assertDoesNotExist()
            compose.onNodeWithText("Left to Android:", substring = true).assertDoesNotExist()

            compose.onNodeWithText("Hide counts by app").performClick()
            compose.onNodeWithText("app.synthetic.chat").assertDoesNotExist()
            compose.onNodeWithText("Observed notifications: 9").assertIsDisplayed()
        } finally {
            database.close()
        }
    }

    @Test
    fun choosesAPastDayAndReturnsToTodayWithoutUsageData() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = ManagerDatabase.inMemory(context)
        try {
            val store = NotificationCountStore(database)
            val today = LocalDate.now()
            val pastDay = today.minusDays(17)
            val pastLabel =
                DateTimeFormatter
                    .ofLocalizedDate(FormatStyle.MEDIUM)
                    .withLocale(context.resources.configuration.locales[0])
                    .format(pastDay)
            runBlocking {
                store.record(
                    expectedRevision = 0,
                    observed =
                        listOf(
                            ObservedNotificationCount(NotificationCountSource("app.synthetic.today", 0), today, 4),
                            ObservedNotificationCount(NotificationCountSource("app.synthetic.past", 0), pastDay, 7),
                        ),
                )
            }
            compose.setContent {
                ManagerTheme { NotificationTodayRoute(store, coverageInterrupted = true) }
            }
            compose.onNodeWithText("Choose notification date").performClick()
            compose.waitUntil(timeoutMillis = 5_000) {
                compose.onAllNodesWithText(pastLabel).fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithText(pastLabel).performClick()

            compose.waitUntil(timeoutMillis = 5_000) {
                compose.onAllNodesWithText("Observed notifications: 7").fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithText("Notifications on $pastLabel").assertIsDisplayed()
            compose.onNodeWithText("Show counts by app").performClick()
            compose.onNodeWithText("app.synthetic.past").assertIsDisplayed()
            compose.onNodeWithText("app.synthetic.today").assertDoesNotExist()
            compose.onNodeWithText("Notification counting is interrupted.", substring = true).assertDoesNotExist()

            compose.onNodeWithText("Choose notification date").performClick()
            compose.onNodeWithText("Today").performClick()
            compose.waitUntil(timeoutMillis = 5_000) {
                compose.onAllNodesWithText("app.synthetic.today").fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithText("Notifications today").assertIsDisplayed()
            compose.onNodeWithText("app.synthetic.past").assertDoesNotExist()
            compose.onNodeWithText("Notification counting is interrupted.", substring = true).assertIsDisplayed()
        } finally {
            database.close()
        }
    }

    @Test
    fun systemTimeZoneChangeUpdatesTheOpenCardWithoutAWrite() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("runTimeZoneChangeSmoke") == "true")
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val originalZone = ZoneId.systemDefault()
        val firstZone = ZoneId.of("Pacific/Pago_Pago")
        val secondZone = ZoneId.of("Pacific/Kiritimati")

        fun setTimeZone(zone: ZoneId) {
            val result = instrumentation.uiAutomation.executeShellCommand("cmd alarm set-timezone ${zone.id}")
            ParcelFileDescriptor.AutoCloseInputStream(result).bufferedReader().use { it.readText() }
        }

        val database = ManagerDatabase.inMemory(instrumentation.targetContext)
        try {
            setTimeZone(firstZone)
            compose.waitUntil(timeoutMillis = 5_000) { ZoneId.systemDefault() == firstZone }
            val store = NotificationCountStore(database)
            val source = NotificationCountSource("app.synthetic.coverage", 0)
            val observedAt = Instant.now()
            runBlocking {
                store.record(
                    expectedRevision = 0,
                    observed =
                        listOf(
                            ObservedNotificationCount(source, observedAt.atZone(firstZone).toLocalDate(), 4),
                            ObservedNotificationCount(source, observedAt.atZone(secondZone).toLocalDate(), 7),
                        ),
                )
            }
            compose.setContent {
                ManagerTheme {
                    NotificationTodayRoute(store, coverageInterrupted = false)
                }
            }
            compose.waitUntil(timeoutMillis = 5_000) {
                compose.onAllNodesWithText("Observed notifications: 4").fetchSemanticsNodes().isNotEmpty()
            }

            setTimeZone(secondZone)

            compose.waitUntil(timeoutMillis = 5_000) {
                compose.onAllNodesWithText("Observed notifications: 7").fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithText("Observed notifications: 4").assertDoesNotExist()
            compose.onNodeWithText("Observed notifications: 7").assertIsDisplayed()
        } finally {
            setTimeZone(originalZone)
            database.close()
        }
    }
}
