package com.distractionmanager.manager.storage

import java.time.Instant
import java.time.temporal.ChronoUnit

internal class InboxStore(
    private val dao: InboxDao,
) {
    /** Returns a row ID for a new generation. A caller must finish any outer transaction before dismissal. */
    suspend fun save(entry: InboxEntry): Long? {
        require(entry.id == 0L && entry.readAtMillis == null && entry.handledAtMillis == null) {
            "Only new unread entries can be saved"
        }
        return dao.insert(entry).takeUnless { it == -1L }
    }

    suspend fun active(
        now: Instant,
        retentionDays: Int = DEFAULT_RETENTION_DAYS,
    ) = dao.active(cutoff(now, retentionDays))

    suspend fun history(
        now: Instant,
        retentionDays: Int = DEFAULT_RETENTION_DAYS,
    ) = dao.history(cutoff(now, retentionDays))

    suspend fun unreadCount(
        now: Instant,
        retentionDays: Int = DEFAULT_RETENTION_DAYS,
    ) = dao.unreadCount(cutoff(now, retentionDays))

    suspend fun markRead(
        id: Long,
        now: Instant,
    ) = dao.markRead(id, now.toEpochMilli())

    suspend fun markHandled(
        id: Long,
        now: Instant,
    ) = dao.markHandled(id, now.toEpochMilli())

    suspend fun clear(id: Long) = dao.clear(id)

    suspend fun prune(
        now: Instant,
        retentionDays: Int = DEFAULT_RETENTION_DAYS,
    ) = dao.prune(cutoff(now, retentionDays))

    private fun cutoff(
        now: Instant,
        retentionDays: Int,
    ): Long {
        require(retentionDays in 7..90) { "Inbox retention must be between 7 and 90 days" }
        return now.minus(retentionDays.toLong(), ChronoUnit.DAYS).toEpochMilli()
    }

    private companion object {
        const val DEFAULT_RETENTION_DAYS = 30
    }
}
