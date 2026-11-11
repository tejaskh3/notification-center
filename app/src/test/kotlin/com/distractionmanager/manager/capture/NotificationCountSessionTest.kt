package com.distractionmanager.manager.capture

import com.distractionmanager.domain.capture.CountedNotificationKey
import com.distractionmanager.domain.capture.NotificationCountObservation
import com.distractionmanager.domain.capture.NotificationCountSource
import com.distractionmanager.domain.capture.ObservedNotificationCount
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class NotificationCountSessionTest {
    private val source = NotificationCountSource("com.example.synthetic", 1)
    private val date = LocalDate.of(2026, 11, 11)

    @Test
    fun startupAndReconnectBaselinesSuppressExistingNotificationsAndTheirUpdates() {
        val original = metadata("old", 100)
        val session = NotificationCountSession("com.example.manager", listOf(original), date, 10)
        assertTrue(session.posted(original.copy(postedAtMillis = 101), date, 11).isEmpty())

        val new = metadata("new", 200)
        assertEquals(listOf(ObservedNotificationCount(source, date, 1)), session.posted(new, date, 12))
        val reconnected = NotificationCountSession("com.example.manager", listOf(original, new), date, 20)
        assertTrue(reconnected.posted(new, date.plusDays(1), 21).isEmpty())
        assertEquals(
            listOf(ObservedNotificationCount(source, date.plusDays(1), 1)),
            reconnected.posted(metadata("next", 300), date.plusDays(1), 22),
        )
    }

    @Test
    fun anOldRemovalCannotCloseANewerPostWithTheSameKey() {
        val original = metadata("same", 100)
        val updated = original.copy(postedAtMillis = 101)
        val session = NotificationCountSession("com.example.manager", listOf(original), date, 10)
        assertTrue(session.posted(updated, date, 11).isEmpty())
        session.removed(original, 12)
        assertTrue(session.posted(updated, date, 13).isEmpty())

        session.removed(updated, 14)
        assertEquals(
            listOf(ObservedNotificationCount(source, date, 1)),
            session.posted(updated.copy(postedAtMillis = 102), date, 15),
        )
    }

    @Test
    fun groupSummaryDoesNotIncrementTheAggregate() {
        val session = NotificationCountSession("com.example.manager", emptyList(), date, 10)
        val parent = metadata("parent", 100, groupSummary = true)
        assertTrue(session.posted(parent, date, 11).isEmpty())
    }

    private fun metadata(
        key: String,
        postTime: Long,
        groupSummary: Boolean = false,
    ) = PostedNotificationMetadata(
        NotificationCountObservation(CountedNotificationKey(source, key), isGroupSummary = groupSummary),
        postTime,
    )
}
