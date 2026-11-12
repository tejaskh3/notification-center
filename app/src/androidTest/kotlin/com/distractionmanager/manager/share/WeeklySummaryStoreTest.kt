package com.distractionmanager.manager.share

import androidx.test.platform.app.InstrumentationRegistry
import com.distractionmanager.domain.capture.NotificationCountSource
import com.distractionmanager.domain.capture.ObservedNotificationCount
import com.distractionmanager.domain.capture.RemovalEvidence
import com.distractionmanager.domain.digest.DigestDismissalEvidence
import com.distractionmanager.domain.share.WeeklyCoverage
import com.distractionmanager.manager.storage.ManagerDatabase
import com.distractionmanager.manager.storage.NotificationCountOutcome
import com.distractionmanager.manager.storage.NotificationCountOutcomeIncrement
import com.distractionmanager.manager.storage.NotificationCountStore
import com.distractionmanager.manager.storage.UsageStore
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class WeeklySummaryStoreTest {
    @Test
    fun weeklyCardCountsOnlyConfirmedHoldsWithinTheCompletedWeek() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = ManagerDatabase.inMemory(context)
        try {
            val usage = UsageStore(database)
            val counts = NotificationCountStore(database)
            val sunday = LocalDate.of(2026, 11, 15)
            val saturday = sunday.minusDays(1)
            val firstApp = NotificationCountSource("app.synthetic.first", 0)
            val sameAppOtherProfile = NotificationCountSource(firstApp.packageName, 10)
            val otherApp = NotificationCountSource("app.synthetic.other", 0)
            val confirmed = NotificationCountOutcome.Removal(true, DigestDismissalEvidence.ConfirmedAppRemoval)
            val correlated =
                NotificationCountOutcome.Removal(
                    true,
                    DigestDismissalEvidence.Observed(RemovalEvidence.LISTENER_REMOVAL_MATCHED_REQUEST),
                )

            runBlocking {
                counts.record(
                    expectedRevision = 0,
                    observed =
                        listOf(
                            ObservedNotificationCount(firstApp, saturday, 4),
                            ObservedNotificationCount(sameAppOtherProfile, saturday, 2),
                            ObservedNotificationCount(otherApp, saturday, 8),
                            ObservedNotificationCount(otherApp, sunday, 10),
                        ),
                    outcomes =
                        listOf(
                            NotificationCountOutcomeIncrement(otherApp, saturday, 8, correlated),
                            NotificationCountOutcomeIncrement(otherApp, sunday, 10, confirmed),
                        ),
                )
                val unknown = loadWeeklySummary(usage, counts, ZoneOffset.UTC, sunday)
                assertNull(unknown.observedHeldCount)
                assertEquals(WeeklyCoverage.UNAVAILABLE, unknown.notificationCoverage)

                counts.record(
                    expectedRevision = 1,
                    observed = emptyList(),
                    outcomes =
                        listOf(
                            NotificationCountOutcomeIncrement(firstApp, saturday, 3, confirmed),
                            NotificationCountOutcomeIncrement(sameAppOtherProfile, saturday, 2, confirmed),
                        ),
                )

                val card = loadWeeklySummary(usage, counts, ZoneOffset.UTC, sunday)
                assertEquals(5L, card.observedHeldCount)
                assertEquals(listOf(firstApp.packageName), card.mostHeldAppKeys)
                assertEquals(WeeklyCoverage.PARTIAL, card.notificationCoverage)
            }
        } finally {
            database.close()
        }
    }
}
