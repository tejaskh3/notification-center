package com.distractionmanager.manager.capture

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.distractionmanager.manager.SpikeMode
import com.distractionmanager.manager.SyntheticTrial
import com.distractionmanager.manager.captureTrial
import com.distractionmanager.manager.inbox.InboxRoute
import com.distractionmanager.manager.inbox.SourceHandoffResult
import com.distractionmanager.manager.rules.AppSource
import com.distractionmanager.manager.setup.ManagerTheme
import com.distractionmanager.manager.storage.InboxEntry
import com.distractionmanager.manager.storage.InboxStore
import com.distractionmanager.manager.storage.ManagerDatabase
import com.distractionmanager.manager.storage.fixtureExec
import com.distractionmanager.manager.storage.writeTransaction
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.time.Instant
import java.util.UUID

/** The spike's save contract with an isolated Room database and the real inbox renderer. */
class SyntheticInboxCaptureTest {
    @get:Rule
    val compose = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val databaseName = "synthetic-inbox-${UUID.randomUUID()}.db"
    private var database = openDatabase()
    private val now = Instant.now()
    private val trial = SyntheticTrial(42, now.toEpochMilli())
    private val title = "Synthetic trial 42"

    @After
    fun deleteFixtureDatabase() {
        database.close()
        context.deleteDatabase(databaseName)
    }

