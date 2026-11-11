package com.distractionmanager.domain.digest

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
