package com.distractionmanager.domain.capture

import java.time.LocalDate

data class NotificationCountSource(
    val packageName: String,
    val profileId: Long,
)

data class CountedNotificationKey(
    val source: NotificationCountSource,
    val platformKey: String,
)

/**
 * Message IDs must be fixture-verified identities scoped within the app and profile, including
 * account or conversation scope where needed. Fingerprints must be opaque, normalized payload
 * evidence supplied by the adapter. Omit either when its meaning cannot be established.
 */
data class NotificationCountObservation(
    val key: CountedNotificationKey,
    val isGroupSummary: Boolean = false,
    val verifiedMessageIds: Set<String> = emptySet(),
    val payloadFingerprint: String? = null,
) {
    init {
        require(verifiedMessageIds.none(String::isBlank))
        require(payloadFingerprint == null || payloadFingerprint.isNotBlank())
    }
}

data class ObservedNotificationCount(
    val source: NotificationCountSource,
    val firstObservedDate: LocalDate,
    val count: Int,
)

data class NotificationCountUpdate(
    val state: NotificationEventCounter,
    val increments: List<ObservedNotificationCount>,
)

/** Counts observations only. The elapsed-time input must be monotonic within this state. */
class NotificationEventCounter private constructor(
    private val ownPackage: String,
    private val lastElapsedMillis: Long,
    private val active: Map<CountedNotificationKey, ActiveNotification>,
    private val recent: Map<CountedNotificationKey, RecentNotification>,
) {
    constructor(ownPackage: String) : this(ownPackage, 0, emptyMap(), emptyMap())

    fun posted(
        observation: NotificationCountObservation,
        localDate: LocalDate,
        elapsedMillis: Long,
    ): NotificationCountUpdate = observeAll(listOf(observation), localDate, elapsedMillis, reconcile = false)

    /**
     * Call only when the observed removal belongs to the current lifecycle for this key.
     * This records presence ending and supplies no attribution of who removed the notification.
     */
    fun removed(
        key: CountedNotificationKey,
        elapsedMillis: Long,
    ): NotificationEventCounter {
        val recent = retainedRecentNotifications(elapsedMillis)
        val previous = active[key] ?: return NotificationEventCounter(ownPackage, elapsedMillis, active, recent)
        return NotificationEventCounter(
            ownPackage,
            elapsedMillis,
            active - key,
            recent + (key to RecentNotification(previous, elapsedMillis)),
        )
    }

    /** Reconcile a complete active snapshot. An absent key supplies no payload repost evidence. */
    fun reconnected(
        snapshot: Iterable<NotificationCountObservation>,
        localDate: LocalDate,
        elapsedMillis: Long,
    ): NotificationCountUpdate = observeAll(snapshot, localDate, elapsedMillis, reconcile = true)

    private fun observeAll(
        observations: Iterable<NotificationCountObservation>,
        localDate: LocalDate,
        elapsedMillis: Long,
        reconcile: Boolean,
    ): NotificationCountUpdate {
        val recent = retainedRecentNotifications(elapsedMillis).toMutableMap()
        val nextActive = active.toMutableMap()
        val counts = mutableMapOf<NotificationCountSource, Int>()
        val seen = mutableSetOf<CountedNotificationKey>()
        for (observation in observations) {
            val key = observation.key
            if (key.source.packageName == ownPackage) continue
            seen.add(key)
            if (observation.isGroupSummary) continue
            val previous = nextActive[key]
            val priorRemoval = recent[key]?.notification
            val samePayloadRepost =
                if (previous == null &&
                    observation.payloadFingerprint != null &&
                    observation.payloadFingerprint == priorRemoval?.payloadFingerprint
                ) {
                    priorRemoval
                } else {
                    null
                }

            val count =
                if (observation.verifiedMessageIds.isEmpty()) {
                    if (previous == null && samePayloadRepost == null) 1 else 0
                } else {
                    val newIds =
                        observation.verifiedMessageIds.count { id ->
                            !containsMessage(nextActive, recent, key.source, id)
                        }
                    // When identity first becomes available on an active alert, one ID can
                    // belong to the fallback event that has already been counted for this key.
                    if (previous?.hasUnidentifiedEvent == true) (newIds - 1).coerceAtLeast(0) else newIds
                }
            if (count > 0) counts[key.source] = Math.addExact(counts.getOrDefault(key.source, 0), count)

            val tracked = previous ?: samePayloadRepost?.takeIf { observation.verifiedMessageIds.isEmpty() }
            nextActive[key] =
                ActiveNotification(
                    messageIds = tracked?.messageIds.orEmpty() + observation.verifiedMessageIds,
                    payloadFingerprint = observation.payloadFingerprint,
                    hasUnidentifiedEvent = observation.verifiedMessageIds.isEmpty() && tracked?.hasUnidentifiedEvent != false,
                )
            // Once the key reappears, an earlier removal can no longer establish a later
            // fingerprint repost. Its verified IDs remain usable within their original window.
            if (priorRemoval?.payloadFingerprint != null) {
                if (priorRemoval.messageIds.isEmpty()) {
                    recent.remove(key)
                } else {
                    recent[key] = recent.getValue(key).copy(notification = priorRemoval.copy(payloadFingerprint = null))
                }
            }
        }
        if (reconcile) {
            for (missing in nextActive.keys - seen) {
                val previous = nextActive.remove(missing) ?: continue
                if (previous.messageIds.isNotEmpty()) {
                    recent[missing] = RecentNotification(previous.copy(payloadFingerprint = null), elapsedMillis)
                }
            }
        }

        val nextState = NotificationEventCounter(ownPackage, elapsedMillis, nextActive, recent)
        return NotificationCountUpdate(nextState, counts.map { (source, count) -> ObservedNotificationCount(source, localDate, count) })
    }

    private fun retainedRecentNotifications(elapsedMillis: Long): Map<CountedNotificationKey, RecentNotification> {
        require(elapsedMillis >= lastElapsedMillis) { "Notification observation time must be monotonic" }
        return recent.filterValues { elapsedMillis - it.elapsedMillis <= REPOST_WINDOW_MILLIS }
    }

    private fun containsMessage(
        active: Map<CountedNotificationKey, ActiveNotification>,
        recent: Map<CountedNotificationKey, RecentNotification>,
        source: NotificationCountSource,
        id: String,
    ): Boolean =
        active.any { (key, notification) -> key.source == source && id in notification.messageIds } ||
            recent.any { (key, removal) -> key.source == source && id in removal.notification.messageIds }

    private data class ActiveNotification(
        val messageIds: Set<String>,
        val payloadFingerprint: String?,
        val hasUnidentifiedEvent: Boolean,
    )

    private data class RecentNotification(
        val notification: ActiveNotification,
        val elapsedMillis: Long,
    )

    private companion object {
        const val REPOST_WINDOW_MILLIS = 60_000L
    }
}
