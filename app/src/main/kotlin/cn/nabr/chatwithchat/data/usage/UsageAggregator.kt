package cn.nabr.chatwithchat.data.usage

import cn.nabr.chatwithchat.data.database.entity.UsageRecordEntity
import cn.nabr.chatwithchat.data.model.ClientType
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

object UsageAggregator {
    private val DAY_FORMATTER: DateTimeFormatter = DateTimeFormatter.ISO_LOCAL_DATE

    fun rangeStartMs(
        range: UsageRange,
        zoneId: ZoneId = ZoneId.systemDefault(),
        nowMs: Long = System.currentTimeMillis()
    ): Long? {
        if (range == UsageRange.ALL) return null
        val today = Instant.ofEpochMilli(nowMs).atZone(zoneId).toLocalDate()
        val daysBack = when (range) {
            UsageRange.TODAY -> 0L
            UsageRange.SEVEN_DAYS -> 6L
            UsageRange.THIRTY_DAYS -> 29L
            UsageRange.ALL -> return null
        }
        return today.minusDays(daysBack).atStartOfDay(zoneId).toInstant().toEpochMilli()
    }

    fun aggregateLocal(
        records: List<UsageRecordEntity>,
        range: UsageRange,
        customOverrides: List<ModelPricingOverride> = emptyList(),
        cloudCatalog: List<ModelPricingRate>? = null,
        zoneId: ZoneId = ZoneId.systemDefault(),
        nowMs: Long = System.currentTimeMillis(),
        clearedAtIso: String? = null
    ): UsageSummary {
        val sinceMs = rangeStartMs(range, zoneId, nowMs)
        val filtered = if (sinceMs == null) {
            records
        } else {
            records.filter { it.recordedAtMs >= sinceMs }
        }

        val pricingCache = HashMap<Pair<String, Boolean>, ResolvedModelPricing>()
        fun pricingFor(modelName: String, isLocalFree: Boolean): ResolvedModelPricing =
            pricingCache.getOrPut(modelName to isLocalFree) {
                ModelPricingCatalog.resolve(
                    modelName = modelName,
                    customOverrides = customOverrides,
                    cloudCatalog = cloudCatalog,
                    isLocalFree = isLocalFree
                )
            }

        data class ModelAccum(
            val modelName: String,
            var modelLabel: String,
            var protocol: String,
            val isLocalFree: Boolean,
            var requestCount: Int = 0,
            var inputTokens: Long = 0L,
            var outputTokens: Long = 0L,
            var cacheReadTokens: Long = 0L,
            var cacheWriteTokens: Long = 0L,
            var reasoningTokens: Long = 0L,
            var cacheKnownInputTokens: Long = 0L
        )

        data class DayAccum(
            val date: String,
            var requestCount: Int = 0,
            var inputTokens: Long = 0L,
            var outputTokens: Long = 0L,
            var estimatedCostUsd: Double = 0.0
        )

        data class CategoryAccum(
            val category: UsageCategory,
            var requestCount: Int = 0,
            var inputTokens: Long = 0L,
            var outputTokens: Long = 0L,
            var estimatedCostUsd: Double = 0.0
        )

        val modelMap = LinkedHashMap<Pair<String, Boolean>, ModelAccum>()
        val dayMap = LinkedHashMap<String, DayAccum>()
        val catMap = LinkedHashMap<UsageCategory, CategoryAccum>()

        for (rec in filtered) {
            val isLocalFree = rec.clientType.equals(ClientType.OLLAMA.name, ignoreCase = true)
            val resolved = pricingFor(rec.modelName, isLocalFree)
            val input = rec.inputTokens.toLong().coerceAtLeast(0L)
            val output = rec.outputTokens.toLong().coerceAtLeast(0L)
            val cacheRead = rec.cacheReadTokens?.toLong()?.coerceAtLeast(0L) ?: 0L
            val cacheWrite = rec.cacheWriteTokens?.toLong()?.coerceAtLeast(0L) ?: 0L
            val reasoning = rec.reasoningTokens?.toLong()?.coerceAtLeast(0L) ?: 0L
            val cacheKnownInput = if (rec.cacheReadTokens != null) input else 0L
            val cost = ModelPricingCatalog.computeCostUsd(
                inputTokens = input,
                outputTokens = output,
                cacheReadTokens = cacheRead,
                cacheWriteTokens = cacheWrite,
                pricing = resolved
            ) ?: 0.0

            val modelAcc = modelMap.getOrPut(rec.modelName to isLocalFree) {
                ModelAccum(
                    modelName = rec.modelName,
                    modelLabel = rec.providerName,
                    protocol = rec.clientType,
                    isLocalFree = isLocalFree
                )
            }
            modelAcc.requestCount += 1
            modelAcc.inputTokens += input
            modelAcc.outputTokens += output
            modelAcc.cacheReadTokens += cacheRead
            modelAcc.cacheWriteTokens += cacheWrite
            modelAcc.reasoningTokens += reasoning
            modelAcc.cacheKnownInputTokens += cacheKnownInput

            val dayKey = Instant.ofEpochMilli(rec.recordedAtMs)
                .atZone(zoneId)
                .toLocalDate()
                .format(DAY_FORMATTER)
            val dayAcc = dayMap.getOrPut(dayKey) { DayAccum(date = dayKey) }
            dayAcc.requestCount += 1
            dayAcc.inputTokens += input
            dayAcc.outputTokens += output
            dayAcc.estimatedCostUsd += cost

            val category = UsageCategory.fromWireKey(rec.category)
            val catAcc = catMap.getOrPut(category) { CategoryAccum(category = category) }
            catAcc.requestCount += 1
            catAcc.inputTokens += input
            catAcc.outputTokens += output
            catAcc.estimatedCostUsd += cost
        }

        var totalRequests = 0
        var totalInput = 0L
        var totalOutput = 0L
        var totalCacheRead = 0L
        var totalCacheWrite = 0L
        var totalReasoning = 0L
        var totalCacheKnownInput = 0L
        var totalCost = 0.0
        var unpricedModels = 0

        val byModel = modelMap.values.map { acc ->
            val resolved = pricingFor(acc.modelName, acc.isLocalFree)
            val cost = ModelPricingCatalog.computeCostUsd(
                inputTokens = acc.inputTokens,
                outputTokens = acc.outputTokens,
                cacheReadTokens = acc.cacheReadTokens,
                cacheWriteTokens = acc.cacheWriteTokens,
                pricing = resolved
            )
            totalRequests += acc.requestCount
            totalInput += acc.inputTokens
            totalOutput += acc.outputTokens
            totalCacheRead += acc.cacheReadTokens
            totalCacheWrite += acc.cacheWriteTokens
            totalReasoning += acc.reasoningTokens
            totalCacheKnownInput += acc.cacheKnownInputTokens
            if (cost == null) {
                unpricedModels += 1
            } else {
                totalCost += cost
            }
            UsageModelBreakdown(
                modelName = acc.modelName,
                modelLabel = acc.modelLabel,
                protocol = acc.protocol,
                isLocalFree = acc.isLocalFree,
                requestCount = acc.requestCount,
                inputTokens = acc.inputTokens,
                outputTokens = acc.outputTokens,
                totalTokens = acc.inputTokens + acc.outputTokens,
                cacheReadTokens = acc.cacheReadTokens,
                cacheWriteTokens = acc.cacheWriteTokens,
                reasoningTokens = acc.reasoningTokens,
                cacheKnownInputTokens = acc.cacheKnownInputTokens,
                estimatedCostUsd = cost?.let(ModelPricingCatalog::roundUsd),
                pricingSource = resolved.source,
                matchedPricingKey = resolved.matchedKey,
                inputPer1M = resolved.inputPer1M,
                outputPer1M = resolved.outputPer1M,
                cacheReadPer1M = resolved.cacheReadPer1M,
                cacheWritePer1M = resolved.cacheWritePer1M
            )
        }.sortedWith(compareByDescending<UsageModelBreakdown> { it.totalTokens }.thenBy { it.modelName })

        val daily = dayMap.values
            .sortedBy { it.date }
            .map { d ->
                UsageDailyPoint(
                    date = d.date,
                    requestCount = d.requestCount,
                    inputTokens = d.inputTokens,
                    outputTokens = d.outputTokens,
                    totalTokens = d.inputTokens + d.outputTokens,
                    estimatedCostUsd = ModelPricingCatalog.roundUsd(d.estimatedCostUsd)
                )
            }

        val byCategory = catMap.values
            .map { c ->
                UsageCategoryBreakdown(
                    category = c.category,
                    requestCount = c.requestCount,
                    inputTokens = c.inputTokens,
                    outputTokens = c.outputTokens,
                    totalTokens = c.inputTokens + c.outputTokens,
                    estimatedCostUsd = ModelPricingCatalog.roundUsd(c.estimatedCostUsd)
                )
            }
            .sortedWith(compareByDescending<UsageCategoryBreakdown> { it.totalTokens }.thenBy { it.category.wireKey })

        return UsageSummary(
            range = range,
            currency = ModelPricingCatalog.CURRENCY,
            catalogVersion = ModelPricingCatalog.CATALOG_VERSION,
            clearedAt = clearedAtIso,
            totals = UsageTotals(
                requestCount = totalRequests,
                inputTokens = totalInput,
                outputTokens = totalOutput,
                totalTokens = totalInput + totalOutput,
                cacheReadTokens = totalCacheRead,
                cacheWriteTokens = totalCacheWrite,
                reasoningTokens = totalReasoning,
                cacheKnownInputTokens = totalCacheKnownInput,
                estimatedCostUsd = ModelPricingCatalog.roundUsd(totalCost),
                unpricedModelCount = unpricedModels
            ),
            daily = daily,
            byModel = byModel,
            byCategory = byCategory
        )
    }

