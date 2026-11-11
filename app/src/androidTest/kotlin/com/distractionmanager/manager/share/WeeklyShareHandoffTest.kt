package com.distractionmanager.manager.share

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class WeeklyShareHandoffTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Suppress("DEPRECATION")
    @Test
    fun chooserCarriesOnlyTheImageWithTemporaryReadAccess() {
        val image = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
        try {
            val chooser = prepareWeeklyShare(context, image)
            val send = requireNotNull(chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT))
            val uri = requireNotNull(send.getParcelableExtra<Uri>(Intent.EXTRA_STREAM))

            assertEquals(Intent.ACTION_CHOOSER, chooser.action)
            assertEquals(Intent.ACTION_SEND, send.action)
            assertEquals("image/png", send.type)
            assertEquals(setOf(Intent.EXTRA_STREAM), send.extras?.keySet())
            assertEquals(uri, send.clipData?.getItemAt(0)?.uri)
            assertEquals(Intent.FLAG_GRANT_READ_URI_PERMISSION, send.flags)
            assertTrue(chooser.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
            assertEquals("content", uri.scheme)
            assertEquals("${context.packageName}.weekly-share", uri.authority)
            assertEquals("weekly-summary", uri.pathSegments.first())
            context.contentResolver.openInputStream(uri).use {
                val received = requireNotNull(BitmapFactory.decodeStream(it))
                assertEquals(image.width, received.width)
                assertEquals(image.height, received.height)
                received.recycle()
            }
            context.contentResolver.delete(uri, null, null)
        } finally {
            image.recycle()
        }
    }

    @Test
    fun clearingShareCacheDeletesOnlyOwnedImages() {
        val image = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
        val otherFile = File.createTempFile("private-test-", ".json", context.cacheDir)
        try {
            prepareWeeklyShare(context, image)
            val directory = File(context.cacheDir, "weekly-share")
            assertTrue(directory.listFiles().orEmpty().any { it.extension == "png" })

            assertTrue(clearWeeklyShareCache(context))
            assertFalse(directory.exists())
            assertTrue(otherFile.exists())
            assertTrue(clearWeeklyShareCache(context))
        } finally {
            image.recycle()
            otherFile.delete()
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun providerCannotShareOtherCacheFiles() {
        val otherFile = File.createTempFile("private-test-", ".json", context.cacheDir)
        try {
            FileProvider.getUriForFile(context, "${context.packageName}.weekly-share", otherFile)
        } finally {
            otherFile.delete()
        }
    }
}