    @Test
    fun committedTrialSurvivesReopenAndAppearsInActiveInbox() {
        var commitObserved = false
        val captured =
            captureTrial(trial, SpikeMode.HOLD, ::save) {
                // The capture callback must see the transaction after it is committed.
                database.close()
                database = openDatabase()
                val titles = runBlocking { InboxStore(database).active(now).map(InboxEntry::title) }
                assertEquals(listOf(title), titles)
                commitObserved = true
            }
        assertTrue(captured)
        assertTrue(commitObserved)

        val store = InboxStore(database)
        val allowedSources = mutableListOf<AppSource>()
        compose.setContent {
            ManagerTheme {
                InboxRoute(
                    store = store,
                    resumeRevision = 0,
                    openAccessSettings = {},
                    openAppRules = {},
                    openSource = { SourceHandoffResult.UNAVAILABLE },
                    openInsights = {},
                    alwaysAllowApp = { allowedSources.add(it) },
                )
            }
        }
        compose.waitUntil(timeoutMillis = 5_000) {
            compose.onAllNodesWithText(title, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText(title, useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("1 unread").assertIsDisplayed()
        compose.onNodeWithText("Always allow app").performScrollTo().performClick()
        compose.onNodeWithText("Cancel").performClick()
        compose.runOnIdle { assertTrue(allowedSources.isEmpty()) }
        compose.onNodeWithText("Always allow app").performScrollTo().performClick()
        compose.onNodeWithText("Always Allow").performClick()
        compose.runOnIdle { assertEquals(listOf(AppSource("com.distractionmanager.spikesource", 0)), allowedSources) }
        compose.onNode(hasScrollAction()).performScrollToIndex(0)
        compose.onNodeWithText("1 unread").assertIsDisplayed()
        compose.onNodeWithText("Mark read").performScrollTo().performClick()
        compose.onNode(hasScrollAction()).performScrollToIndex(0)
        compose.waitUntil(timeoutMillis = 5_000) {
            compose.onAllNodesWithText("0 unread").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("0 unread").assertIsDisplayed()
    }

    @Test
    fun rowsAndUnreadCountUpdateForCommittedWritesWhileInboxStaysOpen() {
        val store = InboxStore(database)
        compose.setContent {
            ManagerTheme {
                InboxRoute(
                    store = store,
                    resumeRevision = 0,
                    openAccessSettings = {},
                    openAppRules = {},
                    openSource = { SourceHandoffResult.UNAVAILABLE },
                    openInsights = {},
                )
            }
        }
        compose.waitUntil(timeoutMillis = 5_000) {
            compose.onAllNodesWithText("0 unread").fetchSemanticsNodes().isNotEmpty()
        }

        assertTrue(captureTrial(trial, SpikeMode.HOLD, ::save) {})
        compose.waitUntil(timeoutMillis = 5_000) {
            compose.onAllNodesWithText("1 unread").fetchSemanticsNodes().isNotEmpty() &&
                compose.onAllNodesWithText(title, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }
        val id = runBlocking { store.active(now).single().id }
        runBlocking { store.markRead(id, Instant.now()) }
        compose.waitUntil(timeoutMillis = 5_000) {
            compose.onAllNodesWithText("0 unread").fetchSemanticsNodes().isNotEmpty() &&
                compose.onAllNodesWithText("Mark read").fetchSemanticsNodes().isEmpty()
        }
    }

    @Test
    fun rolledBackTrialNeverReachesTheSavedCallbackOrInbox() {
        val captured =
            captureTrial(trial, SpikeMode.ROLLBACK_SAVE, ::save) {
                error("Rolled-back trial reached the saved callback")
            }
        assertFalse(captured)
        val entries = runBlocking { InboxStore(database).active(now) }
        assertTrue(entries.isEmpty())
    }

    @Test
    fun importantActionReviewsTextAndSavesOnlyAfterConfirmation() {
        assertTrue(captureTrial(trial, SpikeMode.HOLD, ::save) {})
        val store = InboxStore(database)
        val source = AppSource("com.distractionmanager.spikesource", 0)
        val saved = mutableListOf<Pair<AppSource, String>>()
        val firstWrite = CompletableDeferred<Boolean>()
        var attempts = 0
        compose.setContent {
            ManagerTheme {
                InboxRoute(
                    store = store,
                    resumeRevision = 0,
                    openAccessSettings = {},
                    openAppRules = {},
                    openSource = { SourceHandoffResult.UNAVAILABLE },
                    openInsights = {},
                    commerceEnabled = { it == source },
                    saveCommerceTransaction = { app, text ->
                        if (++attempts == 1) firstWrite.await() else saved.add(app to text)
                    },
                )
            }
        }
        compose.waitUntil(timeoutMillis = 5_000) {
            compose.onAllNodesWithText("This was important").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("This was important").performScrollTo().performClick()
        compose.onNodeWithText("Cancel").performClick()
        compose.runOnIdle { assertTrue(saved.isEmpty()) }
        compose.onNodeWithText("This was important").performClick()
        compose.onNodeWithText("Full notification text").performTextReplacement("Order delivered. Coupon saved.")
        compose.onNodeWithText("Save exact text").performClick()
        compose.onNodeWithText("Saving…").assertIsNotEnabled()
        compose.onNodeWithText("Cancel").assertIsNotEnabled()
        compose.runOnIdle { firstWrite.complete(false) }
        compose.onNodeWithText("Couldn’t save this text.", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Save exact text").performClick()
        compose.runOnIdle { assertEquals(listOf(source to "Order delivered. Coupon saved."), saved) }
    }

    @Test
    fun loadMoreAppendsOlderItemsAndUnreadCountIncludesAllPages() {
        (1L..51L).forEach { save(SyntheticTrial(it, now.toEpochMilli()), rollback = false) }
        compose.setContent {
            ManagerTheme {
                InboxRoute(
                    store = InboxStore(database),
                    resumeRevision = 0,
                    openAccessSettings = {},
                    openAppRules = {},
                    openSource = { SourceHandoffResult.UNAVAILABLE },
                    openInsights = {},
                )
            }
        }
        compose.waitUntil(timeoutMillis = 5_000) {
            compose.onAllNodesWithText("Synthetic trial 51", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("51 unread").assertIsDisplayed()
        val list = compose.onNode(hasScrollAction())
        list.performScrollToKey("more")
        compose.onNodeWithText("Load more").performClick()
        compose.waitUntil(timeoutMillis = 5_000) {
            compose.onAllNodesWithText("Load more").fetchSemanticsNodes().isEmpty() &&
                compose.onAllNodesWithText("Loading saved notifications…").fetchSemanticsNodes().isEmpty()
        }
        list.performScrollToKey(1L)
        compose.onNodeWithText("Synthetic trial 1", useUnmergedTree = true).assertIsDisplayed()

        save(SyntheticTrial(52, now.plusMillis(1).toEpochMilli()), rollback = false)
        list.performScrollToIndex(0)
        compose.waitUntil(timeoutMillis = 5_000) {
            compose.onAllNodesWithText("Synthetic trial 52", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }
        list.performScrollToKey(1L)
        compose.onNodeWithText("Synthetic trial 1", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun committedRepairRecoversTheInboxAfterAStorageError() {
        save(trial, rollback = false)
        runBlocking {
            database.fixtureExec("UPDATE inbox_entry SET compressedPreview = X'00'")
        }
        val store = InboxStore(database)
        compose.setContent {
            ManagerTheme {
                InboxRoute(
                    store = store,
                    resumeRevision = 0,
                    openAccessSettings = {},
                    openAppRules = {},
                    openSource = { SourceHandoffResult.UNAVAILABLE },
                    openInsights = {},
                )
            }
        }
        compose.waitUntil(timeoutMillis = 5_000) {
            runCatching { compose.onNode(hasScrollAction()).performScrollToKey("inbox-load-error") }.isSuccess
        }
        compose.onNodeWithText("Could not load saved notifications.").assertIsDisplayed()
        compose.onNodeWithText("Retry loading notifications").performScrollTo().assertIsDisplayed()
        runBlocking {
            database.fixtureExec("UPDATE inbox_entry SET compressedPreview = NULL")
        }
        compose.waitUntil(timeoutMillis = 5_000) {
            compose.onAllNodesWithText(title, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText(title, useUnmergedTree = true).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun inboxActionsWrapAndKeepMinimumSizeAtLargeText() {
        save(trial, rollback = false)
        val store = InboxStore(database)
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale = 2f)) {
                ManagerTheme {
                    Box(Modifier.width(220.dp)) {
                        InboxRoute(
                            store = store,
                            resumeRevision = 0,
                            openAccessSettings = {},
                            openAppRules = {},
                            openSource = { SourceHandoffResult.UNAVAILABLE },
                            openInsights = {},
                        )
                    }
                }
            }
        }

        val access = compose.onNodeWithText("Access settings").performScrollTo()
        val refresh = compose.onNodeWithText("Refresh").performScrollTo()
        assertTrue(refresh.getUnclippedBoundsInRoot().top > access.getUnclippedBoundsInRoot().top)
        access.assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
        refresh.assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)

        val list = compose.onNode(hasScrollAction())
        compose.waitUntil(timeoutMillis = 5_000) {
            runCatching { list.performScrollToKey(1L) }.isSuccess
        }
        val markRead = compose.onNodeWithText("Mark read").performScrollTo()
        val clear = compose.onNodeWithText("Clear").performScrollTo()
        assertTrue(clear.getUnclippedBoundsInRoot().top > markRead.getUnclippedBoundsInRoot().top)
        markRead.assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
        clear.assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
    }

    private fun save(
        item: SyntheticTrial,
        rollback: Boolean,
    ) = runBlocking {
        database.writeTransaction {
            checkNotNull(
                InboxStore(database).save(
                    InboxEntry(
                        sourcePackage = "com.distractionmanager.spikesource",
                        profileId = 0,
                        sourceKey = "synthetic-${item.id}",
                        generation = 1,
                        postedAtMillis = item.postedAt,
                        savedAtMillis = now.toEpochMilli(),
                        title = "Synthetic trial ${item.id}",
                        preview = "Order delivered.",
                        reason = "Synthetic capture",
                        ordinaryDisposition = "BATCH",
                    ),
                ),
            )
            check(!rollback) { "Injected fixture rollback" }
        }
    }

    private fun openDatabase(): ManagerDatabase = ManagerDatabase.open(context, context.getDatabasePath(databaseName))
}
