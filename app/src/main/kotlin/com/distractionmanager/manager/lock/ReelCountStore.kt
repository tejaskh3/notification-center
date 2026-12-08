package com.distractionmanager.manager.lock

import android.content.Context
import com.distractionmanager.domain.lock.ReelFeed
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.LocalDate

/** Daily reel counts per feed. Only counts are stored, never what was watched. */
internal data class ReelDay(
    val date: LocalDate,
    val counts: Map<ReelFeed, Int>,
) {
    val total: Int get() = counts.values.sum()
}

internal class ReelCountStore(
    private val context: Context,
) {
    private val preferences = context.getSharedPreferences("reel_counts", Context.MODE_PRIVATE)
    private val mutableToday = MutableStateFlow(day(LocalDate.now()))
    val today: StateFlow<ReelDay> = mutableToday.asStateFlow()

    fun increment(
        feed: ReelFeed,
        date: LocalDate = LocalDate.now(),
    ) {
        val key = key(date, feed)
        preferences.edit().putInt(key, preferences.getInt(key, 0) + 1).apply()
        mutableToday.value = day(date)
        LockWidget.refresh(context)
    }

    fun refresh(date: LocalDate = LocalDate.now()) {
        mutableToday.value = day(date)
    }

    /** Totals for the [days] days ending on [end], oldest first. */
    fun recentTotals(
        days: Int,
        end: LocalDate = LocalDate.now(),
    ): List<ReelDay> = (days - 1 downTo 0).map { day(end.minusDays(it.toLong())) }

    fun prune(
        keepDays: Long,
        today: LocalDate = LocalDate.now(),
    ) {
        val cutoff = today.minusDays(keepDays)
        val editor = preferences.edit()
        for (key in preferences.all.keys) {
            val date = runCatching { LocalDate.parse(key.substringBefore('|')) }.getOrNull()
            if (date == null || date.isBefore(cutoff)) editor.remove(key)
        }
        editor.apply()
    }

    fun clear(): Boolean {
        if (!preferences.edit().clear().commit()) return false
        mutableToday.value = ReelDay(LocalDate.now(), emptyMap())
        return true
    }

    private fun day(date: LocalDate): ReelDay =
        ReelDay(
            date,
            ReelFeed.entries
                .associateWith { preferences.getInt(key(date, it), 0) }
                .filterValues { it > 0 },
        )

    private fun key(
        date: LocalDate,
        feed: ReelFeed,
    ) = "$date|${feed.name}"
}
