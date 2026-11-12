package com.distractionmanager.manager.capture

import android.app.Notification
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.provider.Telephony
import android.service.notification.StatusBarNotification
import com.distractionmanager.domain.capture.NotificationSafetyInput
import com.distractionmanager.domain.capture.SafetyEvidence
import com.distractionmanager.domain.capture.SourceSafetyContext
import com.distractionmanager.domain.capture.classifyVisibleSafetyText

/**
 * Assesses current-profile alerts using the system's default SMS app. If the SMS role cannot
 * be resolved on a telephony-capable device, unreadable content stays visible.
 */
internal fun readCurrentProfileSafetyEvidence(
    context: Context,
    postedAlert: StatusBarNotification,
    sourceContext: SourceSafetyContext = SourceSafetyContext.NO_CREDIBLE_SAFETY_SIGNAL,
): NotificationSafetyInput {
    if (postedAlert.user != Process.myUserHandle()) {
        return NotificationSafetyInput(
            SourceSafetyContext.POSSIBLE_SAFETY_ALERT,
            SafetyEvidence.INCONCLUSIVE,
            emptyList(),
            isGroupSummary = false,
        )
    }

    val smsPackage =
        try {
            Telephony.Sms.getDefaultSmsPackage(context)
        } catch (_: SecurityException) {
            null
        }
    val smsRoleUnavailable = smsPackage == null && context.packageManager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY)
    val effectiveContext =
        if (postedAlert.packageName == smsPackage || smsRoleUnavailable) {
            SourceSafetyContext.POSSIBLE_SAFETY_ALERT
        } else {
            sourceContext
        }
    return readAndroidSafetyEvidence(context, postedAlert.notification, effectiveContext)
}

/**
 * Reads the whole Android alert without logging, storing, or dereferencing message content URIs.
 * Source context is supplied by the caller using verified role/package/channel evidence.
 * The classifier should return INCONCLUSIVE for missing, generic, or redacted text.
 */
internal fun readAndroidSafetyEvidence(
    context: Context,
    notification: Notification,
    sourceContext: SourceSafetyContext,
    classifyText: (CharSequence) -> SafetyEvidence = ::classifyVisibleSafetyText,
): NotificationSafetyInput {
    val extras = notification.extras ?: Bundle.EMPTY
    val isGroupSummary = notification.flags and Notification.FLAG_GROUP_SUMMARY != 0
    val category = notification.category
    val alert =
        if (category == Notification.CATEGORY_CALL ||
            category == Notification.CATEGORY_ALARM ||
            (category == Notification.CATEGORY_NAVIGATION && notification.flags and Notification.FLAG_ONGOING_EVENT != 0) ||
            (
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    extras.getString(Notification.EXTRA_TEMPLATE) == Notification.CallStyle::class.java.name
            )
        ) {
            AlertTextEvidence(SafetyEvidence.PROTECTED)
        } else {
            classifyAlertText(extras, classifyText)
        }
    if (alert.evidence == SafetyEvidence.PROTECTED || isGroupSummary) {
        return NotificationSafetyInput(sourceContext, alert.evidence, emptyList(), isGroupSummary)
    }

    val messages = readAndroidMessagingStyle(context, notification, extras)
    val messageEvidence =
        messages.style
            ?.let { style ->
                (style.historicMessages + style.messages).map { message ->
                    message.text?.takeIf(CharSequence::isNotBlank)?.let(classifyText) ?: SafetyEvidence.INCONCLUSIVE
                }
            }.orEmpty()
    // Standard extras do not describe the full content of a custom layout.
    return if (alert.incomplete || messages.incomplete || notification.hasOpaqueLayout()) {
        NotificationSafetyInput(
            SourceSafetyContext.POSSIBLE_SAFETY_ALERT,
            alert.evidence,
            messageEvidence + SafetyEvidence.INCONCLUSIVE,
            isGroupSummary = false,
        )
    } else {
        NotificationSafetyInput(sourceContext, alert.evidence, messageEvidence, isGroupSummary = false)
    }
}

@Suppress("DEPRECATION") // Notification exposes its RemoteViews through these fields on supported APIs.
private fun Notification.hasOpaqueLayout(): Boolean = contentView != null || bigContentView != null || headsUpContentView != null

private data class AlertTextEvidence(
    val evidence: SafetyEvidence,
    val incomplete: Boolean = false,
)

@Suppress("DEPRECATION") // The legacy info text can still appear in notifications.
private val supplementaryTextKeys =
    listOf(
        Notification.EXTRA_TITLE,
        Notification.EXTRA_TITLE_BIG,
        Notification.EXTRA_SUMMARY_TEXT,
        Notification.EXTRA_SUB_TEXT,
        Notification.EXTRA_INFO_TEXT,
    )

@Suppress("DEPRECATION") // Typed Bundle getters treat a wrong type as missing.
private fun classifyAlertText(
    extras: Bundle,
    classifyText: (CharSequence) -> SafetyEvidence,
): AlertTextEvidence {
    val supplementary = supplementaryTextKeys.mapNotNull(extras::get)
    if (supplementary.any { it is CharSequence && it.isNotBlank() && classifyText(it) == SafetyEvidence.PROTECTED }) {
        return AlertTextEvidence(SafetyEvidence.PROTECTED)
    }

    val text = extras.get(Notification.EXTRA_TEXT)
    val bigText = extras.get(Notification.EXTRA_BIG_TEXT)
    val lines = extras.get(Notification.EXTRA_TEXT_LINES)
    val incomplete =
        (supplementary + listOfNotNull(text, bigText)).any { it !is CharSequence } ||
            (lines != null && (lines !is Array<*> || lines.any { it !is CharSequence }))
    val bodies = listOf(text, bigText).filterIsInstance<CharSequence>() + (lines as? Array<*>).orEmpty().filterIsInstance<CharSequence>()
    val evidence = bodies.filterNot(CharSequence::isBlank).distinct().map(classifyText)
    val classification =
        when {
            SafetyEvidence.PROTECTED in evidence -> SafetyEvidence.PROTECTED
            evidence.isNotEmpty() && evidence.all { it == SafetyEvidence.ROUTINE } -> SafetyEvidence.ROUTINE
            else -> SafetyEvidence.INCONCLUSIVE
        }
    return AlertTextEvidence(classification, incomplete)
}
