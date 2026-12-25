package cn.nabr.chatwithchat.data.cloud

import cn.nabr.chatwithchat.data.usage.ModelPricingOverride
import cn.nabr.chatwithchat.data.usage.ModelPricingRate
import cn.nabr.chatwithchat.data.usage.PricingSource
import cn.nabr.chatwithchat.data.usage.UsageCategory
import cn.nabr.chatwithchat.data.usage.UsageCategoryBreakdown
import cn.nabr.chatwithchat.data.usage.UsageDailyPoint
import cn.nabr.chatwithchat.data.usage.UsageModelBreakdown
import cn.nabr.chatwithchat.data.usage.UsagePricingBundle
import cn.nabr.chatwithchat.data.usage.UsageRange
import cn.nabr.chatwithchat.data.usage.UsageSummary
import cn.nabr.chatwithchat.data.usage.UsageTotals
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

internal const val MAIN_CLOUD_USAGE_CACHE_FILE = "cloud-usage-cache-v1"

@Serializable
data class CloudUsageTotalsDto(
    val requestCount: Int = 0,
    val inputTokens: Long = 0L,
    val outputTokens: Long = 0L,
    val totalTokens: Long = 0L,
    val cacheReadTokens: Long = 0L,
    val cacheWriteTokens: Long = 0L,
    val reasoningTokens: Long = 0L,
    val cacheKnownInputTokens: Long = 0L,
    val estimatedCostUsd: Double = 0.0,
    val unpricedModelCount: Int = 0
)

@Serializable
data class CloudUsageDailyDto(
    val date: String,
    val requestCount: Int = 0,
    val inputTokens: Long = 0L,
    val outputTokens: Long = 0L,
    val totalTokens: Long = 0L,
    val estimatedCostUsd: Double = 0.0
)

@Serializable
data class CloudUsageModelDto(
    val modelName: String,
    val modelLabel: String = "",
    val protocol: String = "",
    val isDeviceInference: Boolean = false,
    val requestCount: Int = 0,
    val inputTokens: Long = 0L,
    val outputTokens: Long = 0L,
    val totalTokens: Long = 0L,
    val cacheReadTokens: Long = 0L,
    val cacheWriteTokens: Long = 0L,
    val reasoningTokens: Long = 0L,
    val cacheKnownInputTokens: Long = 0L,
    val estimatedCostUsd: Double? = null,
    val pricingSource: String = "unpriced",
    val matchedPricingKey: String? = null,
    val inputPer1M: Double? = null,
    val outputPer1M: Double? = null,
    val cacheReadPer1M: Double? = null,
    val cacheWritePer1M: Double? = null
)

@Serializable
data class CloudUsageCategoryDto(
    val category: String,
    val requestCount: Int = 0,
    val inputTokens: Long = 0L,
    val outputTokens: Long = 0L,
    val totalTokens: Long = 0L,
    val estimatedCostUsd: Double = 0.0
)

