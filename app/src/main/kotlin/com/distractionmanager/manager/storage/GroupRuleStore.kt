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
import com.distractionmanager.domain.capture.defaultGroupUrgentPhrases
import com.distractionmanager.domain.capture.normalizeGroupUrgentPhrase
import org.json.JSONArray
import org.json.JSONException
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
    val urgentPhrasesJson: String? = null,
    val mentionFallbackName: String? = null,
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
            urgentPhrases = readUrgentPhrases(urgentPhrasesJson),
            mentionFallbackName = mentionFallbackName,
        )
}

private fun readUrgentPhrases(stored: String?): Set<String> {
    if (stored == null) return defaultGroupUrgentPhrases
    return try {
        val phrases = JSONArray(stored)
        (0 until phrases.length()).mapNotNullTo(mutableSetOf()) { index ->
            (phrases.opt(index) as? String)?.let(::normalizeGroupUrgentPhrase)
        }
    } catch (_: JSONException) {
        emptySet()
    }
}

internal data class GroupRuleSummary(
    val id: Long,
    val mode: DeliveryMode,
    val observationTitle: String?,
)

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

    @Query("SELECT DISTINCT sourcePackage, profileId, NULL AS sourceLabel FROM verified_group_rule")
    suspend fun configuredSources(): List<InboxSource>

    @Query(
        """
        SELECT rule.id, rule.mode, (
            SELECT entry.title FROM inbox_entry AS entry
            WHERE entry.sourcePackage = rule.sourcePackage AND entry.profileId = rule.profileId
              AND COALESCE(entry.verifiedConversationId, entry.greetingConversationId) = rule.conversationId
              AND entry.savedAtMillis > :cutoff
            ORDER BY entry.postedAtMillis DESC, entry.id DESC
            LIMIT 1
        ) AS observationTitle
        FROM verified_group_rule AS rule
        WHERE rule.sourcePackage = :sourcePackage AND rule.profileId = :profileId
        ORDER BY rule.id
        """,
    )
    suspend fun summaries(
        sourcePackage: String,
        profileId: Int,
        cutoff: Long,
    ): List<GroupRuleSummary>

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
        urgentPhrases: Set<String>? = null,
        mentionFallbackName: String? = null,
    ): Long? =
        database.writeTransaction {
            val cutoff = inboxRetentionCutoff(now, inbox.configuredRetentionDays())
            val entry = database.inboxDao().activeEntry(entryId, cutoff) ?: return@writeTransaction null
            val group = entry.verifiedGroup() ?: return@writeTransaction null
            val existing = dao.find(entry.sourcePackage, entry.profileId, group.stableConversationId)
            val normalizedPhrases = urgentPhrases?.mapNotNull(::normalizeGroupUrgentPhrase)?.toSet()
            val storedPhrases =
                when (normalizedPhrases) {
                    null -> existing?.urgentPhrasesJson
                    defaultGroupUrgentPhrases -> null
                    else -> JSONArray(normalizedPhrases.sorted()).toString()
                }
            val rule =
                GroupRuleRecord(
                    sourcePackage = entry.sourcePackage,
                    profileId = entry.profileId,
                    conversationId = group.stableConversationId,
                    mode = mode,
                    allowMentions = mode == DeliveryMode.BATCH && GroupBatchException.MENTION in exceptions,
                    allowUrgentWords = mode == DeliveryMode.BATCH && GroupBatchException.URGENT_WORD in exceptions,
                    id = existing?.id ?: 0,
                    urgentPhrasesJson = storedPhrases,
                    mentionFallbackName =
                        if (mentionFallbackName == null) existing?.mentionFallbackName else normalizeGroupUrgentPhrase(mentionFallbackName),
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

    suspend fun configuredSources(): List<InboxSource> = dao.configuredSources()

    suspend fun summaries(
        sourcePackage: String,
        profileId: Int,
        now: Instant,
    ): List<GroupRuleSummary> = dao.summaries(sourcePackage, profileId, inboxRetentionCutoff(now, inbox.configuredRetentionDays()))

    suspend fun remove(
        id: Long,
        sourcePackage: String,
        profileId: Int,
    ) = dao.remove(id, sourcePackage, profileId)
}
