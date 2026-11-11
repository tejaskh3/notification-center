package com.distractionmanager.manager.insights

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.distractionmanager.manager.R
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.time.temporal.WeekFields
import java.util.Locale

internal fun LazyListScope.trendItems(
    trends: UsageTrends,
    dayCount: Int,
    labels: Map<String, String>,
    openApp: (String) -> Unit,
) {
    item {
        OutlinedCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                InsightsHeading(stringResource(R.string.insights_rolling_period, dayCount))
                UsageAmountText(trends.total, trends.isPartial)
            }
        }
    }
    if (trends.total.coverage == null) return

    item { UsageHeatmap(trends.heatmap) }
    if (trends.apps.isNotEmpty()) {
        item { InsightsHeading(stringResource(R.string.insights_apps)) }
        items(trends.apps, key = { "app:${it.packageName}" }) { app ->
            UsageAppLink(app, labels[app.packageName] ?: app.packageName, openApp)
        }
    }
    item { InsightsHeading(stringResource(R.string.insights_daily_usage)) }
    items(trends.days, key = { "trend:${it.date}" }) { day ->
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(displayDate(day.date), style = MaterialTheme.typography.titleMedium)
            UsageAmountText(day.amount, day.isPartial)
        }
    }
}

internal fun LazyListScope.appDetailItems(
    range: UsageTrendRange,
    packageName: String,
    label: String,
    selectedDate: LocalDate?,
    selectDate: (LocalDate) -> Unit,
) {
    val days = range.appDays(packageName)
    val observedDays = days.filter { it.amount.coverage != null }
    val selected =
        observedDays.firstOrNull { it.date == selectedDate }
            ?: observedDays.firstOrNull { !it.amount.foreground.isZero }
            ?: observedDays.firstOrNull()
    item {
        InsightsHeading(label)
        Text(stringResource(R.string.insights_daily_usage))
    }
    items(days, key = { "app-day:${it.date}" }) { day ->
        val expanded = day.date == selected?.date
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (day.amount.coverage == null) {
                Text(displayDate(day.date), style = MaterialTheme.typography.titleMedium)
                UsageAmountText(day.amount, day.isPartial, R.string.insights_app_foreground_time)
            } else {
                OutlinedCard(
                    onClick = { selectDate(day.date) },
                    modifier = Modifier.fillMaxWidth().semantics { this.selected = expanded },
                ) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(displayDate(day.date), style = MaterialTheme.typography.titleMedium)
                        UsageAmountText(day.amount, day.isPartial, R.string.insights_app_foreground_time)
                    }
                }
            }

            if (expanded) {
                AppHourlyUsage(range.appHours(packageName, day.date))
            }
        }
    }
}

@Composable
internal fun UsageAppLink(
    app: AppForeground,
    label: String,
    openApp: (String) -> Unit,
) {
    TextButton(onClick = { openApp(app.packageName) }) {
        Text(stringResource(R.string.insights_app_time, label, formatUsageDuration(app.duration)))
    }
}

@Composable
private fun UsageAmountText(
    amount: UsageAmount,
    isPartial: Boolean,
    @StringRes foregroundLabel: Int = R.string.insights_foreground_time,
) {
    val coverage = amount.coverage
    if (coverage == null) {
        Text(stringResource(R.string.insights_no_observed_data))
        return
    }
    val coverageLabel = if (isPartial) R.string.insights_partial_coverage else R.string.insights_observed_coverage
    Text(stringResource(foregroundLabel, formatUsageDuration(amount.foreground)))
    Text(stringResource(coverageLabel, formatUsageDuration(coverage)))
}

@Composable
private fun AppHourlyUsage(hours: List<AppUsageHour>) {
    val repeated = hours.groupingBy { it.bucket.hour }.eachCount()
    Column(Modifier.padding(start = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.insights_observed_hours), style = MaterialTheme.typography.titleMedium)
        for (hour in hours) {
            val time = displayHour(hour.bucket.hour)
            val hourLabel =
                if (repeated.getValue(hour.bucket.hour) > 1) {
                    stringResource(R.string.insights_hour_offset, time, hour.bucket.offset.id)
                } else {
                    time
                }
            Column {
                Text(hourLabel, style = MaterialTheme.typography.labelLarge)
                Text(activitySummary(hour.amount))
                if (hour.launches > 0) {
                    val count = hour.launches.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
                    Text(pluralStringResource(R.plurals.insights_launches, count, hour.launches))
                }
            }
        }
    }
}

@Composable
private fun UsageHeatmap(heatmap: Map<HourOfWeek, UsageAmount>) {
    val locale = Locale.getDefault()
    val firstDay = WeekFields.of(locale).firstDayOfWeek
    val hourLabels =
        remember(locale) {
            val format = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale)
            List(24) { hour -> format.format(LocalTime.of(hour, 0)) }
        }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        InsightsHeading(stringResource(R.string.insights_heatmap))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(44.dp))
            for (hour in 0..18 step 6) {
                Text(
                    hourLabels[hour],
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                )
            }
        }
        for (dayOffset in 0L..6L) {
            val day = firstDay.plus(dayOffset)
            val fullDayName = day.getDisplayName(TextStyle.FULL, locale)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    day.getDisplayName(TextStyle.SHORT, locale),
                    Modifier.width(44.dp),
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                )
                for (hour in 0..23) {
                    HeatmapCell(fullDayName, hourLabels[hour], heatmap[HourOfWeek(day, hour)], Modifier.weight(1f))
                }
            }
        }
        Text(stringResource(R.string.insights_heatmap_legend), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun HeatmapCell(
    dayLabel: String,
    hourLabel: String,
    amount: UsageAmount?,
    modifier: Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val description =
        stringResource(
            R.string.insights_heatmap_cell,
            dayLabel,
            hourLabel,
            amount?.let { activitySummary(it) } ?: stringResource(R.string.insights_no_observed_data),
        )
    val fill =
        if (amount == null) {
            colors.background
        } else {
            lerp(colors.secondaryContainer, colors.primary, amount.activityFraction())
        }
    Box(
        modifier
            .height(14.dp)
            .padding(horizontal = 1.dp)
            .border(1.dp, colors.outlineVariant)
            .background(fill)
            .semantics { contentDescription = description },
    )
}

@Composable
private fun activitySummary(amount: UsageAmount): String {
    val coverage = amount.coverage ?: return stringResource(R.string.insights_no_observed_data)
    return stringResource(
        R.string.insights_hour_activity,
        formatUsageDuration(amount.foreground),
        formatUsageDuration(coverage),
    )
}

private fun displayDate(date: LocalDate): String = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).format(date)

private fun displayHour(hour: Int): String = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).format(LocalTime.of(hour, 0))