@Serializable
data class CloudUsageSummaryDto(
    val range: String = "7d",
    val tzOffsetMinutes: Int = 0,
    val currency: String = "USD",
    val catalogVersion: String = "",
    val revision: Int = 0,
    val clearedAt: String? = null,
    val totals: CloudUsageTotalsDto = CloudUsageTotalsDto(),
    val daily: List<CloudUsageDailyDto> = emptyList(),
    val byModel: List<CloudUsageModelDto> = emptyList(),
    val byCategory: List<CloudUsageCategoryDto> = emptyList()
) {
    fun toDomain(): UsageSummary {
        val parsedRange = UsageRange.entries.firstOrNull { it.wireKey == range } ?: UsageRange.SEVEN_DAYS
        return UsageSummary(
            range = parsedRange,
            currency = currency,
            catalogVersion = catalogVersion,
            revision = revision,
            clearedAt = clearedAt,
            totals = UsageTotals(
                requestCount = totals.requestCount,
                inputTokens = totals.inputTokens,
                outputTokens = totals.outputTokens,
                totalTokens = totals.totalTokens,
                cacheReadTokens = totals.cacheReadTokens,
                cacheWriteTokens = totals.cacheWriteTokens,
                reasoningTokens = totals.reasoningTokens,
                cacheKnownInputTokens = totals.cacheKnownInputTokens,
                estimatedCostUsd = totals.estimatedCostUsd,
                unpricedModelCount = totals.unpricedModelCount
            ),
            daily = daily.map { point ->
                UsageDailyPoint(
                    date = point.date,
                    requestCount = point.requestCount,
                    inputTokens = point.inputTokens,
                    outputTokens = point.outputTokens,
                    totalTokens = point.totalTokens,
                    estimatedCostUsd = point.estimatedCostUsd
                )
            },
            byModel = byModel.map { item ->
                UsageModelBreakdown(
                    modelName = item.modelName,
                    modelLabel = item.modelLabel,
                    protocol = item.protocol,
                    isLocalFree = item.isDeviceInference,
                    requestCount = item.requestCount,
                    inputTokens = item.inputTokens,
                    outputTokens = item.outputTokens,
                    totalTokens = item.totalTokens,
                    cacheReadTokens = item.cacheReadTokens,
                    cacheWriteTokens = item.cacheWriteTokens,
                    reasoningTokens = item.reasoningTokens,
                    cacheKnownInputTokens = item.cacheKnownInputTokens,
                    estimatedCostUsd = item.estimatedCostUsd,
                    pricingSource = PricingSource.fromWireKey(item.pricingSource),
                    matchedPricingKey = item.matchedPricingKey,
                    inputPer1M = item.inputPer1M,
                    outputPer1M = item.outputPer1M,
                    cacheReadPer1M = item.cacheReadPer1M,
                    cacheWritePer1M = item.cacheWritePer1M
                )
            },
            byCategory = byCategory.map { item ->
                UsageCategoryBreakdown(
                    category = UsageCategory.fromWireKey(item.category),
                    requestCount = item.requestCount,
                    inputTokens = item.inputTokens,
                    outputTokens = item.outputTokens,
                    totalTokens = item.totalTokens,
                    estimatedCostUsd = item.estimatedCostUsd
                )
            }
        )
    }
}

@Serializable
data class CloudUsagePricingRateDto(
    val modelKey: String,
    val displayName: String,
    val inputPer1M: Double,
    val outputPer1M: Double,
    val cacheReadPer1M: Double? = null,
    val cacheWritePer1M: Double? = null
)

@Serializable
data class CloudUsagePricingOverrideDto(
    val modelKey: String,
    val inputPer1M: Double,
    val outputPer1M: Double,
    val cacheReadPer1M: Double? = null,
    val cacheWritePer1M: Double? = null,
    val updatedAt: String = ""
)

@Serializable
data class CloudUsagePricingDto(
    val catalogVersion: String = "",
    val currency: String = "USD",
    val builtinCatalog: List<CloudUsagePricingRateDto> = emptyList(),
    val overrides: List<CloudUsagePricingOverrideDto> = emptyList()
) {
    fun toDomain(): UsagePricingBundle = UsagePricingBundle(
        catalogVersion = catalogVersion,
        currency = currency,
        builtinCatalog = builtinCatalog.map { rate ->
            ModelPricingRate(
                modelKey = rate.modelKey,
                displayName = rate.displayName,
                inputPer1M = rate.inputPer1M,
                outputPer1M = rate.outputPer1M,
                cacheReadPer1M = rate.cacheReadPer1M,
                cacheWritePer1M = rate.cacheWritePer1M
            )
        },
        overrides = overrides.map { item ->
            ModelPricingOverride(
                modelKey = item.modelKey,
                inputPer1M = item.inputPer1M,
                outputPer1M = item.outputPer1M,
                cacheReadPer1M = item.cacheReadPer1M,
                cacheWritePer1M = item.cacheWritePer1M,
                updatedAt = item.updatedAt
            )
        }
    )
}

@Serializable
data class CloudUsageClearReply(
    val clearedCount: Int = 0,
    val clearedAt: String = "",
    val revision: Int = 0
)

@Serializable
internal data class CloudUsageCachePayload(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val cachedAtMs: Long,
    val summaries: Map<String, CloudUsageSummaryDto> = emptyMap(),
    val pricing: CloudUsagePricingDto? = null
) {
    fun valid(): Boolean = schemaVersion == CURRENT_SCHEMA_VERSION && cachedAtMs > 0L && summaries.size <= 16

    companion object {
        const val CURRENT_SCHEMA_VERSION = 1

        fun summaryCacheKey(range: UsageRange, tzOffsetMinutes: Int): String = "${range.wireKey}:$tzOffsetMinutes"
    }
}

private const val USAGE_CACHE_WIRE_VERSION = 1
private const val USAGE_CACHE_IV_BYTES = 12
private const val USAGE_CACHE_GCM_TAG_BITS = 128
private const val MAX_USAGE_CACHE_BYTES = 512 * 1024

