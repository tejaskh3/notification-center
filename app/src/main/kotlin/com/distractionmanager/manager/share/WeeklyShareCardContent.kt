package com.distractionmanager.manager.share

import android.content.Context
import com.distractionmanager.domain.share.WeeklyCoverage
import com.distractionmanager.domain.share.WeeklyShareCard
import com.distractionmanager.manager.R
import java.text.NumberFormat
import java.time.Duration
import java.time.format.DateTimeFormatter
import java.time.format.DecimalStyle
import java.time.format.FormatStyle

internal data class WeeklyShareCardContent(
    val dateRange: String,
    val heldCount: String,
    val heldCoverage: String?,
    val leadingAppLabels: List<String>,
    val additionalAppLabel: String?,
    val screenTime: String,
    val screenTimeDetail: String?,
)

internal fun formatWeeklyShareCard(
    context: Context,
    card: WeeklyShareCard,
    resolveAppLabel: (String) -> String?,
): WeeklyShareCardContent {
    val locale = context.resources.configuration.locales[0]
    val dates =
        DateTimeFormatter
            .ofLocalizedDate(FormatStyle.MEDIUM)
            .withLocale(locale)
            .withDecimalStyle(DecimalStyle.of(locale))
    val numbers = NumberFormat.getIntegerInstance(locale)
    val unavailable = context.getString(R.string.weekly_card_unavailable)
    val leadingAppLabels =
        card.mostHeldAppKeys
            .asSequence()
            .mapNotNull { key -> resolveAppLabel(key)?.trim()?.takeIf { it.isNotEmpty() && it != key } }
            .take(VISIBLE_APP_LIMIT)
            .toList()
    val additionalApps = card.mostHeldAppKeys.size - leadingAppLabels.size
    val additionalAppLabel =
        when {
            additionalApps == 0 -> null
            leadingAppLabels.isEmpty() -> context.getString(R.string.weekly_card_app_labels_unavailable)
            else ->
                context.resources.getQuantityString(
                    R.plurals.weekly_card_more_tied_apps,
                    additionalApps,
                    numbers.format(additionalApps),
                )
        }
    val screenTimeDetail =
        when (card.screenTime.coverage) {
            WeeklyCoverage.UNAVAILABLE -> null
            WeeklyCoverage.PARTIAL -> context.getString(R.string.weekly_card_partial_screen_time)
            WeeklyCoverage.COMPLETE -> {
                val change = card.screenTimeComparison?.change
                when {
                    change == null -> context.getString(R.string.weekly_card_no_comparison)
                    change.isZero -> context.getString(R.string.weekly_card_unchanged_screen_time)
                    change.isNegative ->
                        context.getString(R.string.weekly_card_less_screen_time, durationText(context, change.abs(), numbers))
                    else -> context.getString(R.string.weekly_card_more_screen_time, durationText(context, change, numbers))
                }
            }
        }

    return WeeklyShareCardContent(
        dateRange =
            context.getString(
                R.string.weekly_card_date_range,
                dates.format(card.week.startInclusive),
                dates.format(card.week.endExclusive.minusDays(1)),
            ),
        heldCount = card.observedHeldCount?.let(numbers::format) ?: unavailable,
        heldCoverage =
            if (card.notificationCoverage == WeeklyCoverage.PARTIAL) {
                context.getString(R.string.weekly_card_partial_notifications)
            } else {
                null
            },
        leadingAppLabels = leadingAppLabels,
        additionalAppLabel = additionalAppLabel,
        screenTime = card.screenTime.observedDuration?.let { durationText(context, it, numbers) } ?: unavailable,
        screenTimeDetail = screenTimeDetail,
    )
}

private fun durationText(
    context: Context,
    duration: Duration,
    numbers: NumberFormat,
): String {
    val hours = duration.toHours()
    val minutes = duration.toMinutes()
    return when {
        hours > 0 -> context.getString(R.string.weekly_card_hours_minutes, numbers.format(hours), numbers.format(minutes % 60))
        minutes == 0L && !duration.isZero -> context.getString(R.string.weekly_card_under_one_minute)
        else -> context.getString(R.string.weekly_card_minutes, numbers.format(minutes))
    }
}

private const val VISIBLE_APP_LIMIT = 4
