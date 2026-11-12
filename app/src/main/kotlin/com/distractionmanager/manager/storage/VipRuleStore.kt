package com.distractionmanager.manager.storage

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import com.distractionmanager.domain.capture.AllowKind
import com.distractionmanager.domain.capture.AllowMatch
import com.distractionmanager.domain.capture.ChatSource
import com.distractionmanager.domain.capture.VerifiedPersonRule
import java.time.Instant

@Entity(
    tableName = "verified_vip_rule",
    indices = [Index(value = ["sourcePackage", "profileId", "senderKind", "senderScope", "senderValue"], unique = true)],
)
internal data class VipRuleRecord(
    val sourcePackage: String,
    val profileId: Int,
    @Embedded(prefix = "sender") val sender: InboxVerifiedSender,
    val senderLabel: String?,
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
) {
    fun captureRule(): VerifiedPersonRule =
        VerifiedPersonRule(
            ChatSource(sourcePackage, profileId.toLong()),
            sender.toVerifiedSenderId(),
            AllowMatch(id, AllowKind.VERIFIED_VIP),
        )
}

@Dao
internal interface VipRuleDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(rule: VipRuleRecord): Long

    @Query("SELECT * FROM verified_vip_rule WHERE sourcePackage = :sourcePackage AND profileId = :profileId ORDER BY id")
    suspend fun rules(
        sourcePackage: String,
        profileId: Int,
    ): List<VipRuleRecord>

    @Query("SELECT DISTINCT sourcePackage, profileId, NULL AS sourceLabel FROM verified_vip_rule")
    suspend fun configuredSources(): List<InboxSource>

    @Query("DELETE FROM verified_vip_rule WHERE id = :id AND sourcePackage = :sourcePackage AND profileId = :profileId")
    suspend fun remove(
        id: Long,
        sourcePackage: String,
        profileId: Int,
    )

    @Query("DELETE FROM verified_vip_rule")
    suspend fun clear()
}

internal class VipRuleStore(
    private val database: ManagerDatabase,
    private val inbox: InboxStore,
) {
    private val dao = database.vipRuleDao()

    /** Recheck observation and retention in the same transaction as the rule write. */
    suspend fun allowFromActiveEntry(
        id: Long,
        now: Instant,
    ): Boolean =
        database.writeTransaction {
            val cutoff = inboxRetentionCutoff(now, inbox.configuredRetentionDays())
            val entry = database.inboxDao().activeEntry(id, cutoff) ?: return@writeTransaction false
            val sender = entry.verifiedSender ?: return@writeTransaction false
            dao.insert(VipRuleRecord(entry.sourcePackage, entry.profileId, sender, entry.senderLabel))
            true
        }

    suspend fun rules(
        sourcePackage: String,
        profileId: Int,
    ): List<VipRuleRecord> = dao.rules(sourcePackage, profileId)

    suspend fun configuredSources(): List<InboxSource> = dao.configuredSources()

    suspend fun remove(
        id: Long,
        sourcePackage: String,
        profileId: Int,
    ) = dao.remove(id, sourcePackage, profileId)
}
