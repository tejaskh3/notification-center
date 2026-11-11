package com.distractionmanager.manager.digest

import android.app.Notification
import android.content.ComponentName
import android.content.Intent
import android.os.Build
import androidx.test.platform.app.InstrumentationRegistry
import com.distractionmanager.manager.MainActivity
import com.distractionmanager.manager.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class AndroidDigestPublisherTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun digestShowsOnlyTheGenericCountAndImmutableInboxAction() {
        val summary = buildDigestSummary(context, 3)

        assertEquals(DIGEST_CHANNEL_ID, summary.channelId)
        assertEquals(context.getString(R.string.digest_summary_title), summary.extras.getString(Notification.EXTRA_TITLE))
        assertEquals(
            context.resources.getQuantityString(R.plurals.digest_waiting_count, 3, 3),
            summary.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString(),
        )
        assertNull(summary.extras.getCharSequence(Notification.EXTRA_SUB_TEXT))
        assertNull(summary.extras.getCharSequence(Notification.EXTRA_BIG_TEXT))
        assertNull(summary.actions)
        val openInbox = summary.contentIntent
        assertNotNull(openInbox)
        assertEquals(context.packageName, openInbox.creatorPackage)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            assertTrue(openInbox.isImmutable)
            assertTrue(openInbox.isActivity)
        }
    }

    @Test
    fun inboxIntentIsExplicitAndCarriesNoDigestItemData() {
        val intent = digestInboxIntent(context)

        assertEquals(ComponentName(context, MainActivity::class.java), intent.component)
        assertEquals(ACTION_OPEN_DIGEST_INBOX, intent.action)
        assertEquals(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP, intent.flags)
        assertNull(intent.extras)
        assertNull(intent.data)
    }

    @Test
    fun emptyDigestHasNoSummary() {
        assertThrows(IllegalArgumentException::class.java) { buildDigestSummary(context, 0) }
    }
}
