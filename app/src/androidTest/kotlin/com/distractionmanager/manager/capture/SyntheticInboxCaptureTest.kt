package com.distractionmanager.manager.capture

import android.database.SQLException
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.room.Room
import androidx.sqlite.SQLiteDriver
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.test.platform.app.InstrumentationRegistry
import com.distractionmanager.domain.capture.ChatGroupKey
import com.distractionmanager.domain.capture.ChatSource
import com.distractionmanager.domain.capture.DeliveryMode
import com.distractionmanager.domain.capture.GroupBatchException
import com.distractionmanager.domain.capture.SenderIdScope
import com.distractionmanager.domain.capture.VerifiedSenderId
import com.distractionmanager.manager.SpikeMode
import com.distractionmanager.manager.SyntheticTrial
import com.distractionmanager.manager.captureTrial
import com.distractionmanager.manager.inbox.InboxRoute
import com.distractionmanager.manager.inbox.SourceHandoffResult
import com.distractionmanager.manager.rules.AppRuleStore
import com.distractionmanager.manager.rules.AppRulesScreen
import com.distractionmanager.manager.rules.AppSource
import com.distractionmanager.manager.setup.ManagerTheme
import com.distractionmanager.manager.storage.GroupRuleStore
import com.distractionmanager.manager.storage.InboxEntry
import com.distractionmanager.manager.storage.InboxStore
import com.distractionmanager.manager.storage.InboxVerifiedSender
import com.distractionmanager.manager.storage.ManagerDatabase
import com.distractionmanager.manager.storage.VipRuleStore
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
import java.util.concurrent.atomic.AtomicBoolean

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
    fun retryLoadsSavedInboxAfterDatabaseOpenFailure() {
        save(trial, rollback = false)
        database.close()
        val canOpen = AtomicBoolean(false)
        val driver = BundledSQLiteDriver()
        database =
            Room
                .databaseBuilder(context, ManagerDatabase::class.java, context.getDatabasePath(databaseName).path)
                .setDriver(
                    object : SQLiteDriver {
                        override fun open(fileName: String) =
                            if (canOpen.get()) driver.open(fileName) else throw SQLException("Synthetic database open failure")
                    },
                ).build()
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
            compose.onAllNodesWithText("Retry loading notifications").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("Could not load saved notifications.").performScrollTo().assertIsDisplayed()
        canOpen.set(true)
        compose.onNodeWithText("Retry loading notifications").performScrollTo().performClick()
        compose.waitUntil(timeoutMillis = 5_000) {
            compose.onAllNodesWithText(title, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText(title, useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("Retry loading notifications").assertDoesNotExist()
    }

    @Test
    fun failedSourceLaunchShowsFeedbackWhenTheInboxHeaderIsOffScreen() {
        val store = InboxStore(database)
        save(trial, rollback = false)
        val id = runBlocking { store.active(now).single().id }
        repeat(8) { index ->
            save(SyntheticTrial(100L + index, now.toEpochMilli() + index + 1), rollback = false)
        }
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

        val list = compose.onNode(hasScrollAction())
        compose.waitUntil(timeoutMillis = 5_000) { list.fetchSemanticsNode().config[SemanticsProperties.IndexForKey](id) >= 0 }
        list.performScrollToKey(id)
        compose.onNodeWithText("Inbox").assertDoesNotExist()
        compose.onNodeWithText(title).performClick()

        val error = compose.onNodeWithText("The source app could not be opened. This notification is still in your inbox.")
        error.assertIsDisplayed()
        val entry = runBlocking { checkNotNull(store.activeEntry(id, now)) }
        assertEquals(null, entry.readAtMillis)
        compose.onNodeWithText("Dismiss").performClick()
        error.assertDoesNotExist()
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
        var failNextAllow = true
        compose.setContent {
            ManagerTheme {
                InboxRoute(
                    store = store,
                    resumeRevision = 0,
                    openAccessSettings = {},
                    openAppRules = {},
                    openSource = { SourceHandoffResult.UNAVAILABLE },
                    openInsights = {},
                    alwaysAllowApp = {
                        if (failNextAllow) {
                            failNextAllow = false
                            false
                        } else {
                            allowedSources.add(it)
                        }
                    },
                )
            }
        }
        compose.waitUntil(timeoutMillis = 5_000) {
            compose.onAllNodesWithText(title, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText(title, useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("Held by Synthetic capture", useUnmergedTree = true).performScrollTo().assertIsDisplayed()
        compose.onNode(hasScrollAction()).performScrollToIndex(0)
        compose.onNodeWithText("1 unread").assertIsDisplayed()
        compose.onNodeWithText("Always allow app").performScrollTo().performClick()
        compose.onNodeWithText("Cancel").performClick()
        compose.runOnIdle { assertTrue(allowedSources.isEmpty()) }
        compose.onNodeWithText("Always allow app").performScrollTo().performClick()
        compose.onNodeWithText("Always Allow").performClick()
        compose.onNodeWithText("Could not save Always Allow for this app. Try again.").assertIsDisplayed()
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
    fun personViewUsesVerifiedIdentityAcrossRenamesWithoutMergingProfilesOrNamesakes() {
        val store = InboxStore(database)
        val firstPerson = InboxVerifiedSender.from(VerifiedSenderId.StableId("fixture-first", SenderIdScope.DIRECT))
        val namesake = InboxVerifiedSender.from(VerifiedSenderId.StableId("fixture-second", SenderIdScope.DIRECT))
        val sameValueInGroup = firstPerson.copy(scope = SenderIdScope.GROUP)
        val unknown = 1L
        val otherProfile = 2L
        val otherApp = 3L
        val groupContext = 4L
        val renamed = 5L
        val sameName = 6L
        val latest = 7L
        val history = 8L
        val ids =
            runBlocking {
                val savedIds = mutableMapOf<Long, Long>()

                suspend fun savePerson(
                    sequence: Long,
                    sender: InboxVerifiedSender?,
                    label: String = "Alex",
                    profileId: Int = 0,
                    sourcePackage: String = "com.example.messaging",
                ): Long =
                    checkNotNull(
                        store.save(
                            InboxEntry(
                                sourcePackage = sourcePackage,
                                profileId = profileId,
                                sourceKey = "person-$sequence",
                                generation = 1,
                                postedAtMillis = now.toEpochMilli() + sequence,
                                savedAtMillis = now.toEpochMilli(),
                                title = "Fixture message $sequence",
                                preview = "Synthetic message",
                                reason = "APP_MODE",
                                ordinaryDisposition = "BATCH",
                                senderLabel = label,
                                verifiedSender = sender,
                            ),
                        ),
                    ).also { savedIds[sequence] = it }

                store.markHandled(savePerson(history, firstPerson), now)
                savePerson(unknown, null)
                savePerson(otherProfile, firstPerson, profileId = 10)
                savePerson(otherApp, firstPerson, sourcePackage = "com.example.other")
                savePerson(groupContext, sameValueInGroup)
                savePerson(renamed, firstPerson, label = "Older label")
                savePerson(sameName, namesake)
                savePerson(latest, firstPerson)
                savedIds
            }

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

        val list = compose.onNode(hasScrollAction())

        fun indexForKey(key: Any): Int = list.fetchSemanticsNode().config[SemanticsProperties.IndexForKey](key)

        fun rowIndex(sequence: Long): Int = indexForKey(ids.getValue(sequence))

        fun personKey(sequence: Long): String = "person:${ids.getValue(sequence)}"
        compose.waitUntil(timeoutMillis = 5_000) { rowIndex(latest) >= 0 }
        compose.onNodeWithText("By time").assertIsSelected()
        assertEquals(rowIndex(latest) + 1, rowIndex(sameName))
        compose.onNodeWithText("By person").performClick().assertIsSelected()
        assertEquals(rowIndex(latest) + 1, rowIndex(renamed))
        for (separate in listOf(sameName, groupContext, otherApp, otherProfile)) {
            assertEquals(rowIndex(separate) - 1, indexForKey(personKey(separate)))
        }
        assertEquals(rowIndex(unknown) - 1, indexForKey("other-notifications"))
        list.performScrollToKey(personKey(latest))
        compose.onNodeWithText("Alex").assertIsDisplayed()
        list.performScrollToKey("other-notifications")
        compose.onNodeWithText("Other notifications").assertIsDisplayed()

        list.performScrollToIndex(0)
        val search = compose.onNodeWithText("Search app, title, or text")
        // Exercise search without the software keyboard obscuring the results on compact screens.
        search.performSemanticsAction(SemanticsActions.SetText) { it(AnnotatedString("Older label")) }
        compose.waitUntil(timeoutMillis = 5_000) { rowIndex(renamed) >= 0 && rowIndex(latest) < 0 }
        list.performScrollToKey(personKey(renamed))
        compose.onNode(hasText("Older label") and SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)).assertIsDisplayed()

        list.performScrollToIndex(0)
        search.performSemanticsAction(SemanticsActions.SetText) { it(AnnotatedString("")) }
        compose.onNodeWithText("History").performClick()
        compose.waitUntil(timeoutMillis = 5_000) { rowIndex(history) >= 0 }
        assertEquals(rowIndex(history) - 1, indexForKey(personKey(history)))
        compose.onNodeWithText("By person").assertIsSelected()
    }

    @Test
    fun greetingRowExpandsAndConfirmedClearKeepsALaterArrivalAndOpenedMessage() {
        val store = InboxStore(database)
        val group = ChatGroupKey(ChatSource("com.example.messaging", 0), "fixture-conversation")

        suspend fun saveGreeting(sequence: Int): Long =
            checkNotNull(
                store.save(
                    InboxEntry(
                        sourcePackage = group.source.packageName,
                        profileId = 0,
                        sourceKey = "greeting-$sequence",
                        generation = 1,
                        postedAtMillis = now.toEpochMilli() + sequence,
                        savedAtMillis = now.toEpochMilli(),
                        title = "Greeting message $sequence",
                        preview = "Good morning",
                        reason = "APP_MODE",
                        ordinaryDisposition = "BATCH",
                    ),
                    group,
                ),
            )

        val (first, second, third) = runBlocking { listOf(saveGreeting(1), saveGreeting(2), saveGreeting(3)) }
        val opened = mutableListOf<Long>()
        compose.setContent {
            ManagerTheme {
                InboxRoute(
                    store = store,
                    resumeRevision = 0,
                    openAccessSettings = {},
                    openAppRules = {},
                    openSource = {
                        opened.add(it.id)
                        SourceHandoffResult.APP_LAUNCHER
                    },
                    openInsights = {},
                )
            }
        }

        val list = compose.onNode(hasScrollAction())

        fun indexForKey(key: Any): Int = list.fetchSemanticsNode().config[SemanticsProperties.IndexForKey](key)
        val header = "greetings:$third"
        compose.waitUntil(timeoutMillis = 5_000) { indexForKey(header) >= 0 }
        assertEquals(-1, indexForKey(second))
        list.performScrollToKey(header)
        compose.onNodeWithText("3 group greetings").assertIsDisplayed()
        compose.onNodeWithText("Show greetings").performScrollTo().performClick()
        assertTrue(indexForKey(second) > indexForKey(header))

        list.performScrollToKey(third)
        compose.onNodeWithText("Greeting message 3").performClick()
        compose.waitUntil(timeoutMillis = 5_000) { indexForKey(header) < 0 && indexForKey("greetings:$second") >= 0 }
        compose.runOnIdle { assertEquals(listOf(third), opened) }
        list.performScrollToKey("greetings:$second")
        compose.onNodeWithText("Clear all 2 greetings").performScrollTo().performClick()
        compose.onNodeWithText("Cancel").performClick()
        assertEquals(setOf(first, second), runBlocking { store.active(now).map(InboxEntry::id).toSet() })

        compose.onNodeWithText("Clear all 2 greetings").performScrollTo().performClick()
        val later = runBlocking { saveGreeting(4) }
        compose.onNode(hasText("Clear") and hasAnyAncestor(isDialog())).performClick()
        compose.waitUntil(timeoutMillis = 5_000) {
            runBlocking { store.active(now).map(InboxEntry::id) == listOf(later) }
        }
        assertEquals(third, runBlocking { store.history(now).single().id })
    }

    @Test
    fun phoneNumberTrayScopesSearchAndAppClearAndKeepsOpenedRowsInHistory() {
        val store = InboxStore(database)

        suspend fun saveMessage(
            key: String,
            disposition: String,
        ): Long =
            checkNotNull(
                store.save(
                    InboxEntry(
                        sourcePackage = "com.example.messaging",
                        profileId = 0,
                        sourceKey = key,
                        generation = 1,
                        postedAtMillis = now.toEpochMilli(),
                        savedAtMillis = now.toEpochMilli(),
                        title = "+12025550101",
                        preview = key,
                        reason = if (disposition == "STRANGERS") "STRANGERS" else "APP_MODE",
                        ordinaryDisposition = disposition,
                    ),
                ),
            )

        val (active, opened, cleared) =
            runBlocking {
                listOf(
                    saveMessage("fixture active", "BATCH"),
                    saveMessage("fixture opened", "STRANGERS"),
                    saveMessage("fixture cleared", "STRANGERS"),
                )
            }
        compose.setContent {
            ManagerTheme {
                InboxRoute(
                    store = store,
                    resumeRevision = 0,
                    openAccessSettings = {},
                    openAppRules = {},
                    openSource = { SourceHandoffResult.APP_LAUNCHER },
                    openInsights = {},
                )
            }
        }

        val list = compose.onNode(hasScrollAction())

        fun rowIndex(id: Long): Int = list.fetchSemanticsNode().config[SemanticsProperties.IndexForKey](id)
        compose.waitUntil(timeoutMillis = 5_000) { rowIndex(active) >= 0 }
        assertEquals(-1, rowIndex(opened))
        compose
            .onNodeWithText("Phone-number senders")
            .performScrollTo()
            .performClick()
            .assertIsSelected()
        compose.onNodeWithText("Search app, title, or text").performScrollTo().performTextReplacement("fixture")
        compose.waitUntil(timeoutMillis = 5_000) { rowIndex(opened) >= 0 && rowIndex(cleared) >= 0 }
        assertEquals(-1, rowIndex(active))
        list.performScrollToKey(opened)
        compose.onNodeWithText("fixture opened").performClick()
        compose.waitUntil(timeoutMillis = 5_000) { rowIndex(opened) < 0 && rowIndex(cleared) >= 0 }

        list.performScrollToIndex(0)
        compose.onNodeWithText("By app").performScrollTo().performClick()
        list.performScrollToKey("app:0:com.example.messaging")
        compose.onNodeWithText("Clear this app").performScrollTo().performClick()
        compose.onNode(hasText("Clear this app") and hasAnyAncestor(isDialog())).performClick()
        compose.waitUntil(timeoutMillis = 5_000) { runBlocking { store.active(now).map(InboxEntry::id) == listOf(active) } }

        list.performScrollToIndex(0)
        compose.onNodeWithText("History").performScrollTo().performClick()
        compose.waitUntil(timeoutMillis = 5_000) { rowIndex(opened) >= 0 }
        assertEquals(-1, rowIndex(cleared))
        assertEquals(-1, rowIndex(active))
    }

    @Test
    fun vipCanBeSavedFromVerifiedInboxAndRemovedAfterItsSourceRowIsGone() {
        val store = InboxStore(database)
        val vip = VipRuleStore(database, store)
        val appRules = AppRuleStore(context)
        val source = AppSource("com.example.synthetic.vip", 0)
        val id =
            runBlocking {
                checkNotNull(
                    store.save(
                        InboxEntry(
                            sourcePackage = source.packageName,
                            profileId = source.profileId,
                            sourceKey = "vip-observation",
                            generation = 1,
                            postedAtMillis = now.toEpochMilli(),
                            savedAtMillis = now.toEpochMilli(),
                            title = "Verified fixture message",
                            preview = null,
                            reason = "APP_MODE",
                            ordinaryDisposition = "BATCH",
                            senderLabel = "Alex",
                            verifiedSender = InboxVerifiedSender.from(VerifiedSenderId.StableId("fixture-vip", SenderIdScope.DIRECT)),
                        ),
                    ),
                )
            }

        compose.setContent {
            var showingRules by remember { mutableStateOf(false) }
            ManagerTheme {
                if (showingRules) {
                    AppRulesScreen(
                        store,
                        appRules,
                        resumeRevision = 0,
                        vipRules = vip,
                        removeVip = { app, ruleId ->
                            vip.remove(ruleId, app.packageName, app.profileId)
                            true
                        },
                        backToInbox = { showingRules = false },
                    )
                } else {
                    InboxRoute(
                        store = store,
                        resumeRevision = 0,
                        openAccessSettings = {},
                        openAppRules = { showingRules = true },
                        openSource = { SourceHandoffResult.UNAVAILABLE },
                        openInsights = {},
                        saveVip = { vip.allowFromActiveEntry(it, now) },
                    )
                }
            }
        }

        val list = compose.onNode(hasScrollAction())
        compose.waitUntil(timeoutMillis = 5_000) { list.fetchSemanticsNode().config[SemanticsProperties.IndexForKey](id) >= 0 }
        list.performScrollToKey(id)
        compose.onNodeWithText("Always allow sender").performScrollTo().performClick()
        compose.onNodeWithText("Cancel").performClick()
        assertTrue(runBlocking { vip.rules(source.packageName, source.profileId).isEmpty() })

        compose.onNodeWithText("Always allow sender").performScrollTo().performClick()
        compose.onNodeWithText("Save VIP").performClick()
        compose.waitUntil(timeoutMillis = 5_000) { runBlocking { vip.rules(source.packageName, source.profileId).size == 1 } }
        runBlocking { store.clear(id) }

        list.performScrollToIndex(0)
        compose.onNodeWithText("App rules").performScrollTo().performClick()
        compose.onNodeWithText("Find an app").performTextReplacement("synthetic.vip")
        compose.waitUntil(timeoutMillis = 5_000) {
            compose.onAllNodesWithText(source.packageName).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText(source.packageName).performScrollTo().performClick()
        compose.waitUntil(timeoutMillis = 5_000) {
            compose.onAllNodesWithText("Remove VIP for Alex").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("Remove VIP for Alex").performScrollTo().performClick()
        compose.waitUntil(timeoutMillis = 5_000) { runBlocking { vip.rules(source.packageName, source.profileId).isEmpty() } }
    }

    @Test
    fun groupRuleEditorRestoresSavedBatchOptionsAndClearsThemWhenMuted() {
        val store = InboxStore(database)
        val rules = GroupRuleStore(database, store)
        val group = ChatGroupKey(ChatSource("com.example.synthetic.group", 0), "fixture-group")
        val id =
            runBlocking {
                checkNotNull(
                    store.save(
                        InboxEntry(
                            sourcePackage = group.source.packageName,
                            profileId = 0,
                            sourceKey = "observed-group",
                            generation = 1,
                            postedAtMillis = now.toEpochMilli(),
                            savedAtMillis = now.toEpochMilli(),
                            title = "Synthetic group message",
                            preview = null,
                            reason = "APP_MODE",
                            ordinaryDisposition = "BATCH",
                        ),
                        verifiedGroup = group,
                    ),
                )
            }

        compose.setContent {
            ManagerTheme {
                InboxRoute(
                    store = store,
                    resumeRevision = 0,
                    openAccessSettings = {},
                    openAppRules = {},
                    openSource = { SourceHandoffResult.UNAVAILABLE },
                    openInsights = {},
                    groupRules = rules,
                    saveGroupRule = { entry, draft ->
                        rules.saveFromActiveEntry(
                            entry,
                            now,
                            draft.mode,
                            draft.exceptions,
                            draft.urgentPhrases,
                            draft.mentionFallbackName,
                        ) != null
                    },
                )
            }
        }

        val list = compose.onNode(hasScrollAction())
        compose.waitUntil(timeoutMillis = 5_000) { list.fetchSemanticsNode().config[SemanticsProperties.IndexForKey](id) >= 0 }
        list.performScrollToKey(id)

        fun openRule() =
            compose
                .onNodeWithText("Edit group rule")
                .performScrollTo()
                .performSemanticsAction(SemanticsActions.OnClick)
        openRule()
        compose.waitUntil(timeoutMillis = 5_000) { compose.onAllNodesWithText("Batch").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Batch").performScrollTo().performClick()
        compose.onNodeWithText("Allow verified mentions").performScrollTo().performClick()
        compose.onNodeWithText("Name match (optional)").performScrollTo().performTextReplacement("@Alex")
        compose.onNodeWithText("Allow recognized urgent words").performScrollTo().performClick()
        val phrases = compose.onNodeWithText("Urgent phrases").performScrollTo()
        phrases.performTextReplacement("!!!")
        compose.onNodeWithText("Save rule").assertIsNotEnabled()
        phrases.performTextReplacement("Meeting moved\nCafé")
        compose.onNodeWithText("Save rule").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitUntil(timeoutMillis = 5_000) { runBlocking { rules.ruleFor(group)?.allowMentions == true } }
        val saved = runBlocking { checkNotNull(rules.ruleFor(group)) }
        assertEquals(setOf("meeting moved", "café"), saved.captureRule().urgentPhrases)
        assertEquals("@alex", saved.captureRule().mentionFallbackName)
        val savedId = saved.id
        compose.waitUntil(timeoutMillis = 5_000) { compose.onAllNodesWithText("Save rule").fetchSemanticsNodes().isEmpty() }

        openRule()
        compose.waitUntil(
            timeoutMillis = 5_000,
        ) { compose.onAllNodesWithText("Allow verified mentions").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Batch").assertIsSelected()
        compose.onNodeWithText("Allow verified mentions").assertIsOn()
        compose.onNodeWithText("café\nmeeting moved").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("@alex").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Name match (optional)").performScrollTo().performTextReplacement("")
        compose.onNodeWithText("Save rule").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitUntil(timeoutMillis = 5_000) { runBlocking { rules.ruleFor(group)?.mentionFallbackName == null } }
        compose.waitUntil(timeoutMillis = 5_000) { compose.onAllNodesWithText("Save rule").fetchSemanticsNodes().isEmpty() }

        openRule()
        compose.waitUntil(timeoutMillis = 5_000) { compose.onAllNodesWithText("Mute").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Mute").performScrollTo().performClick()
        compose.onNodeWithText("Allow verified mentions").assertDoesNotExist()
        compose.onNodeWithText("Save rule").performClick()
        compose.waitUntil(timeoutMillis = 5_000) { runBlocking { rules.ruleFor(group)?.mode == DeliveryMode.MUTE } }
        val muted = runBlocking { checkNotNull(rules.ruleFor(group)) }
        assertEquals(savedId, muted.id)
        assertEquals(saved.captureRule().urgentPhrases, muted.captureRule().urgentPhrases)
        assertEquals(emptySet<GroupBatchException>(), muted.captureRule().enabledBatchExceptions)
    }

    @Test
    fun groupRuleStaysRemovableWithoutRetainingItsExpiredObservationTitle() {
        val inbox = InboxStore(database)
        val rules = GroupRuleStore(database, inbox)
        val appRules = AppRuleStore(context)
        val source = AppSource("com.example.synthetic.savedgroup", 0)
        val group = ChatGroupKey(ChatSource(source.packageName, source.profileId.toLong()), "fixture-group")
        val title = "Synthetic group message"
        val ruleId =
            runBlocking {
                val entry =
                    checkNotNull(
                        inbox.save(
                            InboxEntry(
                                sourcePackage = source.packageName,
                                profileId = source.profileId,
                                sourceKey = "group-observation",
                                generation = 1,
                                postedAtMillis = now.toEpochMilli(),
                                savedAtMillis = now.toEpochMilli(),
                                title = title,
                                preview = null,
                                reason = "APP_MODE",
                                ordinaryDisposition = "BATCH",
                            ),
                            verifiedGroup = group,
                        ),
                    )
                val rule = checkNotNull(rules.saveFromActiveEntry(entry, now, DeliveryMode.BATCH))
                assertEquals(title, rules.summaries(source.packageName, source.profileId, now).single().observationTitle)
                val afterRetention = now.plusSeconds(31 * 24 * 60 * 60L)
                assertEquals(null, rules.summaries(source.packageName, source.profileId, afterRetention).single().observationTitle)
                inbox.prune(afterRetention)
                rule
            }

        compose.setContent {
            ManagerTheme {
                AppRulesScreen(
                    inbox,
                    appRules,
                    resumeRevision = 0,
                    groupRules = rules,
                    removeGroupRule = { selected, id ->
                        rules.remove(id, selected.packageName, selected.profileId)
                        true
                    },
                    backToInbox = {},
                )
            }
        }

        val list = compose.onNode(hasScrollAction())
        val sourceKey = "${source.profileId}:${source.packageName}"
        compose.waitUntil(timeoutMillis = 5_000) {
            list.fetchSemanticsNode().config[SemanticsProperties.IndexForKey](sourceKey) >= 0
        }
        list.performScrollToKey(sourceKey)
        compose.onNodeWithText(source.packageName).performSemanticsAction(SemanticsActions.OnClick)
        val remove = "Remove Group rule $ruleId (Batch)"
        compose.waitUntil(timeoutMillis = 5_000) { compose.onAllNodesWithText(remove).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Saved message: $title").assertDoesNotExist()
        compose.onNodeWithText(remove).performScrollTo().performClick()
        compose.waitUntil(timeoutMillis = 5_000) { runBlocking { rules.ruleFor(group) == null } }
    }

    @Test
    fun savedFocusAndGroupReasonsDisplayReadableLabels() {
        val store = InboxStore(database)
        val (focus, group) =
            runBlocking {
                val saved =
                    InboxEntry(
                        sourcePackage = "com.example.synthetic",
                        profileId = 0,
                        sourceKey = "hold-reason-fixture",
                        generation = 1,
                        postedAtMillis = now.toEpochMilli(),
                        savedAtMillis = now.toEpochMilli(),
                        title = "Synthetic alert",
                        preview = null,
                        reason = "FOCUS_HOLD",
                        ordinaryDisposition = "INSTANT",
                    )
                val focus = checkNotNull(store.save(saved))
                val group = checkNotNull(store.save(saved.copy(generation = 2, reason = "CHAT_MODE", ordinaryDisposition = "MUTE")))
                focus to group
            }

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
        val list = compose.onNode(hasScrollAction())
        compose.waitUntil(timeoutMillis = 5_000) { list.fetchSemanticsNode().config[SemanticsProperties.IndexForKey](focus) >= 0 }
        list.performScrollToKey(focus)
        compose.onNodeWithText("Held during Focus", useUnmergedTree = true).performScrollTo().assertIsDisplayed()
        list.performScrollToKey(group)
        compose.onNodeWithText("Muted by a group rule", useUnmergedTree = true).performScrollTo().assertIsDisplayed()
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
        compose
            .onNodeWithText("By person")
            .performScrollTo()
            .performClick()
            .assertIsSelected()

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
