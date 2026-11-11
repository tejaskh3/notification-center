package com.distractionmanager.manager.capture

import android.content.Context
import android.os.BadParcelableException
import android.os.Process
import android.service.notification.StatusBarNotification
import com.distractionmanager.domain.capture.NotificationSafetyInput
import com.distractionmanager.domain.capture.SourceSafetyContext
import com.distractionmanager.manager.platform.sourceProfileId

internal data class ObservedAlertSource(
    val packageName: String,
    val profileId: Int,
)

/** A listener observation. The Android key and post time do not establish a unique generation. */
internal data class AndroidObservedAlert(
    val source: ObservedAlertSource,
    val sourceKey: String,
    val postedAtMillis: Long,
    val safety: NotificationSafetyInput,
)

/** Observe explicit sources in this app's Android profile. Treat unreadable metadata as unavailable. */
internal fun normalizeObservedAlert(
    context: Context,
    posted: StatusBarNotification,
    approvedSources: Map<ObservedAlertSource, SourceSafetyContext>,
): AndroidObservedAlert? {
    if (approvedSources.isEmpty() || posted.user != Process.myUserHandle() || posted.packageName == context.packageName) {
        return null
    }
    val profileId = sourceProfileId(context, posted.user) ?: return null
    val source = ObservedAlertSource(posted.packageName, profileId)
    val sourceContext = approvedSources[source] ?: return null

    val safety =
        try {
            readCurrentProfileSafetyEvidence(context, posted, sourceContext)
        } catch (_: BadParcelableException) {
            return null
        } catch (_: ClassCastException) {
            return null
        }
    return AndroidObservedAlert(source, posted.key, posted.postTime, safety)
}
