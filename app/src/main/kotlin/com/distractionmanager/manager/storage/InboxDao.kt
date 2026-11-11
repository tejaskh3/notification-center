package com.distractionmanager.manager.storage

import androidx.room.Dao
import androidx.room.Entity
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
    val preview: String?,
    val reason: String,
    val ordinaryDisposition: String,
    val readAtMillis: Long? = null,
    val handledAtMillis: Long? = null,
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
)

@Dao
internal interface InboxDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(entry: InboxEntry): Long

    @Query(
        """
        SELECT * FROM inbox_entry
        WHERE savedAtMillis > :cutoff AND handledAtMillis IS NULL
        ORDER BY postedAtMillis DESC, id DESC
        """,
    )
    suspend fun active(cutoff: Long): List<InboxEntry>

    @Query(
        """
        SELECT * FROM inbox_entry
        WHERE savedAtMillis > :cutoff AND handledAtMillis IS NOT NULL
        ORDER BY handledAtMillis DESC, id DESC
        """,
    )
    suspend fun history(cutoff: Long): List<InboxEntry>

    @Query(
        """
        SELECT COUNT(*) FROM inbox_entry
        WHERE savedAtMillis > :cutoff AND handledAtMillis IS NULL AND readAtMillis IS NULL
        """,
    )
    suspend fun unreadCount(cutoff: Long): Int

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

    @Query("DELETE FROM inbox_entry WHERE savedAtMillis <= :cutoff")
    suspend fun prune(cutoff: Long): Int
}
