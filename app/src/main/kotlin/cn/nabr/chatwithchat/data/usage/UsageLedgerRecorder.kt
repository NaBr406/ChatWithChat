package cn.nabr.chatwithchat.data.usage

import cn.nabr.chatwithchat.data.database.dao.UsageDao
import cn.nabr.chatwithchat.data.database.entity.PlatformV2
import cn.nabr.chatwithchat.data.database.entity.UsageRecordEntity
import cn.nabr.chatwithchat.data.dto.ProviderUsage
import cn.nabr.chatwithchat.data.token.TokenUsageRecord
import javax.inject.Inject
import javax.inject.Singleton

interface UsageLedgerRecorder {
    suspend fun recordActual(
        usage: TokenUsageRecord?,
        platform: PlatformV2,
        category: UsageCategory,
        chatId: Int? = null,
        messageId: Int? = null,
        status: UsageStatus = UsageStatus.SUCCEEDED,
        recordedAtMs: Long = System.currentTimeMillis()
    )

    suspend fun recordActualProviderUsage(
        providerUsage: ProviderUsage?,
        platform: PlatformV2,
        category: UsageCategory,
        chatId: Int? = null,
        messageId: Int? = null,
        status: UsageStatus = UsageStatus.SUCCEEDED,
        recordedAtMs: Long = System.currentTimeMillis()
    )

    object NoOp : UsageLedgerRecorder {
        override suspend fun recordActual(
            usage: TokenUsageRecord?,
            platform: PlatformV2,
            category: UsageCategory,
            chatId: Int?,
            messageId: Int?,
            status: UsageStatus,
            recordedAtMs: Long
        ) = Unit

        override suspend fun recordActualProviderUsage(
            providerUsage: ProviderUsage?,
            platform: PlatformV2,
            category: UsageCategory,
            chatId: Int?,
            messageId: Int?,
            status: UsageStatus,
            recordedAtMs: Long
        ) = Unit
    }
}

@Singleton
class RoomUsageLedgerRecorder @Inject constructor(
    private val usageDao: UsageDao
) : UsageLedgerRecorder {

    override suspend fun recordActual(
        usage: TokenUsageRecord?,
        platform: PlatformV2,
        category: UsageCategory,
        chatId: Int?,
        messageId: Int?,
        status: UsageStatus,
        recordedAtMs: Long
    ) {
        val entity = toActualLedgerEntity(
            usage = usage,
            platformUid = platform.uid,
            providerName = platform.name,
            clientType = platform.requestClientType.name,
            modelName = platform.model,
            category = category,
            chatId = chatId,
            messageId = messageId,
            status = status,
            recordedAtMs = recordedAtMs
        ) ?: return
        runCatching { usageDao.insertUsage(entity) }
    }

    override suspend fun recordActualProviderUsage(
        providerUsage: ProviderUsage?,
        platform: PlatformV2,
        category: UsageCategory,
        chatId: Int?,
        messageId: Int?,
        status: UsageStatus,
        recordedAtMs: Long
    ) {
        val record = providerUsage?.toTokenUsageRecord(platform, category.wireKey) ?: return
        recordActual(
            usage = record,
            platform = platform,
            category = category,
            chatId = chatId,
            messageId = messageId,
            status = status,
            recordedAtMs = recordedAtMs
        )
    }

    companion object {
        fun toActualLedgerEntity(
            usage: TokenUsageRecord?,
            platformUid: String,
            providerName: String,
            clientType: String,
            modelName: String,
            category: UsageCategory,
            chatId: Int? = null,
            messageId: Int? = null,
            status: UsageStatus = UsageStatus.SUCCEEDED,
            recordedAtMs: Long = System.currentTimeMillis(),
            dedupKey: String? = null
        ): UsageRecordEntity? {
            if (usage == null || usage.isEstimated) return null
            val effectiveModel = modelName.ifBlank { usage.model }.trim()
            if (effectiveModel.isEmpty()) return null

            val input = usage.normalizedLedgerInputTokens()
            val output = usage.outputTokens.coerceAtLeast(0)
            if (input + output <= 0) return null

            var cacheRead = usage.cacheHitTokens?.takeIf { it >= 0 }
            var cacheWrite = usage.cacheWriteTokens?.takeIf { it >= 0 }
            if ((cacheRead ?: 0) + (cacheWrite ?: 0) > input) {
                cacheRead = null
                cacheWrite = null
            }
            val reasoning = usage.reasoningTokens?.takeIf { it >= 0 }

            return UsageRecordEntity(
                dedupKey = dedupKey,
                recordedAtMs = recordedAtMs,
                category = category.wireKey,
                status = status.wireKey,
                chatId = chatId?.takeIf { it > 0 },
                messageId = messageId?.takeIf { it > 0 },
                platformUid = platformUid.ifBlank { usage.platformUid },
                providerName = providerName.ifBlank { usage.provider },
                clientType = clientType,
                modelName = effectiveModel,
                inputTokens = input,
                outputTokens = output,
                cacheReadTokens = cacheRead,
                cacheWriteTokens = cacheWrite,
                reasoningTokens = reasoning
            )
        }
    }
}
