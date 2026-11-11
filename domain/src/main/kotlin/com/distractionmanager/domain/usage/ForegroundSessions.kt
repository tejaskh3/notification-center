package com.distractionmanager.domain.usage

import java.time.Instant

data class UsageActivity(
    val packageName: String,
    val className: String?,
)

sealed interface ForegroundEvent {
    val at: Instant

    data class Resumed(
        override val at: Instant,
        val activity: UsageActivity,
    ) : ForegroundEvent

    data class Paused(
        override val at: Instant,
        val activity: UsageActivity,
    ) : ForegroundEvent

    data class Shutdown(
        override val at: Instant,
    ) : ForegroundEvent

    data class Startup(
        override val at: Instant,
    ) : ForegroundEvent
}

data class ForegroundCheckpoint(
    val coveredUntil: Instant,
    val activeActivities: Set<UsageActivity>,
)

data class ObservedLaunch(
    val packageName: String,
    val at: Instant,
)

data class ForegroundSessions(
    val spans: List<ForegroundSpan>,
    val launches: List<ObservedLaunch>,
    val checkpoint: ForegroundCheckpoint,
)

/**
 * Reduces one interval whose coverage has been established separately. A checkpoint can seed
 * only the immediately adjacent interval. Replaying an overlapping window requires its own
 * baseline. The order of events that share a timestamp is preserved.
 *
 * Activity class is the finest identity available through the public Android event API.
 * Simultaneous instances of one class cannot be distinguished.
 */
fun reduceForegroundSessions(
    coveredWindow: UsageInterval,
    events: Iterable<ForegroundEvent>,
    previous: ForegroundCheckpoint? = null,
): ForegroundSessions {
    val seed = previous?.takeIf { it.coveredUntil == coveredWindow.start }?.activeActivities.orEmpty()
    val active = seed.associateWithTo(mutableMapOf()) { coveredWindow.start }
    val finished = mutableListOf<ForegroundSpan>()

    for (event in events.sortedBy(ForegroundEvent::at)) {
        if (event.at < coveredWindow.start || event.at >= coveredWindow.endExclusive) continue
        when (event) {
            is ForegroundEvent.Resumed -> active.putIfAbsent(event.activity, event.at)
            is ForegroundEvent.Paused -> {
                for (activity in pausedActivities(event.activity, active.keys)) {
                    val startedAt = active.remove(activity) ?: continue
                    addSpan(finished, activity, startedAt, event.at)
                }
            }
            is ForegroundEvent.Shutdown -> {
                for ((activity, startedAt) in active) addSpan(finished, activity, startedAt, event.at)
                active.clear()
            }
            // An open activity at startup has no observed closing time.
            is ForegroundEvent.Startup -> active.clear()
        }
    }

    for ((activity, startedAt) in active) addSpan(finished, activity, startedAt, coveredWindow.endExclusive)
    val spans =
        finished
            .groupBy(ForegroundSpan::packageName, ForegroundSpan::interval)
            .flatMap { (packageName, intervals) ->
                mergeUsageIntervals(intervals).map { ForegroundSpan(packageName, it) }
            }.sortedWith(compareBy({ it.interval.start }, ForegroundSpan::packageName))

    val seededPackages = seed.mapTo(mutableSetOf(), UsageActivity::packageName)
    val launches =
        spans.mapNotNull { span ->
            val continued = span.interval.start == coveredWindow.start && span.packageName in seededPackages
            if (continued) null else ObservedLaunch(span.packageName, span.interval.start)
        }
    return ForegroundSessions(spans, launches, ForegroundCheckpoint(coveredWindow.endExclusive, active.keys.toSet()))
}

private fun pausedActivities(
    paused: UsageActivity,
    active: Set<UsageActivity>,
): List<UsageActivity> =
    if (paused.className == null) {
        active.filter { it.packageName == paused.packageName }
    } else {
        // If an earlier resume lacked a class, its continuation cannot be verified here.
        listOf(paused, UsageActivity(paused.packageName, null))
    }

private fun addSpan(
    spans: MutableList<ForegroundSpan>,
    activity: UsageActivity,
    start: Instant,
    end: Instant,
) {
    if (start < end) spans += ForegroundSpan(activity.packageName, UsageInterval(start, end))
}
