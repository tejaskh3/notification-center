package com.distractionmanager.manager.storage

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Fts4
import androidx.room.FtsOptions
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query

@Entity(
    tableName = "inbox_entry",
    indices = [
        Index(value = ["sourcePackage", "profileId", "sourceKey", "generation"], unique = true),
        Index("savedAtMillis"),
    ],
)
internal data class InboxEntry(
    val sourcePackage: String,
    val profileId: Int,
    val sourceKey: String,
    val generation: Long,
    val postedAtMillis: Long,
    val savedAtMillis: Long,
    val title: String,
    // Room stores FTS tokens here when compressedPreview holds the full text. InboxStore decodes on read.
    val preview: String?,
    val reason: String,
    val ordinaryDisposition: String,
    val sourceLabel: String? = null,
    val senderLabel: String? = null,
    val readAtMillis: Long? = null,
    val handledAtMillis: Long? = null,
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val compressedPreview: ByteArray? = null,
)

@Fts4(contentEntity = InboxEntry::class, tokenizer = FtsOptions.TOKENIZER_UNICODE61)
@Entity(tableName = "inbox_search")
internal data class InboxSearchEntry(
    val sourcePackage: String,
    val sourceLabel: String?,
    val senderLabel: String?,
    val title: String,
    val preview: String?,
)

internal data class InboxSource(
    val sourcePackage: String,
    val profileId: Int,
    val sourceLabel: String?,
)

internal data class InboxExportMetadata(
    val sourcePackage: String,
    val postedAtMillis: Long,
    val savedAtMillis: Long,
    val readAtMillis: Long?,
    val handledAtMillis: Long?,
    val reason: String,
)

@Dao
internal interface InboxDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(entry: InboxEntry): Long

    @Query(
        """
        SELECT * FROM inbox_entry
        WHERE savedAtMillis > :cutoff AND handledAtMillis IS NULL
          AND (:beforeTime IS NULL OR postedAtMillis < :beforeTime OR (postedAtMillis = :beforeTime AND id < :beforeId))
        ORDER BY postedAtMillis DESC, id DESC
        LIMIT :limit
        """,
    )
    suspend fun active(
        cutoff: Long,
        limit: Int = -1,
        beforeTime: Long? = null,
        beforeId: Long? = null,
    ): List<InboxEntry>

    @Query("SELECT * FROM inbox_entry WHERE id = :id AND savedAtMillis > :cutoff AND handledAtMillis IS NULL")
    suspend fun activeEntry(
        id: Long,
        cutoff: Long,
    ): InboxEntry?

    @Query(
        """
        SELECT sourcePackage, profileId, MAX(sourceLabel) AS sourceLabel FROM inbox_entry
        WHERE savedAtMillis > :cutoff
        GROUP BY sourcePackage, profileId
        """,
    )
    suspend fun observedSources(cutoff: Long): List<InboxSource>

    @Query(
        """
        SELECT * FROM inbox_entry
        WHERE savedAtMillis > :cutoff AND handledAtMillis IS NOT NULL
          AND (:beforeTime IS NULL OR handledAtMillis < :beforeTime OR (handledAtMillis = :beforeTime AND id < :beforeId))
        ORDER BY handledAtMillis DESC, id DESC
        LIMIT :limit
        """,
    )
    suspend fun history(
        cutoff: Long,
        limit: Int = -1,
        beforeTime: Long? = null,
        beforeId: Long? = null,
    ): List<InboxEntry>

    @Query(
        """
        SELECT sourcePackage, postedAtMillis, savedAtMillis, readAtMillis, handledAtMillis, reason
        FROM inbox_entry
        WHERE savedAtMillis > :cutoff
        ORDER BY savedAtMillis DESC, id DESC
        """,
    )
    suspend fun exportMetadata(cutoff: Long): List<InboxExportMetadata>

    @Query(
        """
        SELECT COUNT(*) FROM inbox_entry
        WHERE savedAtMillis > :cutoff AND handledAtMillis IS NULL AND readAtMillis IS NULL
        """,
    )
    suspend fun unreadCount(cutoff: Long): Int

    @Query(
        """
        SELECT inbox_entry.* FROM inbox_entry
        JOIN inbox_search ON inbox_search.rowid = inbox_entry.id
        WHERE inbox_search MATCH :query AND savedAtMillis > :cutoff
          AND ((:history = 0 AND handledAtMillis IS NULL) OR (:history = 1 AND handledAtMillis IS NOT NULL))
          AND (:beforeTime IS NULL OR
            CASE WHEN :history = 1 THEN handledAtMillis ELSE postedAtMillis END < :beforeTime OR
            (CASE WHEN :history = 1 THEN handledAtMillis ELSE postedAtMillis END = :beforeTime AND inbox_entry.id < :beforeId))
        ORDER BY
            CASE WHEN :history = 1 THEN handledAtMillis ELSE postedAtMillis END DESC,
            inbox_entry.id DESC
        LIMIT :limit
        """,
    )
    suspend fun search(
        query: String,
        cutoff: Long,
        history: Boolean,
        limit: Int = -1,
        beforeTime: Long? = null,
        beforeId: Long? = null,
    ): List<InboxEntry>

    @Query("UPDATE inbox_entry SET readAtMillis = :now WHERE id = :id AND readAtMillis IS NULL AND handledAtMillis IS NULL")
    suspend fun markRead(
        id: Long,
        now: Long,
    )

    @Query(
        """
        UPDATE inbox_entry SET handledAtMillis = :now, readAtMillis = COALESCE(readAtMillis, :now)
        WHERE id = :id AND handledAtMillis IS NULL
        """,
    )
    suspend fun markHandled(
        id: Long,
        now: Long,
    )

    @Query("DELETE FROM inbox_entry WHERE id = :id")
    suspend fun clear(id: Long)

    @Query(
        """
        DELETE FROM inbox_entry
        WHERE sourcePackage = :sourcePackage AND profileId = :profileId
          AND ((:history = 0 AND handledAtMillis IS NULL) OR (:history = 1 AND handledAtMillis IS NOT NULL))
        """,
    )
    suspend fun clearApp(
        sourcePackage: String,
        profileId: Int,
        history: Boolean,
    )

    @Query("DELETE FROM inbox_entry")
    suspend fun clearAll()

    @Query("DELETE FROM inbox_entry WHERE savedAtMillis <= :cutoff")
    suspend fun prune(cutoff: Long): Int
}
