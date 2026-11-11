package com.distractionmanager.manager.capture

import android.app.Notification
import android.os.Process
import android.os.UserHandle
import android.service.notification.StatusBarNotification
import androidx.test.platform.app.InstrumentationRegistry
import com.distractionmanager.domain.capture.SafetyDecision
import com.distractionmanager.domain.capture.SourceSafetyContext
import com.distractionmanager.domain.capture.evaluateNotificationSafety
import com.distractionmanager.manager.platform.sourceProfileId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AndroidObservedAlertTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val profileId = checkNotNull(sourceProfileId(context, Process.myUserHandle()))
    private val source = ObservedAlertSource("com.example.synthetic", profileId)
    private val approvedSources = mapOf(source to SourceSafetyContext.NO_CREDIBLE_SAFETY_SIGNAL)

    @Test
    fun observationRequiresExplicitPackageAndProfileAndExcludesOwnNotifications() {
        val alert = posted()
        assertNull(normalizeObservedAlert(context, alert, emptyMap()))
        assertNull(normalizeObservedAlert(context, posted(packageName = "com.example.unapproved"), approvedSources))
        assertNull(
            normalizeObservedAlert(context, alert, mapOf(source.copy(profileId = profileId xor 1) to approvedSources.getValue(source))),
        )

        val ownSource = source.copy(packageName = context.packageName)
        assertNull(
            normalizeObservedAlert(
                context,
                posted(packageName = ownSource.packageName),
                mapOf(ownSource to SourceSafetyContext.NO_CREDIBLE_SAFETY_SIGNAL),
            ),
        )

        val otherUser =
            listOf(UserHandle.getUserHandleForUid(0), UserHandle.getUserHandleForUid(100_000))
                .first { it != Process.myUserHandle() }
        assertNull(normalizeObservedAlert(context, posted(user = otherUser), approvedSources))
    }

    @Test
    fun observationRetainsSourceAndSafetyAcrossSameKeyPosts() {
        val first = posted(category = Notification.CATEGORY_ALARM)
        val replacement = posted(postTime = first.postTime + 1, groupSummary = true)
        val observedFirst = checkNotNull(normalizeObservedAlert(context, first, approvedSources))
        val observedReplacement = checkNotNull(normalizeObservedAlert(context, replacement, approvedSources))

        assertEquals(source, observedFirst.source)
        assertEquals(first.key, observedFirst.sourceKey)
        assertEquals(first.postTime, observedFirst.postedAtMillis)
        assertEquals(observedFirst.sourceKey, observedReplacement.sourceKey)
        assertEquals(replacement.postTime, observedReplacement.postedAtMillis)
        assertEquals(SafetyDecision.LEAVE_PROTECTED_ALERT, evaluateNotificationSafety(observedFirst.safety))
        assertEquals(SafetyDecision.LEAVE_GROUP_SUMMARY, evaluateNotificationSafety(observedReplacement.safety))
    }

    @Test
    fun sensitiveSourceRetainsFailOpenEvidenceForRedactedContent() {
        val alert = posted()
        val approvedSensitiveSource = mapOf(source to SourceSafetyContext.POSSIBLE_SAFETY_ALERT)
        val normalized = checkNotNull(normalizeObservedAlert(context, alert, approvedSensitiveSource))

        assertEquals(SafetyDecision.LEAVE_POSSIBLE_SAFETY_ALERT, evaluateNotificationSafety(normalized.safety))
    }

    @Suppress("DEPRECATION")
    private fun posted(
        packageName: String = source.packageName,
        user: UserHandle = Process.myUserHandle(),
        postTime: Long = 20,
        category: String? = null,
        groupSummary: Boolean = false,
    ): StatusBarNotification =
        StatusBarNotification(
            packageName,
            packageName,
            1,
            null,
            Process.myUid(),
            Process.myPid(),
            0,
            Notification
                .Builder(context, "fixture")
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentText("Content hidden")
                .setCategory(category)
                .setGroup("fixture")
                .setGroupSummary(groupSummary)
                .build(),
            user,
            postTime,
        )
}
