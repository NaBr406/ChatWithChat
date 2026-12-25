package cn.nabr.chatwithchat.data.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "usage_records",
    indices = [
        Index(value = ["dedup_key"], unique = true),
        Index(value = ["recorded_at_ms"]),
        Index(value = ["model_name", "recorded_at_ms"]),
        Index(value = ["category", "recorded_at_ms"])
    ]
)
data class UsageRecordEntity(
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "id")
    val id: Long = 0L,

    @ColumnInfo(name = "dedup_key")
    val dedupKey: String? = null,

    @ColumnInfo(name = "recorded_at_ms")
    val recordedAtMs: Long,

    @ColumnInfo(name = "category")
    val category: String,

    @ColumnInfo(name = "status")
    val status: String = "succeeded",

    @ColumnInfo(name = "chat_id")
    val chatId: Int? = null,

    @ColumnInfo(name = "message_id")
    val messageId: Int? = null,

    @ColumnInfo(name = "platform_uid")
    val platformUid: String = "",

    @ColumnInfo(name = "provider_name")
    val providerName: String = "",

    @ColumnInfo(name = "client_type")
    val clientType: String = "",

    @ColumnInfo(name = "model_name")
    val modelName: String,

    @ColumnInfo(name = "input_tokens")
    val inputTokens: Int,

    @ColumnInfo(name = "output_tokens")
    val outputTokens: Int,

    @ColumnInfo(name = "cache_read_tokens")
    val cacheReadTokens: Int? = null,

    @ColumnInfo(name = "cache_write_tokens")
    val cacheWriteTokens: Int? = null,

    @ColumnInfo(name = "reasoning_tokens")
    val reasoningTokens: Int? = null
)

@Entity(tableName = "model_pricing_overrides")
data class ModelPricingOverrideEntity(
    @PrimaryKey
    @ColumnInfo(name = "model_key")
    val modelKey: String,

    @ColumnInfo(name = "input_per_1m")
    val inputPer1M: Double,

    @ColumnInfo(name = "output_per_1m")
    val outputPer1M: Double,

    @ColumnInfo(name = "cache_read_per_1m")
    val cacheReadPer1M: Double? = null,

    @ColumnInfo(name = "cache_write_per_1m")
    val cacheWritePer1M: Double? = null,

    @ColumnInfo(name = "updated_at_ms")
    val updatedAtMs: Long
)

@Entity(tableName = "usage_local_state")
data class UsageLocalStateEntity(
    @PrimaryKey
    @ColumnInfo(name = "singleton_id")
    val singletonId: Int = SINGLETON_ID,

    @ColumnInfo(name = "cleared_at_ms")
    val clearedAtMs: Long? = null,

    @ColumnInfo(name = "backfilled_at_ms")
    val backfilledAtMs: Long? = null
) {
    companion object {
        const val SINGLETON_ID = 1
    }
}
