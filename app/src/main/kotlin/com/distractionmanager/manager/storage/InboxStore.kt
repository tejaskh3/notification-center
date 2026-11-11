package com.distractionmanager.manager.storage

import java.time.Instant
import java.time.temporal.ChronoUnit

internal data class InboxPage(
    val entries: List<InboxEntry>,
    val hasMore: Boolean,
)

internal class InboxStore(
    private val dao: InboxDao,
    val configuredRetentionDays: () -> Int = { DEFAULT_INBOX_RETENTION_DAYS },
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
        retentionDays: Int = configuredRetentionDays(),
    ) = dao.active(inboxRetentionCutoff(now, retentionDays))

    suspend fun activeEntry(
        id: Long,
        now: Instant,
        retentionDays: Int = configuredRetentionDays(),
    ) = dao.activeEntry(id, inboxRetentionCutoff(now, retentionDays))

    suspend fun history(
        now: Instant,
        retentionDays: Int = configuredRetentionDays(),
    ) = dao.history(inboxRetentionCutoff(now, retentionDays))

    suspend fun search(
        text: String,
        history: Boolean,
        now: Instant,
        retentionDays: Int = configuredRetentionDays(),
    ): List<InboxEntry> {
        val query = searchQuery(text)
        if (query.isEmpty()) return emptyList()
        return dao.search(query, inboxRetentionCutoff(now, retentionDays), history)
    }

    suspend fun observedSources(
        now: Instant,
        retentionDays: Int = configuredRetentionDays(),
    ) = dao.observedSources(inboxRetentionCutoff(now, retentionDays))

    suspend fun page(
        text: String,
        history: Boolean,
        now: Instant,
        after: InboxEntry? = null,
        pageSize: Int = 50,
    ): InboxPage {
        require(pageSize in 1 until Int.MAX_VALUE)
        val cutoff = inboxRetentionCutoff(now, configuredRetentionDays())
        val beforeTime = after?.let { if (history) checkNotNull(it.handledAtMillis) else it.postedAtMillis }
        val limit = pageSize + 1
        val entries =
            when {
                text.isNotBlank() -> {
                    val query = searchQuery(text)
                    if (query.isEmpty()) emptyList() else dao.search(query, cutoff, history, limit, beforeTime, after?.id)
                }
                history -> dao.history(cutoff, limit, beforeTime, after?.id)
                else -> dao.active(cutoff, limit, beforeTime, after?.id)
            }
        return InboxPage(entries.take(pageSize), entries.size > pageSize)
    }

    suspend fun exportMetadata(
        now: Instant,
        retentionDays: Int = configuredRetentionDays(),
    ) = dao.exportMetadata(inboxRetentionCutoff(now, retentionDays))

    suspend fun unreadCount(
        now: Instant,
        retentionDays: Int = configuredRetentionDays(),
    ) = dao.unreadCount(inboxRetentionCutoff(now, retentionDays))

    suspend fun markRead(
        id: Long,
        now: Instant,
    ) = dao.markRead(id, now.toEpochMilli())

    suspend fun markHandled(
        id: Long,
        now: Instant,
    ) = dao.markHandled(id, now.toEpochMilli())

    suspend fun clear(id: Long) = dao.clear(id)

    suspend fun clearApp(
        sourcePackage: String,
        profileId: Int,
        history: Boolean,
    ) = dao.clearApp(sourcePackage, profileId, history)

    suspend fun prune(
        now: Instant,
        retentionDays: Int = configuredRetentionDays(),
    ) = dao.prune(inboxRetentionCutoff(now, retentionDays))

    private companion object {
        fun searchQuery(text: String): String = SEARCH_TOKEN.findAll(text).joinToString(" ") { token -> "\"${token.value}*\"" }

        val SEARCH_TOKEN = Regex("""[\p{L}\p{N}][\p{L}\p{M}\p{N}]*""")
    }
}

internal const val DEFAULT_INBOX_RETENTION_DAYS = 30

internal fun inboxRetentionCutoff(
    now: Instant,
    retentionDays: Int,
): Long {
    require(retentionDays in 7..90) { "Inbox retention must be between 7 and 90 days" }
    return now.minus(retentionDays.toLong(), ChronoUnit.DAYS).toEpochMilli()
}
