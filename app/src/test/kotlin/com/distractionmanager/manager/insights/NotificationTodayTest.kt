package com.distractionmanager.manager.insights

import com.distractionmanager.manager.storage.DailyNotificationCountRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class NotificationTodayTest {
    private val date = LocalDate.of(2026, 11, 11).toEpochDay()

    @Test
    fun noRowsMeansNoObservedData() {
        assertNull(summarizeObservedNotifications(emptyList()))
    }

    @Test
    fun observationOnlyRowsDoNotImplyZeroConfirmedOrLeftToAndroid() {
        val rows = listOf(row(profileId = 0, observed = 4), row(profileId = 10, observed = 2))

        assertEquals(
            ObservedNotificationTotals(observed = 6, leftToAndroid = null, confirmedHeld = null),
            summarizeObservedNotifications(rows),
        )
    }

    @Test
    fun countsOnlyRecordedOutcomesAcrossIndependentProfiles() {
        val rows =
            listOf(
                row(profileId = 0, observed = 4, leftToAndroid = 2),
                row(profileId = 10, observed = 3, confirmedHeld = 1),
            )

        assertEquals(ObservedNotificationTotals(observed = 7, leftToAndroid = 2, confirmedHeld = 1), summarizeObservedNotifications(rows))
    }

    private fun row(
        profileId: Long,
        observed: Long,
        leftToAndroid: Long = 0,
        confirmedHeld: Long = 0,
    ): DailyNotificationCountRecord =
        DailyNotificationCountRecord("com.example.synthetic", profileId, date, observed, leftToAndroid, confirmedHeld)
}
