package com.distractionmanager.manager.share

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import androidx.core.content.FileProvider
import java.io.File
import java.io.IOException
import java.time.Duration

class WeeklyShareFileProvider : FileProvider()

private val weeklyShareCacheLock = Any()

private fun weeklyShareDirectory(context: Context) = File(context.cacheDir, "weekly-share")

private fun weeklyShareAuthority(context: Context) = "${context.packageName}.weekly-share"

/** Call on an I/O dispatcher after the user selects Share on the weekly preview. */
internal fun prepareWeeklyShare(
    context: Context,
    bitmap: Bitmap,
): Intent =
    synchronized(weeklyShareCacheLock) {
        val directory = weeklyShareDirectory(context)
        if (!directory.mkdirs() && !directory.isDirectory) throw IOException("Could not create the weekly share cache")
        val cutoff = System.currentTimeMillis() - Duration.ofDays(1).toMillis()
        directory.listFiles()?.filter { it.lastModified() < cutoff }?.forEach { it.delete() }
        val image = File.createTempFile("weekly-summary-", ".png", directory)
        try {
            image.outputStream().use { output ->
                if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)) throw IOException("Could not encode the weekly summary")
            }
            val uri = FileProvider.getUriForFile(context, weeklyShareAuthority(context), image)
            val send =
                Intent(Intent.ACTION_SEND).apply {
                    type = "image/png"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    clipData = ClipData.newRawUri(null, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
            Intent.createChooser(send, null)
        } catch (failure: Exception) {
            image.delete()
            throw failure
        }
    }

/** Call on an I/O dispatcher to remove files owned by the weekly share provider. */
internal fun clearWeeklyShareCache(context: Context): Boolean =
    synchronized(weeklyShareCacheLock) {
        val directory = weeklyShareDirectory(context)
        val authority = weeklyShareAuthority(context)
        directory.listFiles()?.filter(File::isFile)?.forEach { image ->
            val uri = FileProvider.getUriForFile(context, authority, image)
            context.revokeUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        directory.deleteRecursively()
    }
