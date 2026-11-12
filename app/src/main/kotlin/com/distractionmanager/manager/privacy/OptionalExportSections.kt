package com.distractionmanager.manager.privacy

import com.distractionmanager.domain.capture.CaptureReason
import com.distractionmanager.domain.capture.DeliveryMode
import com.distractionmanager.domain.focus.FocusWindowKind
import com.distractionmanager.manager.rules.CommerceCategory
import org.json.JSONArray
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.Instant

internal data class ExportRule(
    val packageName: String,
    val mode: DeliveryMode,
    val alwaysAllow: Boolean,
    val commerceEnabled: Boolean = false,
    val commerceCategory: CommerceCategory? = null,
    val phoneNumberSendersEnabled: Boolean = false,
)

internal data class ExportSchedule(
    val name: String,
    val kind: FocusWindowKind,
    val startDays: Set<DayOfWeek>,
    val startMinute: Int,
    val endMinute: Int,
    val enabled: Boolean,
    val packages: Set<String>,
)

internal data class ExportInboxItem(
    val packageName: String,
    val postedAt: Instant,
    val savedAt: Instant,
    val readAt: Instant?,
    val handledAt: Instant?,
    val reason: CaptureReason?,
)

internal data class OptionalExportSections(
    val rules: List<ExportRule>? = null,
    val schedules: List<ExportSchedule>? = null,
    val inbox: List<ExportInboxItem>? = null,
) {
    fun addTo(aggregateJson: String): String {
        if (rules == null && schedules == null && inbox == null) return aggregateJson
        return JSONObject(aggregateJson)
            .apply {
                rules?.let { put("appRules", JSONArray(it.map(ExportRule::toJson))) }
                schedules?.let { put("focusSchedules", JSONArray(it.map(ExportSchedule::toJson))) }
                inbox?.let { put("inbox", JSONArray(it.map(ExportInboxItem::toJson))) }
            }.toString()
    }
}

private fun ExportRule.toJson(): JSONObject =
    JSONObject()
        .put("packageName", packageName)
        .put("mode", mode.name)
        .put("alwaysAllow", alwaysAllow)
        .put("commerceEnabled", commerceEnabled)
        .put("phoneNumberSendersEnabled", phoneNumberSendersEnabled)
        .apply { commerceCategory?.let { put("commerceCategory", it.name) } }

private fun ExportSchedule.toJson(): JSONObject =
    JSONObject()
        .put("name", name)
        .put("kind", kind.name)
        .put("startDays", JSONArray(startDays.sorted().map(DayOfWeek::name)))
        .put("startMinute", startMinute)
        .put("endMinute", endMinute)
        .put("enabled", enabled)
        .put("packages", JSONArray(packages.sorted()))

private fun ExportInboxItem.toJson(): JSONObject =
    JSONObject()
        .put("packageName", packageName)
        .put("postedAt", postedAt.toString())
        .put("savedAt", savedAt.toString())
        .put("readAt", readAt?.toString() ?: JSONObject.NULL)
        .put("handledAt", handledAt?.toString() ?: JSONObject.NULL)
        .put("reason", reason?.name ?: JSONObject.NULL)
