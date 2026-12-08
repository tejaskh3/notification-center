package com.distractionmanager.domain.lock

/** Short-video feeds whose full-screen pager can be recognized from accessibility view IDs. */
enum class ReelFeed(
    val packageName: String,
    val viewIdMarkers: List<String>,
) {
    INSTAGRAM_REELS("com.instagram.android", listOf("clips_viewer", "clips_video", "root_clips_layout")),
    YOUTUBE_SHORTS("com.google.android.youtube", listOf("reel_recycler", "reel_player", "reel_watch")),
    FACEBOOK_REELS("com.facebook.katana", listOf("reels_viewer", "video_home_reels", "fb_shorts")),
    SNAPCHAT_SPOTLIGHT("com.snapchat.android", listOf("spotlight")),

    // Every vertical swipe in these apps moves to the next short video.
    TIKTOK("com.zhiliaoapp.musically", emptyList()),
    TIKTOK_LITE("com.zhiliaoapp.musically.go", emptyList()),
    MOJ("in.mohalla.video", emptyList()),
    JOSH("com.eterno.shortvideos", emptyList()),
    ;

    fun matches(viewIds: Collection<String>): Boolean =
        viewIdMarkers.isEmpty() || viewIds.any { id -> viewIdMarkers.any { marker -> id.contains(marker) } }

    companion object {
        private val byPackage = entries.associateBy { it.packageName }

        fun forPackage(packageName: String): ReelFeed? = byPackage[packageName]
    }
}

/**
 * Turns scroll events into reel counts. One swipe usually produces a burst of scroll events,
 * so events from the same feed closer together than [minimumGapMillis] count once.
 */
class ReelScrollCounter(
    private val minimumGapMillis: Long = DEFAULT_MINIMUM_GAP_MILLIS,
) {
    private var lastFeed: ReelFeed? = null
    private var lastCountedAt = Long.MIN_VALUE

    /** Returns the feed to credit with one reel, or null when the scroll is not a new reel. */
    fun onScroll(
        packageName: String,
        viewIds: Collection<String>,
        elapsedMillis: Long,
    ): ReelFeed? {
        val feed = ReelFeed.forPackage(packageName) ?: return null
        if (!feed.matches(viewIds)) return null
        if (feed == lastFeed && lastCountedAt != Long.MIN_VALUE && elapsedMillis - lastCountedAt < minimumGapMillis) return null
        lastFeed = feed
        lastCountedAt = elapsedMillis
        return feed
    }

    companion object {
        const val DEFAULT_MINIMUM_GAP_MILLIS = 900L
    }
}
