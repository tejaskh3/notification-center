package com.distractionmanager.domain.digest

import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** Identity of a configured wall-clock slot, independent of the device's current zone. */
data class DigestSlotAlias(
    val date: LocalDate,
    val minuteOfDay: Int,
) {
    init {
        require(minuteOfDay in 0 until 24 * 60) { "Digest slot must be a minute within the day" }
    }
}

data class DigestOccurrence(
    val nominalAt: Instant,
    val aliases: Set<DigestSlotAlias>,
)

/**
 * Plans candidate occurrences only. The caller supplies the terminal aliases in the
 * reconciliation horizon, including aliases that were since removed from the configuration.
 * The dispatch ledger must still claim every alias atomically.
 */
fun planDigestOccurrences(
    configuredAliases: Set<DigestSlotAlias>,
    zone: ZoneId,
    terminalAliases: Set<DigestSlotAlias> = emptySet(),
): List<DigestOccurrence> {
    val terminalInstants = terminalAliases.mapTo(mutableSetOf()) { resolveSlot(it, zone) }
    return configuredAliases
        .groupBy { resolveSlot(it, zone) }
        .filterKeys { it !in terminalInstants }
        .map { (instant, aliases) -> DigestOccurrence(instant, aliases.toSet()) }
        .sortedBy(DigestOccurrence::nominalAt)
}

data class DigestSlotSchedule(
    val enabled: Boolean,
    val weekdayMinutes: Set<Int>,
    val weekendMinutes: Set<Int>,
) {
    init {
        for (minutes in listOf(weekdayMinutes, weekendMinutes)) {
            require(minutes.size <= 4) { "A digest day profile permits at most four slots" }
            require(minutes.all { it in 0 until 24 * 60 }) { "Digest slot must be a minute within the day" }
        }
    }

    internal fun minutesOn(date: LocalDate): Set<Int> =
        when (date.dayOfWeek) {
            DayOfWeek.SATURDAY, DayOfWeek.SUNDAY -> weekendMinutes
            else -> weekdayMinutes
        }
}

/** Resolves a configured local-date range with the same gap and overlap rules as dispatch. */
fun planDigestOccurrences(
    schedule: DigestSlotSchedule,
    dates: ClosedRange<LocalDate>,
    zone: ZoneId,
): List<DigestOccurrence> {
    if (!schedule.enabled || dates.isEmpty()) return emptyList()
    val aliases =
        generateSequence(dates.start) { date -> date.takeIf { it < dates.endInclusive }?.plusDays(1) }
            .flatMap { date -> schedule.minutesOn(date).asSequence().map { DigestSlotAlias(date, it) } }
            .toSet()
    return planDigestOccurrences(aliases, zone)
}

data class DigestDispatchPlan(
    val due: DigestOccurrence?,
    val skipped: List<DigestOccurrence>,
    val nextFuture: DigestOccurrence?,
)

private val lateGrace: Duration = Duration.ofHours(2)

/**
 * Reconciles the caller's inclusive local-date horizon. Include dates that can coalesce at its
 * boundary and extend through a future slot if one is needed. Supply terminal aliases including
 * removed slots, so a resolved newer due occurrence cannot cause older work to replay.
 *
 * Skipped entries contain only unresolved aliases and can be claimed with no items. A partially
 * resolved occurrence never authorizes dispatch. On recovery, pass the detection time as
 * [resumeAfter] and retain that anchor so a delayed worker can run its first subsequent slot.
 */
fun planDigestDispatch(
    schedule: DigestSlotSchedule,
    dates: ClosedRange<LocalDate>,
    zone: ZoneId,
    now: Instant,
    clockEpoch: DigestClockEpoch,
    terminalAliases: Set<DigestSlotAlias>,
    resumeAfter: Instant? = null,
): DigestDispatchPlan {
    require(!dates.isEmpty()) { "Digest planning dates must be ordered" }
    if (!schedule.enabled || (schedule.weekdayMinutes.isEmpty() && schedule.weekendMinutes.isEmpty())) {
        return DigestDispatchPlan(null, emptyList(), null)
    }

    val occurrences = planDigestOccurrences(schedule, dates, zone)
    val terminalInstants = terminalAliases.mapTo(mutableSetOf()) { resolveSlot(it, zone) }
    val latestTerminalDue = terminalInstants.filter { it <= now }.maxOrNull()
    val (pastOrPresent, future) = occurrences.partition { it.nominalAt <= now }

    fun canDispatch(occurrence: DigestOccurrence): Boolean =
        occurrence.nominalAt !in terminalInstants &&
            occurrence.nominalAt >= clockEpoch.trustworthyCutoffFrom &&
            (resumeAfter == null || occurrence.nominalAt > resumeAfter)

    val due =
        pastOrPresent.lastOrNull()?.takeIf {
            canDispatch(it) &&
                (latestTerminalDue == null || it.nominalAt > latestTerminalDue) &&
                Duration.between(it.nominalAt, now) <= lateGrace
        }
    val skipped =
        pastOrPresent.filterNot { it == due }.mapNotNull { occurrence ->
            val unresolved = occurrence.aliases - terminalAliases
            occurrence.copy(aliases = unresolved).takeIf { unresolved.isNotEmpty() }
        }

    return DigestDispatchPlan(due, skipped, future.firstOrNull(::canDispatch))
}

private fun resolveSlot(
    alias: DigestSlotAlias,
    zone: ZoneId,
): Instant {
    val time = LocalTime.of(alias.minuteOfDay / 60, alias.minuteOfDay % 60)
    val configured = alias.date.atTime(time)
    val rules = zone.rules
    // The first offset during an overlap is the one in effect for the first occurrence.
    val offset = rules.getValidOffsets(configured).firstOrNull()
    if (offset != null) return configured.toInstant(offset)

    val gap = checkNotNull(rules.getTransition(configured))
    val afterGap = gap.dateTimeAfter
    val firstWholeMinute = if (afterGap.second == 0) afterGap else afterGap.withSecond(0).plusMinutes(1)
    return firstWholeMinute.toInstant(gap.offsetAfter)
}
