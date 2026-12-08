package com.distractionmanager.domain.lock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReelScrollCounterTest {
    private val reelsViewer = listOf("com.instagram.android:id/clips_viewer_view_pager")

    @Test
    fun countsOneReelPerSwipeInsideTheReelsViewer() {
        val counter = ReelScrollCounter()

        assertEquals(ReelFeed.INSTAGRAM_REELS, counter.onScroll("com.instagram.android", reelsViewer, 1_000))
        assertNull(counter.onScroll("com.instagram.android", reelsViewer, 1_200))
        assertEquals(ReelFeed.INSTAGRAM_REELS, counter.onScroll("com.instagram.android", reelsViewer, 2_000))
    }

    @Test
    fun ignoresFeedScrollingOutsideReelsAndUnknownApps() {
        val counter = ReelScrollCounter()

        assertNull(counter.onScroll("com.instagram.android", listOf("com.instagram.android:id/feed_list"), 0))
        assertNull(counter.onScroll("com.whatsapp", reelsViewer, 0))
    }

    @Test
    fun appsThatAreOnlyShortVideoCountEveryDistinctSwipe() {
        val counter = ReelScrollCounter()

        assertEquals(ReelFeed.TIKTOK, counter.onScroll("com.zhiliaoapp.musically", emptyList(), 0))
        assertEquals(ReelFeed.YOUTUBE_SHORTS, counter.onScroll("com.google.android.youtube", listOf("x:id/reel_recycler"), 100))
    }
}
