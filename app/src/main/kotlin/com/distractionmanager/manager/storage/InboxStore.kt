package com.distractionmanager.manager.storage

import androidx.room.PooledConnection
import androidx.room.execSQL
import androidx.room.useWriterConnection
import com.distractionmanager.domain.capture.ChatGroupKey
import com.distractionmanager.domain.capture.ChatSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.temporal.ChronoUnit

internal const val INBOX_PAGE_SIZE = 50

internal data class InboxPage(
    val entries: List<InboxEntry>,
    val hasMore: Boolean,
)

internal class InboxStore(
    private val database: ManagerDatabase,
    val configuredRetentionDays: () -> Int = { DEFAULT_INBOX_RETENTION_DAYS },
) {
    private val dao = database.inboxDao()

    /** Returns a row ID for a new generation. A caller must finish any outer transaction before dismissal. */
    suspend fun save(
        entry: InboxEntry,
        greetingGroup: ChatGroupKey? = null,
        verifiedGroup: ChatGroupKey? = null,
    ): Long? {
        require(entry.id == 0L && entry.readAtMillis == null && entry.handledAtMillis == null && entry.compressedPreview == null) {
            "Only new unread entries can be saved"
        }
        require(entry.verifiedGroup() == null) { "Pass the verified group when saving a new row" }
        require(greetingGroup == null || verifiedGroup == null || greetingGroup == verifiedGroup) {
            "The greeting must belong to the verified conversation"
        }
        val group = verifiedGroup ?: greetingGroup
        require(
            group == null ||
                (group.source == ChatSource(entry.sourcePackage, entry.profileId.toLong()) && group.stableConversationId.isNotBlank()),
        ) { "A verified group must belong to the Inbox entry's source" }
        val compressed = entry.preview?.let { preview -> withContext(Dispatchers.Default) { compressInboxPreview(preview) } }
        val stored =
            entry.copy(
                preview = entry.preview.takeIf { compressed == null },
                compressedPreview = compressed,
                greetingConversationId = greetingGroup?.stableConversationId,
                verifiedConversationId = group?.stableConversationId,
            )
        return database.writeTransaction {
            val id = dao.insert(stored).takeUnless { it == -1L } ?: return@writeTransaction null
            usePrepared(INSERT_INBOX_SEARCH) { statement ->
                statement.bindInboxSearch(id, entry.sourcePackage, entry.sourceLabel, entry.senderLabel, entry.title, entry.preview)
                statement.step()
            }
            id
        }
    }

    suspend fun active(
        now: Instant,
        retentionDays: Int = configuredRetentionDays(),
    ) = dao.active(inboxRetentionCutoff(now, retentionDays)).withDecodedPreviews()

    suspend fun activeEntry(
        id: Long,
        now: Instant,
        retentionDays: Int = configuredRetentionDays(),
    ) = dao.activeEntry(id, inboxRetentionCutoff(now, retentionDays))?.withDecodedPreview()

    suspend fun history(
        now: Instant,
        retentionDays: Int = configuredRetentionDays(),
    ) = dao.history(inboxRetentionCutoff(now, retentionDays)).withDecodedPreviews()

    suspend fun search(
        text: String,
        history: Boolean,
        now: Instant,
        retentionDays: Int = configuredRetentionDays(),
    ): List<InboxEntry> {
        val query = searchQuery(text)
        if (query.isEmpty()) return emptyList()
        return dao.search(query, inboxRetentionCutoff(now, retentionDays), history).withDecodedPreviews()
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
        pageSize: Int = INBOX_PAGE_SIZE,
        phoneNumberSenders: Boolean? = null,
    ): InboxPage {
        require(pageSize in 1 until Int.MAX_VALUE)
        val cutoff = inboxRetentionCutoff(now, configuredRetentionDays())
        val beforeTime = after?.let { if (history) checkNotNull(it.handledAtMillis) else it.postedAtMillis }
        val limit = pageSize + 1
        val entries =
            when {
                text.isNotBlank() -> {
                    val query = searchQuery(text)
                    if (query.isEmpty()) {
                        emptyList()
                    } else {
                        dao.search(
                            query,
                            cutoff,
                            history,
                            limit,
                            beforeTime,
                            after?.id,
                            phoneNumberSenders,
                        )
                    }
                }
                history -> dao.history(cutoff, limit, beforeTime, after?.id)
                else -> dao.active(cutoff, limit, beforeTime, after?.id, phoneNumberSenders)
            }
        return InboxPage(entries.take(pageSize).withDecodedPreviews(), entries.size > pageSize)
    }

    suspend fun exportMetadata(
        now: Instant,
        retentionDays: Int = configuredRetentionDays(),
    ) = dao.exportMetadata(inboxRetentionCutoff(now, retentionDays))

    suspend fun retainedCount(
        now: Instant,
        retentionDays: Int = configuredRetentionDays(),
    ): Int = dao.retainedCount(inboxRetentionCutoff(now, retentionDays))

    fun observeChanges(): Flow<Unit> = database.invalidationTracker.createFlow("inbox_entry").map { Unit }

    fun observeUnreadCount(): Flow<Int> = observeChanges().map { unreadCount(Instant.now()) }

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
        phoneNumberSenders: Boolean? = null,
    ) = dao.clearApp(sourcePackage, profileId, history, phoneNumberSenders)

    /** Clear only the rows named by the confirmation, including across multiple loaded pages. */
    suspend fun clearGreetings(
        ids: List<Long>,
        group: ChatGroupKey,
        history: Boolean,
    ) {
        if (ids.isEmpty()) return
        database.writeTransaction {
            for (batch in ids.chunked(INBOX_PAGE_SIZE)) {
                dao.clearGreetings(batch, group.source.packageName, group.source.profileId, group.stableConversationId, history)
            }
        }
    }

    suspend fun prune(
        now: Instant,
        retentionDays: Int = configuredRetentionDays(),
    ): Int {
        val cutoff = inboxRetentionCutoff(now, retentionDays)
        return database.useWriterConnection { connection ->
            if (!dao.hasExpiredEntries(cutoff)) return@useWriterConnection 0
            if (connection.inTransaction()) return@useWriterConnection dao.prune(cutoff)

            // Checkpoint between batches to bound the WAL growth of a large expiry pass.
            connection.tryTruncateWal()
            var removed = 0
            do {
                val batch = dao.pruneBatch(cutoff, PRUNE_BATCH_SIZE)
                removed += batch
                if (batch > 0) connection.tryTruncateWal()
            } while (batch == PRUNE_BATCH_SIZE)
            removed
        }
    }

    private suspend fun searchQuery(text: String): String = database.useWriterConnection { it.inboxSearchQuery(text) }

    private companion object {
        const val PRUNE_BATCH_SIZE = 50

        suspend fun List<InboxEntry>.withDecodedPreviews(): List<InboxEntry> =
            if (any { it.compressedPreview != null }) {
                withContext(Dispatchers.Default) { map(InboxEntry::withDecodedPreview) }
            } else {
                this
            }
    }
}

private suspend fun PooledConnection.tryTruncateWal() {
    val busyTimeout =
        usePrepared("PRAGMA busy_timeout") { statement ->
            check(statement.step())
            statement.getInt(0)
        }
    execSQL("PRAGMA busy_timeout = 0")
    try {
        // SQLite reports a busy checkpoint as a result row. Let a later checkpoint retry.
        execSQL("PRAGMA wal_checkpoint(TRUNCATE)")
    } finally {
        execSQL("PRAGMA busy_timeout = $busyTimeout")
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
