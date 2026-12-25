package cn.nabr.chatwithchat.data.usage

import cn.nabr.chatwithchat.data.cloud.CloudUsagePricingDto
import cn.nabr.chatwithchat.data.cloud.CloudUsageSummaryDto
import cn.nabr.chatwithchat.data.database.entity.PlatformV2
import cn.nabr.chatwithchat.data.database.entity.UsageRecordEntity
import cn.nabr.chatwithchat.data.dto.CompletionTokensDetails
import cn.nabr.chatwithchat.data.dto.OutputTokensDetails
import cn.nabr.chatwithchat.data.dto.ProviderUsage
import cn.nabr.chatwithchat.data.model.ClientType
import cn.nabr.chatwithchat.data.token.TokenUsageEstimator
import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UsageStatisticsTest {

    private val testPlatform = PlatformV2(
        name = "OpenAI",
        compatibleType = ClientType.OPENAI,
        apiUrl = "https://api.openai.com/v1",
        model = "gpt-4o"
    )

    @Test
    fun pricingCatalog_resolvesFamiliesAndComputesExactCacheCost() {
        val gpt4o = ModelPricingCatalog.resolve("openai/gpt-4o-2024-11-20")
        assertEquals(PricingSource.BUILTIN_CATALOG, gpt4o.source)
        assertEquals("gpt-4o", gpt4o.matchedKey)
        assertEquals(2.5, gpt4o.inputPer1M!!, 1e-9)

        val claude = ModelPricingCatalog.resolve("anthropic/claude-sonnet-4.5-20250929")
        assertEquals(PricingSource.BUILTIN_CATALOG, claude.source)
        assertEquals("claude-sonnet-4-5", claude.matchedKey)

        val claude56 = ModelPricingCatalog.resolve("anthropic/claude-opus-5.6")
        assertEquals("claude-opus-5-6", claude56.matchedKey)
        assertEquals(4.0, claude56.inputPer1M!!, 1e-9)

        val gpt54 = ModelPricingCatalog.resolve("openai/gpt-5.4-mini-2026-03-17")
        assertEquals("gpt-5.4-mini", gpt54.matchedKey)
        assertEquals(0.75, gpt54.inputPer1M!!, 1e-9)

        val gemini31 = ModelPricingCatalog.resolve("models/gemini-3.1-pro-preview")
        assertEquals("gemini-3.1-pro", gemini31.matchedKey)
        assertEquals(2.0, gemini31.inputPer1M!!, 1e-9)

        val deepseekFlash = ModelPricingCatalog.resolve("deepseek/deepseek-v4-1-flash-261214")
        assertEquals("deepseek-v4.1-flash", deepseekFlash.matchedKey)
        assertEquals(0.15, deepseekFlash.inputPer1M!!, 1e-9)

        val glm54 = ModelPricingCatalog.resolve("volcengine/glm-5-4-261123")
        assertEquals("glm-5.4", glm54.matchedKey)
        assertEquals(1.4, glm54.inputPer1M!!, 1e-9)
        val cost = ModelPricingCatalog.computeCostUsd(
            inputTokens = 1_000_000L,
            outputTokens = 100_000L,
            cacheReadTokens = 500_000L,
            cacheWriteTokens = 200_000L,
            pricing = claude
        )
        assertNotNull(cost)
        // 0.3*3 + 0.5*0.3 + 0.2*3.75 + 0.1*15 = 3.3
        assertTrue(abs(cost!! - 3.3) < 1e-9)

        val localFree = ModelPricingCatalog.resolve("llama3.2", isLocalFree = true)
        assertEquals(PricingSource.FREE_LOCAL, localFree.source)
        assertEquals(0.0, ModelPricingCatalog.computeCostUsd(10_000, 2_000, 0, 0, localFree)!!, 1e-9)

        val unpriced = ModelPricingCatalog.resolve("private-finetune-v3")
        assertEquals(PricingSource.UNPRICED, unpriced.source)
        assertNull(ModelPricingCatalog.computeCostUsd(10_000, 2_000, 0, 0, unpriced))

        val override = ModelPricingOverride(
            modelKey = "private-finetune-v3",
            inputPer1M = 1.0,
            outputPer1M = 4.0,
            cacheReadPer1M = 0.2,
            cacheWritePer1M = null
        )
        val overridden = ModelPricingCatalog.resolve("private-finetune-v3", customOverrides = listOf(override))
        assertEquals(PricingSource.CUSTOM, overridden.source)
        val overrideCost = ModelPricingCatalog.computeCostUsd(1_000_000, 500_000, 500_000, 0, overridden)
        assertTrue(abs(overrideCost!! - 2.6) < 1e-9)
    }

    @Test
    fun ledgerRecorder_strictlyExcludesEstimatedUsageAndNormalizesAnthropicInput() {
        val estimated = TokenUsageEstimator.estimateRequestUsage(
            requestText = "Hello world",
            outputText = "Hi there",
            platform = testPlatform,
            label = "Chat"
        )
        assertTrue(estimated.isEstimated)
        val rejected = RoomUsageLedgerRecorder.toActualLedgerEntity(
            usage = estimated,
            platformUid = testPlatform.uid,
            providerName = testPlatform.name,
            clientType = testPlatform.requestClientType.name,
            modelName = testPlatform.model,
            category = UsageCategory.CHAT
        )
        assertNull(rejected)

        val anthropicPlatform = testPlatform.copy(
            name = "Anthropic",
            compatibleType = ClientType.ANTHROPIC,
            model = "claude-sonnet-4"
        )
        val anthropicActual = ProviderUsage(
            inputTokens = 100,
            outputTokens = 40,
            cacheReadInputTokens = 300,
            cacheCreationInputTokens = 50
        ).toTokenUsageRecord(anthropicPlatform, "Anthropic")
        assertNotNull(anthropicActual)
        assertEquals(450, anthropicActual!!.normalizedLedgerInputTokens())

        val entity = RoomUsageLedgerRecorder.toActualLedgerEntity(
            usage = anthropicActual,
            platformUid = anthropicPlatform.uid,
            providerName = anthropicPlatform.name,
            clientType = anthropicPlatform.requestClientType.name,
            modelName = anthropicPlatform.model,
            category = UsageCategory.CHAT
        )
        assertNotNull(entity)
        assertEquals(450, entity!!.inputTokens)
        assertEquals(40, entity.outputTokens)
        assertEquals(300, entity.cacheReadTokens)
        assertEquals(50, entity.cacheWriteTokens)
    }

    @Test
    fun providerUsage_parsesReasoningTokensAcrossOpenAIAndGoogle() {
        val openAiChat = ProviderUsage(
            promptTokens = 100,
            completionTokens = 80,
            completionTokensDetails = CompletionTokensDetails(reasoningTokens = 35)
        ).toTokenUsageRecord(testPlatform, "OpenAI")
        assertEquals(35, openAiChat?.reasoningTokens)

        val openAiResponses = ProviderUsage(
            inputTokens = 120,
            outputTokens = 90,
            outputTokensDetails = OutputTokensDetails(reasoningTokens = 50)
        ).toTokenUsageRecord(testPlatform, "Responses")
        assertEquals(50, openAiResponses?.reasoningTokens)

        val google = ProviderUsage(
            promptTokens = 200,
            completionTokens = 110,
            thoughtsTokenCount = 45
        ).toTokenUsageRecord(testPlatform.copy(compatibleType = ClientType.GOOGLE), "Google")
        assertEquals(45, google?.reasoningTokens)
    }

    @Test
    fun aggregator_aggregatesLocalAndMergesWithCloudAccurately() {
        val zone = ZoneId.of("UTC")
        val nowMs = Instant.parse("2026-12-25T12:00:00Z").toEpochMilli()
        val localRecords = listOf(
            UsageRecordEntity(
                recordedAtMs = nowMs,
                category = UsageCategory.CHAT.wireKey,
                modelName = "gpt-4o",
                providerName = "OpenAI",
                clientType = ClientType.OPENAI.name,
                inputTokens = 1_000_000,
                outputTokens = 500_000,
                cacheReadTokens = 200_000
            ),
            UsageRecordEntity(
                recordedAtMs = nowMs,
                category = UsageCategory.MEMORY.wireKey,
                modelName = "qwen2.5:7b",
                providerName = "Ollama",
                clientType = ClientType.OLLAMA.name,
                inputTokens = 20_000,
                outputTokens = 5_000
            )
        )
        val localSummary = UsageAggregator.aggregateLocal(
            records = localRecords,
            range = UsageRange.SEVEN_DAYS,
            zoneId = zone,
            nowMs = nowMs
        )
        assertEquals(2, localSummary.totals.requestCount)
        assertEquals(1_020_000L, localSummary.totals.inputTokens)
        assertEquals(505_000L, localSummary.totals.outputTokens)
        assertEquals(0, localSummary.totals.unpricedModelCount)
        // gpt-4o: 0.8*2.5 + 0.2*1.25 + 0.5*10 = 7.25; Ollama: 0
        assertTrue(abs(localSummary.totals.estimatedCostUsd - 7.25) < 1e-6)
        assertEquals(2, localSummary.byCategory.size)

        val cloudWire = """
            {
              "range":"7d",
              "tzOffsetMinutes":0,
              "currency":"USD",
              "catalogVersion":"2026-12",
              "revision":2,
              "clearedAt":null,
              "totals":{
                "requestCount":1,
                "inputTokens":500000,
                "outputTokens":100000,
                "totalTokens":600000,
                "cacheReadTokens":0,
                "cacheWriteTokens":0,
                "reasoningTokens":10000,
                "cacheKnownInputTokens":0,
                "estimatedCostUsd":2.25,
                "unpricedModelCount":0
              },
              "daily":[
                {"date":"2026-12-25","requestCount":1,"inputTokens":500000,"outputTokens":100000,"totalTokens":600000,"estimatedCostUsd":2.25}
              ],
              "byModel":[
                {
                  "modelName":"gpt-4o",
                  "modelLabel":"Cloud GPT-4o",
                  "protocol":"openai",
                  "isDeviceInference":false,
                  "requestCount":1,
                  "inputTokens":500000,
                  "outputTokens":100000,
                  "totalTokens":600000,
                  "cacheReadTokens":0,
                  "cacheWriteTokens":0,
                  "reasoningTokens":10000,
                  "cacheKnownInputTokens":0,
                  "estimatedCostUsd":2.25,
                  "pricingSource":"cloud_catalog",
                  "matchedPricingKey":"gpt-4o",
                  "inputPer1M":2.5,
                  "outputPer1M":10.0,
                  "cacheReadPer1M":1.25,
                  "cacheWritePer1M":null
                }
              ],
              "byCategory":[
                {"category":"compaction","requestCount":1,"inputTokens":500000,"outputTokens":100000,"totalTokens":600000,"estimatedCostUsd":2.25}
              ]
            }
        """.trimIndent()
        val json = Json { ignoreUnknownKeys = true }
        val cloudSummary = json.decodeFromString(CloudUsageSummaryDto.serializer(), cloudWire).toDomain()
        val merged = UsageAggregator.mergeSummaries(cloudSummary, localSummary)

        assertEquals(3, merged.totals.requestCount)
        assertEquals(1_520_000L, merged.totals.inputTokens)
        assertEquals(605_000L, merged.totals.outputTokens)
        assertEquals(10_000L, merged.totals.reasoningTokens)
        assertTrue(abs(merged.totals.estimatedCostUsd - 9.5) < 1e-6)
        assertEquals(1, merged.daily.size)
        assertEquals("2026-12-25", merged.daily.single().date)
        assertEquals(3, merged.daily.single().requestCount)
        assertEquals(2, merged.byModel.size)
        assertEquals(3, merged.byCategory.size)

        val pricingWire = """
            {
              "catalogVersion":"2026-12",
              "currency":"USD",
              "builtinCatalog":[{"modelKey":"gpt-4o","displayName":"GPT-4o","inputPer1M":2.5,"outputPer1M":10.0,"cacheReadPer1M":1.25,"cacheWritePer1M":null}],
              "overrides":[{"modelKey":"custom-m","inputPer1M":1.0,"outputPer1M":3.0,"cacheReadPer1M":null,"cacheWritePer1M":null,"updatedAt":"2026-12-25T00:00:00Z"}]
            }
        """.trimIndent()
        val pricing = json.decodeFromString(CloudUsagePricingDto.serializer(), pricingWire).toDomain()
        assertEquals("2026-12", pricing.catalogVersion)
        assertEquals(1, pricing.builtinCatalog.size)
        assertEquals(1, pricing.overrides.size)
    }
}
