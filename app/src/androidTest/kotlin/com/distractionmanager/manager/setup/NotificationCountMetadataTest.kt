package com.distractionmanager.manager.setup

import android.app.Notification
import android.os.Process
import android.os.UserHandle
import android.service.notification.StatusBarNotification
import androidx.test.platform.app.InstrumentationRegistry
import com.distractionmanager.domain.capture.CountedNotificationKey
import com.distractionmanager.domain.capture.NotificationCountObservation
import com.distractionmanager.domain.capture.NotificationCountSource
import com.distractionmanager.manager.capture.PostedNotificationMetadata
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NotificationCountMetadataTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val source = "com.example.synthetic"

    @Test
    fun extractsOnlyScopedLifecycleMetadataAndGroupSummaryFlag() {
        val posted = notification(source, Process.myUserHandle())

        assertEquals(
            PostedNotificationMetadata(
                NotificationCountObservation(
                    CountedNotificationKey(NotificationCountSource(source, 4), posted.key),
                    isGroupSummary = true,
                ),
                postedAtMillis = 100L,
            ),
            readNotificationCountMetadata(posted, context.packageName, profileId = 4),
        )
    }

    @Test
    fun excludesOwnPackageAndOtherProfile() {
        val otherUser =
            listOf(UserHandle.getUserHandleForUid(0), UserHandle.getUserHandleForUid(100_000))
                .first { it != Process.myUserHandle() }
        assertNull(readNotificationCountMetadata(notification(context.packageName, Process.myUserHandle()), context.packageName, 4))
        assertNull(readNotificationCountMetadata(notification(source, otherUser), context.packageName, 4))
    }

    @Suppress("DEPRECATION")
    private fun notification(
        packageName: String,
        user: UserHandle,
    ) = StatusBarNotification(
        packageName,
        packageName,
        1,
        null,
        Process.myUid(),
        Process.myPid(),
        0,
        Notification
            .Builder(context, "synthetic")
            .setContentTitle("Synthetic title")
            .setContentText("Synthetic body")
            .setGroup("fixture")
            .setGroupSummary(true)
            .build(),
        user,
        100L,
    )
}
