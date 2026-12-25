package cn.nabr.chatwithchat.data.database.dao

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import cn.nabr.chatwithchat.data.database.entity.AssistantRevision
import cn.nabr.chatwithchat.data.database.entity.ModelPricingOverrideEntity
import cn.nabr.chatwithchat.data.database.entity.UsageLocalStateEntity
import cn.nabr.chatwithchat.data.database.entity.UsageRecordEntity
import cn.nabr.chatwithchat.data.token.TokenUsageRecord

data class LegacyMessageUsageRow(
    @ColumnInfo(name = "message_id")
    val messageId: Int,

    @ColumnInfo(name = "chat_id")
    val chatId: Int,

    @ColumnInfo(name = "created_at")
    val createdAtSeconds: Long,

    @ColumnInfo(name = "token_usage")
    val tokenUsage: TokenUsageRecord?,

    @ColumnInfo(name = "revisions")
    val revisions: List<AssistantRevision>
)

data class LegacyCompactionUsageRow(
    @ColumnInfo(name = "chat_id")
    val chatId: Int,

    @ColumnInfo(name = "platform_uid")
    val platformUid: String,

    @ColumnInfo(name = "segment_index")
    val segmentIndex: Int,

    @ColumnInfo(name = "created_at")
    val createdAtMs: Long,

    @ColumnInfo(name = "compaction_usage")
    val compactionUsage: TokenUsageRecord?
)

@Dao
interface UsageDao {

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertUsage(entity: UsageRecordEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertUsages(entities: List<UsageRecordEntity>)

    @Query("SELECT * FROM usage_records WHERE recorded_at_ms >= :sinceMs ORDER BY recorded_at_ms ASC")
    suspend fun getUsageSince(sinceMs: Long): List<UsageRecordEntity>

    @Query("SELECT * FROM usage_records ORDER BY recorded_at_ms ASC")
    suspend fun getAllUsage(): List<UsageRecordEntity>

    @Query("DELETE FROM usage_records")
    suspend fun deleteAllUsage(): Int

    @Query("SELECT * FROM usage_local_state WHERE singleton_id = 1")
    suspend fun getLocalState(): UsageLocalStateEntity?

    @Upsert
    suspend fun upsertLocalState(state: UsageLocalStateEntity)

    @Transaction
    suspend fun clearAllUsageAndMarkCleared(nowMs: Long): Int {
        val deleted = deleteAllUsage()
        val existing = getLocalState()
        upsertLocalState(
            UsageLocalStateEntity(
                singletonId = UsageLocalStateEntity.SINGLETON_ID,
                clearedAtMs = nowMs,
                backfilledAtMs = existing?.backfilledAtMs ?: nowMs
            )
        )
        return deleted
    }

    @Query("SELECT * FROM model_pricing_overrides ORDER BY model_key ASC")
    suspend fun getPricingOverrides(): List<ModelPricingOverrideEntity>

    @Upsert
    suspend fun upsertPricingOverride(entity: ModelPricingOverrideEntity)

    @Query("DELETE FROM model_pricing_overrides WHERE model_key = :modelKey")
    suspend fun deletePricingOverride(modelKey: String): Int

    @Query(
        "SELECT message_id, chat_id, created_at, token_usage, revisions " +
            "FROM messages_v2 WHERE token_usage IS NOT NULL OR revisions != '[]'"
    )
    suspend fun getLegacyMessagesWithUsage(): List<LegacyMessageUsageRow>

    @Query(
        "SELECT chat_id, platform_uid, segment_index, created_at, compaction_usage " +
            "FROM context_checkpoint_segment WHERE compaction_usage IS NOT NULL"
    )
    suspend fun getLegacyCompactionUsages(): List<LegacyCompactionUsageRow>
}
