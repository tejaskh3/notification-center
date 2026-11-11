package com.distractionmanager.domain.focus

import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId

enum class FocusWindowKind {
    HOLD,
    DELIVERY,
}

data class FocusWindow(
    val scheduleId: Long,
    val kind: FocusWindowKind,
    val startDays: Set<DayOfWeek>,
    val startMinute: Int,
    val endMinute: Int,
    val enabled: Boolean = true,
) {
    init {
        require(startMinute in 0 until MINUTES_PER_DAY && endMinute in 0 until MINUTES_PER_DAY) {
            "Focus boundaries must be minutes within a day"
        }
        require(startMinute != endMinute) { "Focus windows must have different start and end times" }
    }
}

sealed interface FocusGate {
    data object Open : FocusGate

    data class HoldWindow(
        val scheduleId: Long,
    ) : FocusGate

    data object OutsideDeliveryWindows : FocusGate
}

/**
 * Evaluates the proposed Focus calendar for one app and profile. The caller supplies that
 * source's windows from the desired revision and handles higher-priority exceptions separately.
 */
fun evaluateFocusGate(
    windows: Iterable<FocusWindow>,
    observedAt: Instant,
    zone: ZoneId,
): FocusGate {
    // Convert the real instant to wall time so both sides of a DST overlap use the same rules.
    val local = observedAt.atZone(zone)
    val minute = local.hour * 60 + local.minute
    var hasDeliveryWindow = false
    var insideDeliveryWindow = false
    var activeHoldId: Long? = null

    for (window in windows) {
        if (!window.enabled) continue
        val active = window.contains(local.dayOfWeek, minute)
        when (window.kind) {
            FocusWindowKind.HOLD -> {
                // Pick a stable reason when multiple hold windows close the same instant.
                if (active && (activeHoldId == null || window.scheduleId < activeHoldId)) {
                    activeHoldId = window.scheduleId
                }
            }

            FocusWindowKind.DELIVERY -> {
                hasDeliveryWindow = true
                insideDeliveryWindow = insideDeliveryWindow || active
            }
        }
    }

    return when {
        activeHoldId != null -> FocusGate.HoldWindow(activeHoldId)
        hasDeliveryWindow && !insideDeliveryWindow -> FocusGate.OutsideDeliveryWindows
        else -> FocusGate.Open
    }
}

private fun FocusWindow.contains(
    day: DayOfWeek,
    minute: Int,
): Boolean {
    if (startMinute < endMinute) {
        return day in startDays && minute in startMinute until endMinute
    }

    return when {
        minute >= startMinute -> day in startDays
        minute < endMinute -> day.minus(1) in startDays
        else -> false
    }
}

private const val MINUTES_PER_DAY = 24 * 60
