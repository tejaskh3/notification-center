package com.distractionmanager.manager.inbox

import androidx.annotation.MainThread
import com.distractionmanager.manager.storage.DEFAULT_INBOX_RETENTION_DAYS
import com.distractionmanager.manager.storage.InboxEntry
import com.distractionmanager.manager.storage.InboxStore
import com.distractionmanager.manager.storage.inboxRetentionCutoff
import java.time.Clock

internal enum class InboxOpenResult {
    OPENED,
    UNAVAILABLE,
    INACTIVE,
}

@MainThread
internal suspend fun openActiveInboxEntry(
    store: InboxStore,
    id: Long,
    clock: Clock = Clock.systemUTC(),
    retentionDays: Int = DEFAULT_INBOX_RETENTION_DAYS,
    openSource: (InboxEntry) -> SourceHandoffResult,
): InboxOpenResult {
    val entry = store.activeEntry(id, clock.instant(), retentionDays) ?: return InboxOpenResult.INACTIVE
    // The row can cross the retention cutoff while the database lookup is suspended.
    val cutoff = inboxRetentionCutoff(clock.instant(), retentionDays)
    if (entry.savedAtMillis <= cutoff) return InboxOpenResult.INACTIVE

    return when (openSource(entry)) {
        SourceHandoffResult.CONTENT_ACTION, SourceHandoffResult.APP_LAUNCHER -> {
            store.markHandled(entry.id, clock.instant())
            InboxOpenResult.OPENED
        }
        SourceHandoffResult.UNAVAILABLE -> InboxOpenResult.UNAVAILABLE
    }
}
