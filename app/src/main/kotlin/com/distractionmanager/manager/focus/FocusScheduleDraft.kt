package com.distractionmanager.manager.focus

import com.distractionmanager.domain.focus.FocusWindow
import com.distractionmanager.domain.focus.FocusWindowKind
import com.distractionmanager.manager.storage.FocusSource
import com.distractionmanager.manager.storage.ScheduledFocusWindow
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

internal data class FocusDraft(
    val id: Long,
    val name: String = "",
    val kind: FocusWindowKind = FocusWindowKind.HOLD,
    val days: Set<DayOfWeek> = DayOfWeek.entries.toSet(),
    val start: String = "22:00",
    val end: String = "07:00",
    val sources: Set<FocusSource> = emptySet(),
    val enabled: Boolean = true,
) {
    fun schedule(): ScheduledFocusWindow? {
        val startMinute = parseMinute(start) ?: return null
        val endMinute = parseMinute(end) ?: return null
        if (name.isBlank() || days.isEmpty() || sources.isEmpty() || startMinute == endMinute) return null
        return ScheduledFocusWindow(FocusWindow(id, kind, days, startMinute, endMinute, enabled), sources, name.trim())
    }
}

private fun parseMinute(text: String): Int? {
    if (text.length != 5 || text[2] != ':' || !text.filterIndexed { index, _ -> index != 2 }.all { it in '0'..'9' }) return null
    val hour = text.take(2).toIntOrNull()?.takeIf { it in 0..23 } ?: return null
    val minute = text.takeLast(2).toIntOrNull()?.takeIf { it in 0..59 } ?: return null
    return hour * 60 + minute
}

internal fun clockText(minute: Int): String =
    LocalTime.of(minute / 60, minute % 60).format(DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT))

internal fun ScheduledFocusWindow.toDraft() =
    FocusDraft(
        window.scheduleId,
        name,
        window.kind,
        window.startDays,
        clockText(window.startMinute),
        clockText(window.endMinute),
        sources,
        window.enabled,
    )
