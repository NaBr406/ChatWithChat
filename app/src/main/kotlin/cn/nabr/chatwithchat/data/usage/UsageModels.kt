package cn.nabr.chatwithchat.data.usage

import kotlinx.serialization.Serializable

enum class UsageCategory(val wireKey: String) {
    CHAT("chat"),
    TOOL("tool"),
    COMPACTION("compaction"),
    MEMORY("memory"),
    SCHEDULED("scheduled"),
    TITLE("title"),
    RECOMMENDATION("recommendation");

    companion object {
        fun fromWireKey(key: String?): UsageCategory = entries.firstOrNull {
            it.wireKey.equals(key?.trim(), ignoreCase = true)
        } ?: CHAT
    }
}

enum class UsageStatus(val wireKey: String) {
    SUCCEEDED("succeeded"),
    CANCELLED("cancelled"),
    FAILED("failed");

    companion object {
        fun fromWireKey(key: String?): UsageStatus = entries.firstOrNull {
            it.wireKey.equals(key?.trim(), ignoreCase = true)
        } ?: SUCCEEDED
    }
}

enum class UsageRange(val wireKey: String) {
    TODAY("today"),
    SEVEN_DAYS("7d"),
    THIRTY_DAYS("30d"),
    ALL("all")
}

enum class UsageScope {
    ALL,
    CLOUD,
    LOCAL
}

enum class PricingSource(val wireKey: String) {
    CUSTOM("custom"),
    CLOUD_CATALOG("cloud_catalog"),
    BUILTIN_CATALOG("builtin_catalog"),
    FREE_LOCAL("free_local"),
    UNPRICED("unpriced");

    companion object {
        fun fromWireKey(key: String?): PricingSource = entries.firstOrNull {
            it.wireKey.equals(key?.trim(), ignoreCase = true)
        } ?: UNPRICED
    }
}

@Serializable
data class ModelPricingRate(
    val modelKey: String,
    val displayName: String,
    val inputPer1M: Double,
    val outputPer1M: Double,
    val cacheReadPer1M: Double? = null,
    val cacheWritePer1M: Double? = null
)

@Serializable
data class ModelPricingOverride(
    val modelKey: String,
    val inputPer1M: Double,
    val outputPer1M: Double,
    val cacheReadPer1M: Double? = null,
    val cacheWritePer1M: Double? = null,
    val updatedAt: String = ""
)

data class ResolvedModelPricing(
    val source: PricingSource,
    val matchedKey: String?,
    val inputPer1M: Double?,
    val outputPer1M: Double?,
    val cacheReadPer1M: Double?,
    val cacheWritePer1M: Double?
)

@Serializable
data class UsageTotals(
    val requestCount: Int = 0,
    val inputTokens: Long = 0L,
    val outputTokens: Long = 0L,
    val totalTokens: Long = inputTokens + outputTokens,
    val cacheReadTokens: Long = 0L,
    val cacheWriteTokens: Long = 0L,
    val reasoningTokens: Long = 0L,
    val cacheKnownInputTokens: Long = 0L,
    val estimatedCostUsd: Double = 0.0,
    val unpricedModelCount: Int = 0
) {
    val cacheHitRate: Double?
        get() = cacheKnownInputTokens
            .takeIf { it > 0L }
            ?.let { denominator -> cacheReadTokens.toDouble() / denominator.toDouble() }
}

@Serializable
data class UsageDailyPoint(
    val date: String,
    val requestCount: Int,
    val inputTokens: Long,
    val outputTokens: Long,
    val totalTokens: Long,
    val estimatedCostUsd: Double
)

@Serializable
data class UsageModelBreakdown(
    val modelName: String,
    val modelLabel: String = "",
    val protocol: String = "",
    val isLocalFree: Boolean = false,
    val requestCount: Int,
    val inputTokens: Long,
    val outputTokens: Long,
    val totalTokens: Long,
    val cacheReadTokens: Long = 0L,
    val cacheWriteTokens: Long = 0L,
    val reasoningTokens: Long = 0L,
    val cacheKnownInputTokens: Long = 0L,
    val estimatedCostUsd: Double? = null,
    val pricingSource: PricingSource = PricingSource.UNPRICED,
    val matchedPricingKey: String? = null,
    val inputPer1M: Double? = null,
    val outputPer1M: Double? = null,
    val cacheReadPer1M: Double? = null,
    val cacheWritePer1M: Double? = null
) {
    val cacheHitRate: Double?
        get() = cacheKnownInputTokens
            .takeIf { it > 0L }
            ?.let { denominator -> cacheReadTokens.toDouble() / denominator.toDouble() }
}

@Serializable
data class UsageCategoryBreakdown(
    val category: UsageCategory,
    val requestCount: Int,
    val inputTokens: Long,
    val outputTokens: Long,
    val totalTokens: Long,
    val estimatedCostUsd: Double
)

@Serializable
data class UsageSummary(
    val range: UsageRange,
    val currency: String = ModelPricingCatalog.CURRENCY,
    val catalogVersion: String = ModelPricingCatalog.CATALOG_VERSION,
    val revision: Int = 0,
    val clearedAt: String? = null,
    val totals: UsageTotals = UsageTotals(),
    val daily: List<UsageDailyPoint> = emptyList(),
    val byModel: List<UsageModelBreakdown> = emptyList(),
    val byCategory: List<UsageCategoryBreakdown> = emptyList()
)

@Serializable
data class UsagePricingBundle(
    val catalogVersion: String = ModelPricingCatalog.CATALOG_VERSION,
    val currency: String = ModelPricingCatalog.CURRENCY,
    val builtinCatalog: List<ModelPricingRate> = ModelPricingCatalog.BUILTIN_RATES,
    val overrides: List<ModelPricingOverride> = emptyList()
)
