package com.distractionmanager.manager.inbox

import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Resources
import android.graphics.Bitmap
import android.os.Process
import android.util.LruCache
import androidx.core.graphics.drawable.toBitmap
import com.distractionmanager.manager.platform.sourceProfileId
import com.distractionmanager.manager.rules.AppSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class InboxSourceIdentity(
    val label: String? = null,
    val icon: Bitmap? = null,
)

internal class InboxSourceDirectory(
    private val context: Context,
    private val iconSize: Int,
) {
    private val currentProfile by lazy { sourceProfileId(context, Process.myUserHandle()) }
    private val identities = LruCache<String, InboxSourceIdentity>(64)

    suspend fun resolve(source: AppSource): InboxSourceIdentity =
        withContext(Dispatchers.IO) {
            if (source.profileId != currentProfile) return@withContext InboxSourceIdentity()
            identities.get(source.packageName) ?: load(source.packageName).also { identities.put(source.packageName, it) }
        }

    @Suppress("DEPRECATION") // The PackageManager flags overload requires API 33.
    private fun load(packageName: String): InboxSourceIdentity =
        try {
            val packages = context.packageManager
            val info = packages.getApplicationInfo(packageName, 0)
            val label = packages.getApplicationLabel(info).toString().takeIf(String::isNotBlank)
            val icon =
                try {
                    packages.getApplicationIcon(info).toBitmap(iconSize, iconSize)
                } catch (_: Resources.NotFoundException) {
                    null
                }
            InboxSourceIdentity(label, icon)
        } catch (_: PackageManager.NameNotFoundException) {
            InboxSourceIdentity()
        } catch (_: SecurityException) {
            InboxSourceIdentity()
        }
}
