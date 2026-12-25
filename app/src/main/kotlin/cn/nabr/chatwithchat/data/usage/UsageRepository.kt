package cn.nabr.chatwithchat.data.usage

import cn.nabr.chatwithchat.data.database.dao.PlatformV2Dao
import cn.nabr.chatwithchat.data.database.dao.UsageDao
import cn.nabr.chatwithchat.data.database.entity.ModelPricingOverrideEntity
import cn.nabr.chatwithchat.data.database.entity.UsageLocalStateEntity
import cn.nabr.chatwithchat.data.database.entity.UsageRecordEntity
import java.time.Instant
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

@Singleton
class UsageRepository @Inject constructor(
    private val usageDao: UsageDao,
    private val platformDao: PlatformV2Dao
) {
    private val backfillMutex = Mutex()

    suspend fun ensureLegacyBackfilledOnce(nowMs: Long = System.currentTimeMillis()) {
        backfillMutex.withLock {
            val state = usageDao.getLocalState()
            if (state?.backfilledAtMs != null) return
            val clearedAtMs = state?.clearedAtMs
            val platformsByUid = runCatching { platformDao.getPlatforms() }
                .getOrDefault(emptyList())
                .associateBy { it.uid }

            val toInsert = mutableListOf<UsageRecordEntity>()

            val legacyMessages = runCatching { usageDao.getLegacyMessagesWithUsage() }.getOrDefault(emptyList())
            for (row in legacyMessages) {
                val msgTimeMs = row.createdAtSeconds * 1000L
                if (clearedAtMs == null || msgTimeMs > clearedAtMs) {
                    row.tokenUsage?.let { usage ->
                        val platform = platformsByUid[usage.platformUid]
                        RoomUsageLedgerRecorder.toActualLedgerEntity(
                            usage = usage,
                            platformUid = usage.platformUid,
                            providerName = platform?.name ?: usage.provider,
                            clientType = platform?.requestClientType?.name.orEmpty(),
                            modelName = usage.model,
                            category = UsageCategory.CHAT,
                            chatId = row.chatId,
                            messageId = row.messageId,
                            recordedAtMs = msgTimeMs,
                            dedupKey = "legacy_msg:${row.messageId}:latest"
                        )?.let(toInsert::add)
                    }
                }

                row.revisions.forEachIndexed { index, revision ->
                    val revTimeMs = revision.createdAt * 1000L
                    if (clearedAtMs == null || revTimeMs > clearedAtMs) {
                        revision.tokenUsage?.let { usage ->
                            val platform = platformsByUid[usage.platformUid]
                            RoomUsageLedgerRecorder.toActualLedgerEntity(
                                usage = usage,
                                platformUid = usage.platformUid,
                                providerName = platform?.name ?: usage.provider,
                                clientType = platform?.requestClientType?.name.orEmpty(),
                                modelName = usage.model,
                                category = UsageCategory.CHAT,
                                chatId = row.chatId,
                                messageId = row.messageId,
                                recordedAtMs = revTimeMs,
                                dedupKey = "legacy_msg:${row.messageId}:rev:$index"
                            )?.let(toInsert::add)
                        }
                    }
                }
            }

            val legacyCompactions = runCatching { usageDao.getLegacyCompactionUsages() }.getOrDefault(emptyList())
            for (row in legacyCompactions) {
                if (clearedAtMs != null && row.createdAtMs <= clearedAtMs) continue
                row.compactionUsage?.let { usage ->
                    val platform = platformsByUid[row.platformUid] ?: platformsByUid[usage.platformUid]
                    RoomUsageLedgerRecorder.toActualLedgerEntity(
                        usage = usage,
                        platformUid = row.platformUid,
                        providerName = platform?.name ?: usage.provider,
                        clientType = platform?.requestClientType?.name.orEmpty(),
                        modelName = usage.model,
                        category = UsageCategory.COMPACTION,
                        chatId = row.chatId,
                        recordedAtMs = row.createdAtMs,
                        dedupKey = "legacy_compact:${row.chatId}:${row.platformUid}:${row.segmentIndex}"
                    )?.let(toInsert::add)
                }
            }

            if (toInsert.isNotEmpty()) {
                usageDao.insertUsages(toInsert)
            }
            usageDao.upsertLocalState(
                UsageLocalStateEntity(
                    singletonId = UsageLocalStateEntity.SINGLETON_ID,
                    clearedAtMs = clearedAtMs,
                    backfilledAtMs = nowMs
                )
            )
        }
    }

    suspend fun getLocalSummary(
        range: UsageRange,
        cloudCatalog: List<ModelPricingRate>? = null,
        cloudOverrides: List<ModelPricingOverride> = emptyList(),
        zoneId: ZoneId = ZoneId.systemDefault(),
        nowMs: Long = System.currentTimeMillis()
    ): UsageSummary {
        ensureLegacyBackfilledOnce(nowMs)
        val sinceMs = UsageAggregator.rangeStartMs(range, zoneId, nowMs)
        val records = if (sinceMs == null) usageDao.getAllUsage() else usageDao.getUsageSince(sinceMs)
        val localOverrides = getLocalPricingOverrides()
        // Local overrides take precedence for local records; cloud overrides act as fallback if user configured them on cloud
        val mergedOverrides = buildList {
            val seen = HashSet<String>()
            for (item in localOverrides) {
                if (seen.add(item.modelKey.lowercase())) add(item)
            }
            for (item in cloudOverrides) {
                if (seen.add(item.modelKey.lowercase())) add(item)
            }
        }
        val clearedAtIso = usageDao.getLocalState()?.clearedAtMs?.let { Instant.ofEpochMilli(it).toString() }
        return UsageAggregator.aggregateLocal(
            records = records,
            range = range,
            customOverrides = mergedOverrides,
            cloudCatalog = cloudCatalog,
            zoneId = zoneId,
            nowMs = nowMs,
            clearedAtIso = clearedAtIso
        )
    }

    suspend fun getLocalPricingOverrides(): List<ModelPricingOverride> =
        usageDao.getPricingOverrides().map { entity ->
            ModelPricingOverride(
                modelKey = entity.modelKey,
                inputPer1M = entity.inputPer1M,
                outputPer1M = entity.outputPer1M,
                cacheReadPer1M = entity.cacheReadPer1M,
                cacheWritePer1M = entity.cacheWritePer1M,
                updatedAt = Instant.ofEpochMilli(entity.updatedAtMs).toString()
            )
        }

    suspend fun upsertLocalPricingOverride(
        modelKey: String,
        inputPer1M: Double,
        outputPer1M: Double,
        cacheReadPer1M: Double?,
        cacheWritePer1M: Double?
    ) {
        val normalized = modelKey.trim().lowercase()
        if (normalized.isEmpty()) return
        usageDao.upsertPricingOverride(
            ModelPricingOverrideEntity(
                modelKey = normalized,
                inputPer1M = inputPer1M.coerceAtLeast(0.0),
                outputPer1M = outputPer1M.coerceAtLeast(0.0),
                cacheReadPer1M = cacheReadPer1M?.coerceAtLeast(0.0),
                cacheWritePer1M = cacheWritePer1M?.coerceAtLeast(0.0),
                updatedAtMs = System.currentTimeMillis()
            )
        )
    }

    suspend fun deleteLocalPricingOverride(modelKey: String) {
        val normalized = modelKey.trim().lowercase()
        if (normalized.isEmpty()) return
        usageDao.deletePricingOverride(normalized)
    }

    suspend fun clearLocalUsage(nowMs: Long = System.currentTimeMillis()): Int =
        usageDao.clearAllUsageAndMarkCleared(nowMs)
}