    fun mergeSummaries(cloud: UsageSummary, local: UsageSummary): UsageSummary {
        val dailyMap = LinkedHashMap<String, UsageDailyPoint>()
        for (point in cloud.daily + local.daily) {
            val existing = dailyMap[point.date]
            dailyMap[point.date] = if (existing == null) {
                point
            } else {
                UsageDailyPoint(
                    date = point.date,
                    requestCount = existing.requestCount + point.requestCount,
                    inputTokens = existing.inputTokens + point.inputTokens,
                    outputTokens = existing.outputTokens + point.outputTokens,
                    totalTokens = existing.totalTokens + point.totalTokens,
                    estimatedCostUsd = ModelPricingCatalog.roundUsd(existing.estimatedCostUsd + point.estimatedCostUsd)
                )
            }
        }

        val modelMap = LinkedHashMap<Pair<String, Boolean>, UsageModelBreakdown>()
        for (item in cloud.byModel + local.byModel) {
            val key = item.modelName to item.isLocalFree
            val existing = modelMap[key]
            modelMap[key] = if (existing == null) {
                item
            } else {
                val mergedCost = when {
                    existing.estimatedCostUsd != null && item.estimatedCostUsd != null ->
                        ModelPricingCatalog.roundUsd(existing.estimatedCostUsd + item.estimatedCostUsd)
                    existing.estimatedCostUsd != null -> existing.estimatedCostUsd
                    else -> item.estimatedCostUsd
                }
                existing.copy(
                    modelLabel = existing.modelLabel.ifBlank { item.modelLabel },
                    protocol = existing.protocol.ifBlank { item.protocol },
                    requestCount = existing.requestCount + item.requestCount,
                    inputTokens = existing.inputTokens + item.inputTokens,
                    outputTokens = existing.outputTokens + item.outputTokens,
                    totalTokens = existing.totalTokens + item.totalTokens,
                    cacheReadTokens = existing.cacheReadTokens + item.cacheReadTokens,
                    cacheWriteTokens = existing.cacheWriteTokens + item.cacheWriteTokens,
                    reasoningTokens = existing.reasoningTokens + item.reasoningTokens,
                    cacheKnownInputTokens = existing.cacheKnownInputTokens + item.cacheKnownInputTokens,
                    estimatedCostUsd = mergedCost
                )
            }
        }
        val mergedModels = modelMap.values
            .sortedWith(compareByDescending<UsageModelBreakdown> { it.totalTokens }.thenBy { it.modelName })

        val catMap = LinkedHashMap<UsageCategory, UsageCategoryBreakdown>()
        for (item in cloud.byCategory + local.byCategory) {
            val existing = catMap[item.category]
            catMap[item.category] = if (existing == null) {
                item
            } else {
                UsageCategoryBreakdown(
                    category = item.category,
                    requestCount = existing.requestCount + item.requestCount,
                    inputTokens = existing.inputTokens + item.inputTokens,
                    outputTokens = existing.outputTokens + item.outputTokens,
                    totalTokens = existing.totalTokens + item.totalTokens,
                    estimatedCostUsd = ModelPricingCatalog.roundUsd(existing.estimatedCostUsd + item.estimatedCostUsd)
                )
            }
        }
        val mergedCategories = catMap.values
            .sortedWith(compareByDescending<UsageCategoryBreakdown> { it.totalTokens }.thenBy { it.category.wireKey })

        val unpricedModels = mergedModels.count { it.estimatedCostUsd == null }
        return UsageSummary(
            range = cloud.range,
            currency = cloud.currency,
            catalogVersion = cloud.catalogVersion,
            revision = cloud.revision,
            clearedAt = cloud.clearedAt,
            totals = UsageTotals(
                requestCount = cloud.totals.requestCount + local.totals.requestCount,
                inputTokens = cloud.totals.inputTokens + local.totals.inputTokens,
                outputTokens = cloud.totals.outputTokens + local.totals.outputTokens,
                totalTokens = cloud.totals.totalTokens + local.totals.totalTokens,
                cacheReadTokens = cloud.totals.cacheReadTokens + local.totals.cacheReadTokens,
                cacheWriteTokens = cloud.totals.cacheWriteTokens + local.totals.cacheWriteTokens,
                reasoningTokens = cloud.totals.reasoningTokens + local.totals.reasoningTokens,
                cacheKnownInputTokens = cloud.totals.cacheKnownInputTokens + local.totals.cacheKnownInputTokens,
                estimatedCostUsd = ModelPricingCatalog.roundUsd(
                    cloud.totals.estimatedCostUsd + local.totals.estimatedCostUsd
                ),
                unpricedModelCount = unpricedModels
            ),
            daily = dailyMap.values.sortedBy { it.date },
            byModel = mergedModels,
            byCategory = mergedCategories
        )
    }
}
