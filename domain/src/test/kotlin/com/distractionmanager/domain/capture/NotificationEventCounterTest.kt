package com.distractionmanager.domain.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class NotificationEventCounterTest {
    private val ownPackage = "com.example.manager"
    private val source = NotificationCountSource("com.example.source", 1)
    private val key = CountedNotificationKey(source, "platform-key")
    private val day = LocalDate.of(2026, 11, 7)
    private val nextDay = day.plusDays(1)

    @Test
    fun repeatedPostsAndProgressEditsCountOnceAcrossLocalDates() {
        val initial = NotificationEventCounter(ownPackage).posted(alert(fingerprint = "before"), day, 10)
        val duplicate = initial.state.posted(alert(fingerprint = "before"), day, 11)
        val edited = duplicate.state.posted(alert(fingerprint = "after"), nextDay, 12)
        assertEquals(listOf(ObservedNotificationCount(source, day, 1)), initial.increments)
        assertTrue(duplicate.increments.isEmpty())
        assertTrue(edited.increments.isEmpty())
    }

    @Test
    fun verifiedNewMessageOverridesIdenticalPayloadAndRepeatedHistory() {
        val first = NotificationEventCounter(ownPackage).posted(alert(messages = setOf("message-a")), day, 10)
        val second = first.state.posted(alert(messages = setOf("message-a", "message-b")), nextDay, 11)
        val repeated = second.state.posted(alert(messages = setOf("message-a", "message-b")), nextDay, 12)

        assertEquals(listOf(ObservedNotificationCount(source, day, 1)), first.increments)
        assertEquals(listOf(ObservedNotificationCount(source, nextDay, 1)), second.increments)
        assertTrue(repeated.increments.isEmpty())
    }

    @Test
    fun reconnectDeduplicatesActiveKeysAndVerifiedHistoryAcrossChangedKeys() {
        val counter = NotificationEventCounter(ownPackage)
        val original = alert(messages = setOf("message-a"))
        val first = counter.posted(original, day, 10)
        val rekeyed = original.copy(key = key.copy(platformKey = "new-key"))
        val reconnect = first.state.reconnected(listOf(original, rekeyed), nextDay, 20)
        assertTrue(reconnect.increments.isEmpty())

        val emptySnapshot = reconnect.state.reconnected(emptyList(), nextDay, 30)
        assertTrue(
            emptySnapshot.state
                .posted(rekeyed, nextDay, 31)
                .increments
                .isEmpty(),
        )
        val post = emptySnapshot.state.posted(alert(), nextDay, 31)
        assertEquals(listOf(ObservedNotificationCount(source, nextDay, 1)), post.increments)
    }

    @Test
    fun rapidFallbackRequiresSameKeyAndUnchangedKnownPayload() {
        val active = NotificationEventCounter(ownPackage).posted(alert(), day, 10).state
        val removed = active.removed(key, 20)
        assertTrue(removed.posted(alert(), nextDay, 60_020).increments.isEmpty())
        assertEquals(
            1,
            removed
                .posted(alert(), nextDay, 60_021)
                .increments
                .single()
                .count,
        )
        assertEquals(
            1,
            removed
                .posted(alert(fingerprint = "changed"), nextDay, 21)
                .increments
                .single()
                .count,
        )
        assertEquals(
            1,
            removed
                .posted(alert(fingerprint = null), nextDay, 21)
                .increments
                .single()
                .count,
        )
        val otherKey = key.copy(platformKey = "other-key")
        assertEquals(
            1,
            removed
                .posted(alert().copy(key = otherKey), nextDay, 21)
                .increments
                .single()
                .count,
        )
    }

    @Test
    fun rapidVerifiedRepostUsesStableIdAndDistinctIdStillCounts() {
        val original = alert(messages = setOf("message-a"))
        val active = NotificationEventCounter(ownPackage).posted(original, day, 10).state
        val removed = active.removed(key, 20)
        val rekeyed = original.copy(key = key.copy(platformKey = "new-key"), payloadFingerprint = "edited")
        assertTrue(removed.posted(rekeyed, nextDay, 21).increments.isEmpty())
        assertEquals(
            1,
            removed
                .posted(alert(messages = setOf("message-b")), nextDay, 21)
                .increments
                .single()
                .count,
        )
    }

    @Test
    fun oldRemovalFingerprintCannotBeReusedAfterAnInterveningLifecycle() {
        val first = NotificationEventCounter(ownPackage).posted(alert(), day, 10)
        val removed = first.state.removed(key, 20)
        val second = removed.posted(alert(fingerprint = "changed"), day, 30)
        val absent = second.state.reconnected(emptyList(), day, 40)

        assertEquals(
            1,
            absent.state
                .posted(alert(), day, 50)
                .increments
                .single()
                .count,
        )
    }

    @Test
    fun lateArrivalOfMessageIdentityDoesNotRecountOneExistingEvent() {
        val first = NotificationEventCounter(ownPackage).posted(alert(), day, 10)
        val identified = first.state.posted(alert(messages = setOf("message-a")), day, 11)
        val new = identified.state.posted(alert(messages = setOf("message-a", "message-b")), day, 12)
        assertTrue(identified.increments.isEmpty())
        assertEquals(1, new.increments.single().count)
    }

    @Test
    fun groupParentsAndOwnPostsAreExcludedAndKeysStayScoped() {
        val otherProfile = source.copy(profileId = 2)
        val otherApp = source.copy(packageName = "com.example.other")
        val own = alert().copy(key = key.copy(source = source.copy(packageName = ownPackage)))
        val parent = alert().copy(key = key.copy(platformKey = "parent"), isGroupSummary = true)
        val original = alert(messages = setOf("message-a"))
        val snapshot =
            listOf(
                own,
                parent,
                original,
                original.copy(key = key.copy(source = otherProfile)),
                original.copy(key = key.copy(source = otherApp)),
            )
        val update = NotificationEventCounter(ownPackage).reconnected(snapshot, day, 10)
        assertEquals(
            setOf(source, otherProfile, otherApp).map { ObservedNotificationCount(it, day, 1) }.toSet(),
            update.increments.toSet(),
        )
    }

    private fun alert(
        messages: Set<String> = emptySet(),
        fingerprint: String? = "opaque-fingerprint",
    ) = NotificationCountObservation(key, verifiedMessageIds = messages, payloadFingerprint = fingerprint)
}
