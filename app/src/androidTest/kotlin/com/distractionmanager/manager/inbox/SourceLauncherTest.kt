package com.distractionmanager.manager.inbox

import android.app.Notification
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.os.Process
import android.service.notification.StatusBarNotification
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.distractionmanager.manager.MainActivity
import com.distractionmanager.manager.platform.sourceProfileId
import com.distractionmanager.manager.storage.InboxEntry
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test

class SourceLauncherTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun missingPackageAndOtherProfileLeaveHandoffUnavailable() {
        val launcher = SourceLauncher()
        val ownEntry = entry()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                assertEquals(
                    SourceHandoffResult.UNAVAILABLE,
                    launcher.open(activity, ownEntry.copy(sourcePackage = "com.example.synthetic.missing")),
                )
                assertEquals(
                    SourceHandoffResult.UNAVAILABLE,
                    launcher.open(activity, ownEntry.copy(profileId = ownEntry.profileId xor 1)),
                )
            }
        }
    }

    @Test
    fun aPausedActivityCannotLaunchEvenItsOwnPackage() {
        val launcher = SourceLauncher()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.moveToState(Lifecycle.State.STARTED)
            scenario.onActivity { activity ->
                assertEquals(SourceHandoffResult.UNAVAILABLE, launcher.open(activity, entry()))
            }
        }
    }

    @Test
    fun matchingContentActionIsUsedForItsSavedGeneration() {
        assumeTrue(Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
        val launcher = SourceLauncher()
        val action = activityAction(1)
        val posted = postedWith(action)
        val saved = entry(posted)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                launcher.rememberSaved(activity, saved, posted)
                assertEquals(SourceHandoffResult.CONTENT_ACTION, launcher.open(activity, saved))
            }
        }
    }

    @Test
    fun canceledActionFallsBackToTheSourceApp() {
        val launcher = SourceLauncher()
        val action = activityAction(2)
        val posted = postedWith(action)
        val saved = entry(posted)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                launcher.rememberSaved(activity, saved, posted)
                action.cancel()
                assertEquals(SourceHandoffResult.APP_LAUNCHER, launcher.open(activity, saved))
            }
        }
    }

    @Test
    fun newerGenerationCannotUseAnotherRowsAction() {
        val launcher = SourceLauncher()
        val action = activityAction(3)
        val posted = postedWith(action)
        val saved = entry(posted)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                launcher.rememberSaved(activity, saved, posted)
                assertEquals(SourceHandoffResult.APP_LAUNCHER, launcher.open(activity, saved.copy(generation = 2)))
            }
        }
        action.cancel()
    }

    @Test
    fun broadcastContentActionFallsBackWithoutSendingIt() {
        val launcher = SourceLauncher()
        val action =
            PendingIntent.getBroadcast(
                context,
                4,
                Intent("com.distractionmanager.manager.SYNTHETIC_SOURCE_ACTION").setPackage(context.packageName),
                PendingIntent.FLAG_IMMUTABLE,
            )
        val posted = postedWith(action)
        val saved = entry(posted)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                launcher.rememberSaved(activity, saved, posted)
                assertEquals(SourceHandoffResult.APP_LAUNCHER, launcher.open(activity, saved))
            }
        }
        action.cancel()
    }

    private fun activityAction(request: Int): PendingIntent =
        PendingIntent.getActivity(
            context,
            request,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_ONE_SHOT,
        )

    @Suppress("DEPRECATION")
    private fun postedWith(action: PendingIntent): StatusBarNotification =
        StatusBarNotification(
            context.packageName,
            context.packageName,
            1,
            null,
            Process.myUid(),
            Process.myPid(),
            0,
            Notification().apply { contentIntent = action },
            Process.myUserHandle(),
            1L,
        )

    private fun entry(posted: StatusBarNotification? = null) =
        InboxEntry(
            sourcePackage = context.packageName,
            profileId = checkNotNull(sourceProfileId(context, Process.myUserHandle())),
            sourceKey = posted?.key ?: "synthetic",
            generation = 1,
            postedAtMillis = 1,
            savedAtMillis = 1,
            title = "Synthetic notification",
            preview = null,
            reason = "synthetic",
            ordinaryDisposition = "manual",
            id = 1,
        )
}