internal class MainCloudUsageCacheStore(
    private val cacheFile: File,
    private val keys: CloudSessionKeyStore = AndroidCloudSessionKeys("cwc.cloud.usage.cache.v1")
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Synchronized
    fun read(profile: MainCloudProfile, accountScope: String): CloudUsageCachePayload? {
        if (!accountScope.matches(cloudAccountScopePattern)) return null
        val plain = readEncrypted(cacheFile, MAX_USAGE_CACHE_BYTES, aad(profile, accountScope))
            ?: return null
        return try {
            val decoded = json.decodeFromString(CloudUsageCachePayload.serializer(), plain.decodeToString())
            decoded.takeIf { it.valid() }
        } catch (_: Exception) {
            null
        } finally {
            plain.fill(0)
        }
    }

    @Synchronized
    fun write(profile: MainCloudProfile, accountScope: String, payload: CloudUsageCachePayload): Boolean {
        if (!accountScope.matches(cloudAccountScopePattern) || !payload.valid()) return false
        val plain = json.encodeToString(CloudUsageCachePayload.serializer(), payload).encodeToByteArray()
        return try {
            writeEncrypted(cacheFile, ".cloud-usage-", MAX_USAGE_CACHE_BYTES, aad(profile, accountScope), plain)
        } finally {
            plain.fill(0)
        }
    }

    @Synchronized
    fun clear(): Boolean {
        val clearedKey = runCatching { keys.clear() }.isSuccess
        val clearedFile = runCatching { Files.deleteIfExists(cacheFile.toPath()) }.isSuccess
        return clearedKey || clearedFile
    }

    private fun readEncrypted(file: File, maxBytes: Int, associatedData: ByteArray): ByteArray? {
        val path = file.toPath()
        val bytes = try {
            if (Files.notExists(path, NOFOLLOW_LINKS) || !Files.isRegularFile(path, NOFOLLOW_LINKS)) return null
            Files.newInputStream(path, NOFOLLOW_LINKS).use { input ->
                val buffer = ByteArray(maxBytes + 1)
                var size = 0
                while (size < buffer.size) {
                    val count = input.read(buffer, size, buffer.size - size)
                    if (count <= 0) break
                    size += count
                }
                buffer.copyOf(size)
            }
        } catch (_: Exception) {
            return null
        }
        if (bytes.size !in (1 + USAGE_CACHE_IV_BYTES + USAGE_CACHE_GCM_TAG_BITS / 8 + 1)..maxBytes ||
            bytes[0].toInt() != USAGE_CACHE_WIRE_VERSION
        ) return null
        val key = runCatching { keys.key(create = false) }.getOrNull() ?: return null
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(USAGE_CACHE_GCM_TAG_BITS, bytes, 1, USAGE_CACHE_IV_BYTES))
                updateAAD(associatedData)
            }
            cipher.doFinal(bytes, 1 + USAGE_CACHE_IV_BYTES, bytes.size - 1 - USAGE_CACHE_IV_BYTES)
        } catch (_: Exception) {
            null
        }
    }

    private fun writeEncrypted(
        file: File,
        prefix: String,
        maxBytes: Int,
        associatedData: ByteArray,
        plain: ByteArray
    ): Boolean {
        return try {
            val key = keys.key(create = true) ?: return false
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key)
            cipher.updateAAD(associatedData)
            val iv = cipher.iv
            if (iv.size != USAGE_CACHE_IV_BYTES) return false
            val wire = byteArrayOf(USAGE_CACHE_WIRE_VERSION.toByte()) + iv + cipher.doFinal(plain)
            if (wire.size > maxBytes) return false
            val path = file.toPath()
            val parent = path.parent ?: return false
            val temp = Files.createTempFile(parent, prefix, ".tmp")
            try {
                temp.toFile().outputStream().use { output ->
                    output.write(wire)
                    output.fd.sync()
                }
                Files.move(temp, path, ATOMIC_MOVE, REPLACE_EXISTING)
            } finally {
                Files.deleteIfExists(temp)
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun aad(profile: MainCloudProfile, accountScope: String): ByteArray =
        (
            "cwc.android.cloud.usage.1\u0000" +
                profile.origin.canonical + "\u0000" +
                (profile.trust?.fingerprint ?: "system") + "\u0000" +
                accountScope
            ).toByteArray(Charsets.US_ASCII)
}
