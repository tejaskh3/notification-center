package com.distractionmanager.manager.inbox

import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.Context
import android.os.Build
import android.os.Process
import android.service.notification.StatusBarNotification
import android.util.LruCache
import androidx.activity.ComponentActivity
import androidx.annotation.MainThread
import androidx.lifecycle.Lifecycle
import com.distractionmanager.manager.platform.sourceProfileId
import com.distractionmanager.manager.storage.InboxEntry

internal enum class SourceHandoffResult {
    CONTENT_ACTION,
    APP_LAUNCHER,
    UNAVAILABLE,
}

/** Keeps source launch capabilities in memory and scoped to a saved notification generation. */
internal class SourceLauncher {
    private val contentActions = LruCache<SavedGeneration, PendingIntent>(64)

    /** Use the original listener snapshot after the corresponding generation commits. */
    @MainThread
    fun rememberSaved(
        context: Context,
        entry: InboxEntry,
        posted: StatusBarNotification,
    ) {
        val key = entry.savedGeneration() ?: return
        val currentUser = Process.myUserHandle()
        if (posted.user != currentUser ||
            sourceProfileId(context, currentUser) != key.profileId ||
            posted.packageName != key.sourcePackage ||
            posted.key != key.sourceKey ||
            posted.postTime != entry.postedAtMillis
        ) {
            return
        }
        val action = posted.notification.contentIntent ?: return
        // Earlier releases cannot verify that this token launches an activity.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || !action.isActivity) return
        if (action.creatorPackage != key.sourcePackage || action.creatorUserHandle != currentUser) return
        contentActions.put(key, action)
    }

    /** Call from the foreground row tap. Only an accepted launch allows the caller to mark handled. */
    @MainThread
    fun open(
        activity: ComponentActivity,
        entry: InboxEntry,
    ): SourceHandoffResult {
        val key = entry.savedGeneration() ?: return SourceHandoffResult.UNAVAILABLE
        if (!activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) || activity.isFinishing) {
            return SourceHandoffResult.UNAVAILABLE
        }
        if (sourceProfileId(activity, Process.myUserHandle()) != key.profileId) {
            return SourceHandoffResult.UNAVAILABLE
        }

        val action = contentActions.remove(key)
        if (action != null && sendContentAction(action)) return SourceHandoffResult.CONTENT_ACTION

        return try {
            val launch = activity.packageManager.getLaunchIntentForPackage(key.sourcePackage)
            if (launch?.component?.packageName != key.sourcePackage) return SourceHandoffResult.UNAVAILABLE
            activity.startActivity(launch)
            SourceHandoffResult.APP_LAUNCHER
        } catch (_: ActivityNotFoundException) {
            SourceHandoffResult.UNAVAILABLE
        } catch (_: SecurityException) {
            SourceHandoffResult.UNAVAILABLE
        }
    }

    @MainThread
    fun forget(entry: InboxEntry) {
        entry.savedGeneration()?.let(contentActions::remove)
    }

    @MainThread
    fun clear() {
        contentActions.evictAll()
    }

    private fun sendContentAction(action: PendingIntent): Boolean =
        try {
            // Preserve the original capability. Sending without a fill-in adds no inbox data.
            action.send()
            true
        } catch (_: PendingIntent.CanceledException) {
            false
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: SecurityException) {
            false
        }

    private data class SavedGeneration(
        val id: Long,
        val sourcePackage: String,
        val profileId: Int,
        val sourceKey: String,
        val generation: Long,
    )

    private fun InboxEntry.savedGeneration(): SavedGeneration? {
        if (id <= 0 || handledAtMillis != null) return null
        return SavedGeneration(id, sourcePackage, profileId, sourceKey, generation)
    }
}
