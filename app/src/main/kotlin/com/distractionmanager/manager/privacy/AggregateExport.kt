package com.distractionmanager.manager.privacy

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

private const val AGGREGATE_EXPORT_SCHEMA_VERSION = 1
private val packageNamePattern = Regex("[a-zA-Z][a-zA-Z0-9_]*(?:\\.[a-zA-Z][a-zA-Z0-9_]*)*")

enum class AggregateCoverage(
    internal val jsonValue: String,
) {
    UNAVAILABLE("unavailable"),
    PARTIAL("partial"),
    COMPLETE("complete"),
}

data class NotificationTotals(
    val observed: Long,
    val confirmedHeld: Long?,
    val leftToAndroid: Long?,
) {
    init {
        val held = confirmedHeld ?: 0L
        val left = leftToAndroid ?: 0L
        require(observed >= 0 && held in 0..observed && left in 0..(observed - held)) {
            "Notification outcomes must fit within observed notifications"
        }
    }
}

data class AppDailyAggregate(
    val foregroundMillis: Long?,
    val notifications: NotificationTotals?,
) {
    init {
        require(foregroundMillis == null || foregroundMillis >= 0)
    }
}

/** Missing measurements are unknown, including when a source has partial coverage. */
data class DailyAggregate(
    val notificationCoverage: AggregateCoverage,
    val usageCoverage: AggregateCoverage,
    val notifications: NotificationTotals?,
    val screenOnMillis: Long?,
    val unlockProxyCount: Long?,
    val byPackage: Map<String, AppDailyAggregate>,
    val notificationCountingInterrupted: Boolean = false,
) {
    init {
        require(screenOnMillis == null || screenOnMillis >= 0)
        require(unlockProxyCount == null || unlockProxyCount >= 0)
        if (usageCoverage == AggregateCoverage.UNAVAILABLE) {
            require(screenOnMillis == null && unlockProxyCount == null && byPackage.values.all { it.foregroundMillis == null })
        }
        if (notificationCoverage == AggregateCoverage.UNAVAILABLE) {
            require(notifications == null && byPackage.values.all { it.notifications == null })
        }
    }
}

/** The default export accepts aggregate measurements only. Missing dates have no exported observations. */
fun serializeAggregateExport(
    startInclusive: LocalDate,
    endExclusive: LocalDate,
    byDate: Map<LocalDate, DailyAggregate>,
): String {
    require(startInclusive < endExclusive) { "Export date range must be nonempty and ordered" }
    val days = JSONArray()
    for ((date, aggregate) in byDate.toSortedMap()) {
        if (date < startInclusive || date >= endExclusive) continue
        days.put(aggregate.toJson(date))
    }

    return JSONObject()
        .put("schemaVersion", AGGREGATE_EXPORT_SCHEMA_VERSION)
        .put(
            "period",
            JSONObject()
                .put("startInclusive", startInclusive.toString())
                .put("endExclusive", endExclusive.toString()),
        ).put("days", days)
        .toString()
}

private fun DailyAggregate.toJson(date: LocalDate): JSONObject {
    val apps = JSONArray()
    for ((packageName, aggregate) in byPackage.toSortedMap()) {
        require(packageNamePattern.matches(packageName)) { "Export app rows require package names" }
        apps.put(
            JSONObject()
                .put("packageName", packageName)
                .put("foregroundMillis", aggregate.foregroundMillis ?: JSONObject.NULL)
                .put("notifications", aggregate.notifications?.toJson() ?: JSONObject.NULL),
        )
    }

    return JSONObject()
        .put("date", date.toString())
        .put(
            "coverage",
            JSONObject()
                .put("notifications", notificationCoverage.jsonValue)
                .put("usage", usageCoverage.jsonValue)
                .apply { if (notificationCountingInterrupted) put("notificationCountingInterrupted", true) },
        ).put("notifications", notifications?.toJson() ?: JSONObject.NULL)
        .put("screenOnMillis", screenOnMillis ?: JSONObject.NULL)
        .put("unlockProxyCount", unlockProxyCount ?: JSONObject.NULL)
        .put("apps", apps)
}

private fun NotificationTotals.toJson(): JSONObject =
    JSONObject()
        .put("observed", observed)
        .put("confirmedHeld", confirmedHeld ?: JSONObject.NULL)
        .put("leftToAndroid", leftToAndroid ?: JSONObject.NULL)
