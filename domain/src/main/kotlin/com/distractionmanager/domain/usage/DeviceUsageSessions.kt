package com.distractionmanager.domain.usage

import java.time.Instant

enum class ScreenState { INTERACTIVE, NON_INTERACTIVE }

sealed interface DeviceUsageEvent {
    val at: Instant

    data class ScreenChanged(
        override val at: Instant,
        val state: ScreenState,
    ) : DeviceUsageEvent

    /** The keyguard being hidden is an unlock proxy reported by Android. */
    data class KeyguardHidden(
        override val at: Instant,
    ) : DeviceUsageEvent
}

data class DeviceUsageCheckpoint(
    val coveredUntil: Instant,
    val screenState: ScreenState?,
)

data class DeviceUsageSessions(
    val screenStateCoverage: UsageInterval?,
    val interactiveSpans: List<UsageInterval>,
    val observedUnlocks: Set<Instant>,
    val checkpoint: DeviceUsageCheckpoint,
)

/** Reduces a verified, uninterrupted event window. An unknown screen state starts at its first observed edge. */
fun reduceDeviceUsageSessions(
    coveredWindow: UsageInterval,
    events: Iterable<DeviceUsageEvent>,
    previous: DeviceUsageCheckpoint? = null,
): DeviceUsageSessions {
    var state = previous?.takeIf { it.coveredUntil == coveredWindow.start }?.screenState
    var knownSince = coveredWindow.start.takeIf { state != null }
    var interactiveSince = coveredWindow.start.takeIf { state == ScreenState.INTERACTIVE }
    val interactiveSpans = mutableListOf<UsageInterval>()
    val observedUnlocks = mutableSetOf<Instant>()

    for (event in events.sortedBy(DeviceUsageEvent::at)) {
        if (event.at < coveredWindow.start || event.at >= coveredWindow.endExclusive) continue
        when (event) {
            is DeviceUsageEvent.KeyguardHidden -> observedUnlocks.add(event.at)
            is DeviceUsageEvent.ScreenChanged -> {
                if (event.state == state) continue
                if (knownSince == null) knownSince = event.at

                interactiveSince?.let { start ->
                    if (start < event.at) interactiveSpans.add(UsageInterval(start, event.at))
                }
                interactiveSince = event.at.takeIf { event.state == ScreenState.INTERACTIVE }
                state = event.state
            }
        }
    }

    interactiveSince?.let { interactiveSpans.add(UsageInterval(it, coveredWindow.endExclusive)) }
    return DeviceUsageSessions(
        screenStateCoverage = knownSince?.let { UsageInterval(it, coveredWindow.endExclusive) },
        interactiveSpans = interactiveSpans,
        observedUnlocks = observedUnlocks,
        checkpoint = DeviceUsageCheckpoint(coveredWindow.endExclusive, state),
    )
}
