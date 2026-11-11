package com.distractionmanager.manager.capture

import com.distractionmanager.domain.capture.NotificationCountObservation
import com.distractionmanager.domain.capture.NotificationEventCounter
import com.distractionmanager.domain.capture.ObservedNotificationCount
import java.time.LocalDate

internal data class PostedNotificationMetadata(
    val observation: NotificationCountObservation,
    val postedAtMillis: Long,
)

/** In-memory lifecycle tracking for one uninterrupted observation session. */
internal class NotificationCountSession(
    ownPackage: String,
    snapshot: List<PostedNotificationMetadata>,
    localDate: LocalDate,
    elapsedMillis: Long,
) {
    // The baseline is deduplication evidence only. Never count what was already active.
    private var counter =
        NotificationEventCounter(ownPackage).reconnected(snapshot.map { it.observation }, localDate, elapsedMillis).state
    private val postTimes = snapshot.associate { it.observation.key to it.postedAtMillis }.toMutableMap()

    fun posted(
        metadata: PostedNotificationMetadata,
        localDate: LocalDate,
        elapsedMillis: Long,
    ): List<ObservedNotificationCount> {
        postTimes[metadata.observation.key] = metadata.postedAtMillis
        val update = counter.posted(metadata.observation, localDate, elapsedMillis)
        counter = update.state
        return update.increments
    }

    fun removed(
        metadata: PostedNotificationMetadata,
        elapsedMillis: Long,
    ) {
        val key = metadata.observation.key
        // A callback for an earlier post cannot close the currently tracked lifecycle.
        if (postTimes[key] != metadata.postedAtMillis) return
        postTimes.remove(key)
        counter = counter.removed(key, elapsedMillis)
    }
}
