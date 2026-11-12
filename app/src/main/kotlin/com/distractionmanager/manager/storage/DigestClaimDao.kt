package com.distractionmanager.manager.storage

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import com.distractionmanager.domain.digest.DigestHoldKind

@Entity(tableName = "digest_attempt")
internal data class DigestAttemptRecord(
    val nominalAtMillis: Long,
    val claimedAtMillis: Long,
    val itemCount: Int,
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
)

@Entity(
    tableName = "digest_alias_claim",
    primaryKeys = ["localDate", "minuteOfDay"],
    foreignKeys = [
        ForeignKey(
            entity = DigestAttemptRecord::class,
            parentColumns = ["id"],
            childColumns = ["attemptId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("attemptId")],
)
internal data class DigestAliasClaim(
    val localDate: String,
    val minuteOfDay: Int,
    val attemptId: Long,
)

@Entity(
    tableName = "digest_item_claim",
    foreignKeys = [
        ForeignKey(
            entity = DigestAttemptRecord::class,
            parentColumns = ["id"],
            childColumns = ["attemptId"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(entity = InboxEntry::class, parentColumns = ["id"], childColumns = ["inboxId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("attemptId")],
)
internal data class DigestItemClaim(
    @PrimaryKey val inboxId: Long,
    val attemptId: Long,
)

/** An independently confirmed removal applies only to this saved inbox generation. */
@Entity(
    tableName = "confirmed_inbox_removal",
    foreignKeys = [
        ForeignKey(entity = InboxEntry::class, parentColumns = ["id"], childColumns = ["inboxId"], onDelete = ForeignKey.CASCADE),
    ],
)
internal data class ConfirmedInboxRemoval(
    @PrimaryKey val inboxId: Long,
)

internal data class DigestCandidateRecord(
    val id: Long,
    val sourcePackage: String,
    val profileId: Int,
    val savedAtMillis: Long,
    val holdKind: DigestHoldKind,
)

private const val CLAIMABLE_INBOX_ROWS = """
    savedAtMillis < :nominalCutoff AND savedAtMillis > :retentionCutoff
    AND (
        (digestHoldKind = 'ORDINARY_BATCH' AND ordinaryDisposition = 'BATCH') OR
        (:includeFocusHeld = 1 AND (
            (digestHoldKind = 'FOCUS_HELD_ORDINARY_INSTANT' AND ordinaryDisposition = 'INSTANT') OR
            (digestHoldKind = 'FOCUS_HELD_ORDINARY_BATCH' AND ordinaryDisposition = 'BATCH')
        ))
    )
    AND readAtMillis IS NULL AND handledAtMillis IS NULL
    AND EXISTS (SELECT 1 FROM confirmed_inbox_removal WHERE inboxId = inbox_entry.id)
    AND NOT EXISTS (SELECT 1 FROM digest_item_claim WHERE inboxId = inbox_entry.id)
"""

@Dao
internal interface DigestClaimDao {
    // Foreign keys also clear the associated slot aliases and item claims.
    @Query("DELETE FROM digest_attempt")
    suspend fun clearAttempts()

    @Query("SELECT * FROM digest_alias_claim WHERE localDate BETWEEN :start AND :endInclusive")
    suspend fun terminalAliases(
        start: String,
        endInclusive: String,
    ): List<DigestAliasClaim>

    @Query("SELECT EXISTS(SELECT 1 FROM digest_alias_claim WHERE localDate = :date AND minuteOfDay = :minute)")
    suspend fun hasAlias(
        date: String,
        minute: Int,
    ): Boolean

    @Query(
        """
        SELECT id, sourcePackage, profileId, savedAtMillis, digestHoldKind AS holdKind
        FROM inbox_entry WHERE $CLAIMABLE_INBOX_ROWS ORDER BY id
        """,
    )
    suspend fun unclaimedUnreadCandidates(
        nominalCutoff: Long,
        retentionCutoff: Long,
        includeFocusHeld: Boolean,
    ): List<DigestCandidateRecord>

    @Query("SELECT id FROM inbox_entry WHERE id IN (:candidateIds) AND $CLAIMABLE_INBOX_ROWS ORDER BY id")
    suspend fun unclaimedUnreadIds(
        candidateIds: List<Long>,
        nominalCutoff: Long,
        retentionCutoff: Long,
        includeFocusHeld: Boolean,
    ): List<Long>

    @Insert
    suspend fun insertAttempt(attempt: DigestAttemptRecord): Long

    @Insert
    suspend fun insertAliases(aliases: List<DigestAliasClaim>)

    @Insert
    suspend fun insertItems(items: List<DigestItemClaim>)
}
