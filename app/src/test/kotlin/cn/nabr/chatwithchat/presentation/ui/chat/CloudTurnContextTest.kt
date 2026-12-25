package cn.nabr.chatwithchat.presentation.ui.chat

import cn.nabr.chatwithchat.data.cloud.CloudModelRef
import cn.nabr.chatwithchat.data.context.ContextBudget
import cn.nabr.chatwithchat.data.context.ContextStrategy
import cn.nabr.chatwithchat.data.context.ProviderContextPolicy
import cn.nabr.chatwithchat.data.database.entity.PlatformModelV2
import cn.nabr.chatwithchat.data.database.entity.PlatformV2
import cn.nabr.chatwithchat.data.model.ApiProtocol
import cn.nabr.chatwithchat.data.model.ClientType
import cn.nabr.chatwithchat.data.model.LastSelectedModel
import cn.nabr.chatwithchat.data.model.ReasoningMode
import cn.nabr.chatwithchat.data.model.ToolCallStrategy
import cn.nabr.chatwithchat.data.prompt.CoreSystemPrompt
import cn.nabr.chatwithchat.data.repository.SettingRepository
import cn.nabr.chatwithchat.data.richcontent.RichContentPromptBuilder
import cn.nabr.chatwithchat.data.textskill.SkillInvocationSource
import cn.nabr.chatwithchat.data.textskill.TextSkillInvocationCandidate
import cn.nabr.chatwithchat.data.textskill.TextSkillVariantKey
import cn.nabr.chatwithchat.data.tool.ToolCallingMode
import cn.nabr.chatwithchat.data.tool.ToolEnablementOverrides
import cn.nabr.chatwithchat.data.websearch.WebSearchMode
import java.lang.reflect.Proxy
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudTurnContextTest {
    private val ref = CloudModelRef(
        "11111111-1111-1111-1111-111111111111", "renamed-cloud", "model-a", 1, "https://provider.example.com/v1"
    )
    private val local = PlatformV2(
        uid = "local-uid", name = "local-label", compatibleType = ClientType.CUSTOM, enabled = true,
        apiUrl = "https://PROVIDER.example.com/", model = ref.upstreamModel, systemPrompt = "local-guidance",
        temperature = 0.7f, topP = 0.9f, token = "private-provider-token", customHeaders = "X-Key: private-header"
    )
    private val skill = TextSkillInvocationCandidate(TextSkillVariantKey("package", "id", "variant"), SkillInvocationSource.ONE_SHOT)

    private fun builder(
        platforms: List<PlatformV2> = listOf(local),
        models: List<PlatformModelV2> = emptyList(),
        last: LastSelectedModel? = null,
        window: Int = 128_000,
        expectedModel: String = ref.upstreamModel,
        compile: (List<TextSkillInvocationCandidate>) -> String = { error("Unexpected Skill access") }
    ): CloudTurnContextBuilder {
        val type = SettingRepository::class.java
        val settings = Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { _, method, _ ->
            when (method.name) {
                "fetchPlatformV2s" -> platforms
                "fetchPlatformModels" -> models
                "fetchLastSelectedModel" -> last
                "fetchToolCallingMode" -> ToolCallingMode.Auto
                "fetchWebSearchMode" -> WebSearchMode.Off
                "fetchAutomaticStickerRepliesEnabled" -> false
                "fetchToolEnablementOverrides" -> ToolEnablementOverrides(
                    setOf("web_search", "current_datetime", "fetch_url", "mcp_private"),
                    setOf("web_search", "unrelated_tool_fixture")
                )
                else -> error("Unexpected read: ${method.name}")
            }
        } as SettingRepository
        return CloudTurnContextBuilder(settings, { platform ->
            assertEquals(expectedModel, platform.model)
            window
        }, compile)
    }

    @Test
    fun ordinaryTurnUsesLocalOrderAndOnlySelectedInstructions() = runBlocking {
        val result = builder { selected ->
            assertEquals(listOf(skill), selected)
            """
            Boundary: synthetic
              <skill source="one_shot" name="demo" variant="variant" entry="private/path">
            Selected body
              </skill>
              <skill_reference skill="demo" path="private/ref">
            Selected reference
              </skill_reference>
            """.trimIndent()
        }.build(ref, skills = listOf(skill))
        val prompt = result.prompt
        val prefix = listOf(CoreSystemPrompt.CLOUD_TEXT, RichContentPromptBuilder().build(), local.systemPrompt!!, "Boundary: synthetic")
        assertTrue(prompt.startsWith(prefix.joinToString("\n\n") { it.trim() }))
        assertFalse("chatwithchatharness" in prompt)
        assertFalse("按需能力发现工具" in prompt)
        assertFalse("提交记忆提案" in prompt)
        assertTrue("<cwc-memory-observation>" in prompt)
        assertTrue(prompt.indexOf("Selected body") in 0 until prompt.indexOf("Selected reference"))
        assertTrue(prompt.indexOf("Selected reference") < prompt.lastIndexOf("运行时上下文："))
        assertTrue(ZoneId.systemDefault().id in prompt)
        assertTrue(Regex("""，[0-2][0-9]:[0-5][0-9] (?:Z|[+-][0-9]{2}:[0-9]{2})）""").containsMatchIn(prompt))
        assertEquals(JsonPrimitive(0.7f), result["temperature"])
        assertEquals(JsonPrimitive(0.9f), result["topP"])
        assertEquals(JsonPrimitive(false), result["automaticStickerRepliesEnabled"])
        assertEquals("[\"current_datetime\",\"fetch_url\"]", result["enabledToolNames"].toString())
        assertEquals("[\"web_search\"]", result["disabledToolNames"].toString())
        listOf("private-header", "private-provider-token", "private/", "mcp_private", "unrelated_tool_fixture", local.uid, local.name, ref.id, ref.label, ref.baseUrl, ref.upstreamModel)
            .forEach { assertFalse(it in result.toString()) }
    }

    @Test
    fun ambiguousOrStaleLinkDoesNotFallBackToAnotherProfile() = runBlocking {
        val other = local.copy(uid = "another", token = null, name = ref.label, systemPrompt = "other-guidance")
        val context = builder(listOf(local, other))
        for (uid in listOf(null, "deleted")) {
            val result = context.build(ref, uid)
            assertFalse("temperature" in result || "local-guidance" in result.prompt || "other-guidance" in result.prompt)
        }
        assertTrue("other-guidance" in context.build(ref, other.uid).prompt)
        assertFalse("local-guidance" in builder().build(null, local.uid).prompt)
    }

    @Test
    fun matchUsesActualProtocolAddressAndEnabledModelRows() = runBlocking {
        for (profile in listOf(
            local.copy(enabled = false), local.copy(apiUrl = "https://provider.example.com/proxy"),
            local.copy(model = "other"), local.copy(apiProtocol = ApiProtocol.OPENAI_RESPONSES),
            local.copy(apiProtocol = ApiProtocol.ANTHROPIC_MESSAGES)
        )) {
            assertFalse("contextStrategy" in builder(listOf(profile)).build(ref, profile.uid))
        }
        val row = PlatformModelV2(local.uid, ref.upstreamModel, "label")
        assertFalse("contextStrategy" in builder(models = listOf(row.copy(enabled = false))).build(ref))
        assertTrue("local-guidance" in builder(listOf(local.copy(model = "other")), listOf(row)).build(ref).prompt)
    }

    @Test
    fun unlinkedCloudModelUses128kDefaultAndKeepsRichContentInstructions() = runBlocking {
        val result = builder(platforms = emptyList()).build(ref.copy(upstreamModel = "deepseek-v4.1-flash"))
        assertEquals(117_760, result.getValue("inputBudgetTokens").jsonPrimitive.int)
        assertTrue(RichContentPromptBuilder().build() in result.prompt)
    }

    @Test
    fun budgetsFollowResolvedWindowAndStrategyWithoutSubtractingPromptTwice() = runBlocking {
        for (strategy in ContextStrategy.entries) {
            val result = builder(listOf(local.copy(contextStrategy = strategy.name)), window = 1_000_000).build(ref)
            val budget = ContextBudget.of(1_000_000, ProviderContextPolicy.forClientType(ClientType.CUSTOM), strategy.budgetTier)
            val tail = if (strategy.sendsRawWhileCapacityAllows) budget.effectiveInputBudget else budget.recentRawTail
            assertEquals(budget.effectiveInputBudget, result.getValue("inputBudgetTokens").jsonPrimitive.int)
            assertEquals(tail, result.getValue("historyBudgetTokens").jsonPrimitive.int)
        }
        val small = builder(window = 6_000).build(ref)
        assertEquals(4_800, small.getValue("inputBudgetTokens").jsonPrimitive.int)
        assertTrue("local-guidance" in small.prompt && small.prompt.startsWith(CoreSystemPrompt.CLOUD_TEXT.trim()))
        assertFalse(RichContentPromptBuilder().build() in small.prompt)
    }

    @Test
    fun reasoningIsScopedToTheSameModelAndHonorsProviderSamplingRules() = runBlocking {
        val anthropic = ref.copy(protocol = "anthropic", upstreamModel = "claude-sonnet-4")
        val profile = local.copy(apiProtocol = ApiProtocol.ANTHROPIC_MESSAGES, model = anthropic.upstreamModel)
        val last = LastSelectedModel(profile.uid, profile.model, ReasoningMode.HIGH)
        val context = builder(listOf(profile), last = last, expectedModel = profile.model)
        val explicit = context.build(anthropic)
        assertEquals(JsonPrimitive("high"), explicit["reasoningMode"])
        assertFalse("temperature" in explicit || "topP" in explicit)
        assertEquals(JsonPrimitive("off"), context.build(anthropic, reasoningMode = ReasoningMode.OFF)["reasoningMode"])
        val unrelated = builder(listOf(profile), last = last.copy(model = "other"), expectedModel = profile.model)
        assertEquals(JsonPrimitive("auto"), unrelated.build(anthropic)["reasoningMode"])
    }

    @Test
    fun cloudReasoningSelectionIsNotDowngradedByALocalCompatibilityAdapter() = runBlocking {
        val model = ref.copy(upstreamModel = "gpt-5", baseUrl = "https://api.openai.com/v1")
        val profile = local.copy(apiUrl = model.baseUrl, model = model.upstreamModel)
        val context = builder(listOf(profile), expectedModel = profile.model)
        assertEquals(JsonPrimitive("high"), context.build(model, reasoningMode = ReasoningMode.HIGH)["reasoningMode"])
    }

    @Test
    fun unmatchedModelUsesItsOwnProtocolAndFamilyBudget() = runBlocking {
        val result = builder().build(ref.copy(upstreamModel = "deepseek-chat"))
        val budget = ContextBudget.of(128_000, ProviderContextPolicy.forClientType(ClientType.CUSTOM))
        assertEquals(budget.effectiveInputBudget, result.getValue("inputBudgetTokens").jsonPrimitive.int)
        assertEquals(budget.recentRawTail, result.getValue("historyBudgetTokens").jsonPrimitive.int)
        assertFalse("contextStrategy" in result)
    }

    @Test
    fun jsonToolStrategyUsesJsonCompatibleRichContentPrompt() = runBlocking {
        val jsonProfile = local.copy(toolCallStrategy = ToolCallStrategy.JSON)
        val result = builder(listOf(jsonProfile)).build(ref)
        assertTrue(RichContentPromptBuilder().buildJsonAnswerContentPrompt().trim() in result.prompt)
        assertEquals(JsonPrimitive("JSON"), result["toolCallStrategy"])
    }

    @Test
    fun serverTemporalAwarenessOmitsWallClockFromSystemPromptAndAlwaysSendsTimezone() = runBlocking {
        val result = builder().build(ref, serverTemporalAwareness = true)
        val prompt = result.prompt
        assertFalse("运行时上下文：" in prompt)
        assertFalse("当前本地日期：" in prompt)
        assertTrue("<temporal_context>" in prompt)
        assertEquals(JsonPrimitive(ZoneId.systemDefault().id), result["timezone"])
    }

    @Test
    fun copiedCredentialsAndCompilationFailuresNeverProduceARequest() = runBlocking {
        for (content in listOf(local.token!!, "private-header", "Bearer synthetic-token-123456", "bad\u0000text")) {
            val error = runCatching { builder { content }.build(ref, skills = listOf(skill)) }.exceptionOrNull()
            assertTrue(error is IllegalArgumentException && content !in error.toString())
        }
        val error = runCatching { builder { error("Skill no longer installed") }.build(ref, skills = listOf(skill)) }.exceptionOrNull()
        assertTrue(error is IllegalStateException)
    }

    private val JsonObject.prompt: String get() = getValue("systemPrompt").jsonPrimitive.content
}
