package com.distractionmanager.manager.storage

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Update
import com.distractionmanager.domain.capture.ChatGroupKey
import com.distractionmanager.domain.capture.ChatSource
import com.distractionmanager.domain.capture.DeliveryMode
import com.distractionmanager.domain.capture.DeliveryModeRule
import com.distractionmanager.domain.capture.GroupBatchException
import com.distractionmanager.domain.capture.VerifiedGroupRule
import java.time.Instant

@Entity(
    tableName = "verified_group_rule",
    indices = [Index(value = ["sourcePackage", "profileId", "conversationId"], unique = true)],
)
internal data class GroupRuleRecord(
    val sourcePackage: String,
    val profileId: Int,
    val conversationId: String,
    val mode: DeliveryMode,
    val allowMentions: Boolean,
    val allowUrgentWords: Boolean,
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
) {
    fun captureRule(): VerifiedGroupRule =
        VerifiedGroupRule(
            group = ChatGroupKey(ChatSource(sourcePackage, profileId.toLong()), conversationId),
            mode = DeliveryModeRule(id, mode),
            enabledBatchExceptions =
                buildSet {
                    if (mode == DeliveryMode.BATCH) {
                        if (allowMentions) add(GroupBatchException.MENTION)
                        if (allowUrgentWords) add(GroupBatchException.URGENT_WORD)
                    }
                },
        )
}

@Dao
internal interface GroupRuleDao {
    @Insert
    suspend fun insert(rule: GroupRuleRecord): Long

    @Update
    suspend fun update(rule: GroupRuleRecord)

    @Query(
        """
        SELECT * FROM verified_group_rule
        WHERE sourcePackage = :sourcePackage AND profileId = :profileId AND conversationId = :conversationId
        """,
    )
    suspend fun find(
        sourcePackage: String,
        profileId: Int,
        conversationId: String,
    ): GroupRuleRecord?

    @Query("SELECT * FROM verified_group_rule WHERE sourcePackage = :sourcePackage AND profileId = :profileId ORDER BY id")
    suspend fun rules(
        sourcePackage: String,
        profileId: Int,
    ): List<GroupRuleRecord>

    @Query("DELETE FROM verified_group_rule WHERE id = :id AND sourcePackage = :sourcePackage AND profileId = :profileId")
    suspend fun remove(
        id: Long,
        sourcePackage: String,
        profileId: Int,
    )

    @Query("DELETE FROM verified_group_rule")
    suspend fun clear()
}

internal class GroupRuleStore(
    private val database: ManagerDatabase,
    private val inbox: InboxStore,
) {
    private val dao = database.groupRuleDao()

    /** Recheck the saved observation in the same transaction as the rule update. */
    suspend fun saveFromActiveEntry(
        entryId: Long,
        now: Instant,
        mode: DeliveryMode,
        exceptions: Set<GroupBatchException> = emptySet(),
    ): Long? =
        database.writeTransaction {
            val cutoff = inboxRetentionCutoff(now, inbox.configuredRetentionDays())
            val entry = database.inboxDao().activeEntry(entryId, cutoff) ?: return@writeTransaction null
            val group = entry.verifiedGroup() ?: return@writeTransaction null
            val existing = dao.find(entry.sourcePackage, entry.profileId, group.stableConversationId)
            val rule =
                GroupRuleRecord(
                    sourcePackage = entry.sourcePackage,
                    profileId = entry.profileId,
                    conversationId = group.stableConversationId,
                    mode = mode,
                    allowMentions = mode == DeliveryMode.BATCH && GroupBatchException.MENTION in exceptions,
                    allowUrgentWords = mode == DeliveryMode.BATCH && GroupBatchException.URGENT_WORD in exceptions,
                    id = existing?.id ?: 0,
                )
            if (existing == null) {
                dao.insert(rule)
            } else {
                dao.update(rule)
                existing.id
            }
        }

    suspend fun ruleFor(group: ChatGroupKey): GroupRuleRecord? =
        dao.find(group.source.packageName, Math.toIntExact(group.source.profileId), group.stableConversationId)

    suspend fun rules(
        sourcePackage: String,
        profileId: Int,
    ): List<GroupRuleRecord> = dao.rules(sourcePackage, profileId)

    suspend fun remove(
        id: Long,
        sourcePackage: String,
        profileId: Int,
    ) = dao.remove(id, sourcePackage, profileId)
}
