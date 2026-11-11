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

/** Call on an I/O dispatcher after the user selects Share on the weekly preview. */
internal fun prepareWeeklyShare(
    context: Context,
    bitmap: Bitmap,
): Intent {
    val directory = File(context.cacheDir, "weekly-share")
    if (!directory.mkdirs() && !directory.isDirectory) throw IOException("Could not create the weekly share cache")
    val cutoff = System.currentTimeMillis() - Duration.ofDays(1).toMillis()
    directory.listFiles()?.filter { it.lastModified() < cutoff }?.forEach { it.delete() }
    val image = File.createTempFile("weekly-summary-", ".png", directory)
    try {
        image.outputStream().use { output ->
            if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)) throw IOException("Could not encode the weekly summary")
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.weekly-share", image)
        val send =
            Intent(Intent.ACTION_SEND).apply {
                type = "image/png"
                putExtra(Intent.EXTRA_STREAM, uri)
                clipData = ClipData.newRawUri(null, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        return Intent.createChooser(send, null)
    } catch (failure: Exception) {
        image.delete()
        throw failure
    }
}
