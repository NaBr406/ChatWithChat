package cn.nabr.chatwithchat.presentation.ui.chat

import cn.nabr.chatwithchat.data.cloud.CloudModelRef
import cn.nabr.chatwithchat.data.context.ContextTokenCounter
import cn.nabr.chatwithchat.data.cloud.deviceBinding
import cn.nabr.chatwithchat.data.cloud.deviceEndpoint
import cn.nabr.chatwithchat.data.cloud.onDevice
import cn.nabr.chatwithchat.data.cloud.canonicalCloudModelBase
import cn.nabr.chatwithchat.data.context.ContextBudget
import cn.nabr.chatwithchat.data.context.ContextStrategy
import cn.nabr.chatwithchat.data.context.ContextWindowResolver
import cn.nabr.chatwithchat.data.context.ProviderContextPolicy
import cn.nabr.chatwithchat.data.context.resolveContextWindowWithoutPersistence
import cn.nabr.chatwithchat.data.database.entity.PlatformModelV2
import cn.nabr.chatwithchat.data.database.entity.PlatformV2
import cn.nabr.chatwithchat.data.model.ApiProtocol
import cn.nabr.chatwithchat.data.model.ClientType
import cn.nabr.chatwithchat.data.model.ReasoningMode
import cn.nabr.chatwithchat.data.model.ToolCallStrategy
import cn.nabr.chatwithchat.data.model.defaultReasoningMode
import cn.nabr.chatwithchat.data.network.apiPath
import cn.nabr.chatwithchat.data.network.chatUrl
import cn.nabr.chatwithchat.data.network.providerEndpoint
import cn.nabr.chatwithchat.data.prompt.CoreSystemPrompt
import cn.nabr.chatwithchat.data.repository.chatSystemPrompt
import cn.nabr.chatwithchat.data.repository.SettingRepository
import cn.nabr.chatwithchat.data.repository.currentRuntimeContextPrompt
import cn.nabr.chatwithchat.data.repository.mapReasoningMode
import cn.nabr.chatwithchat.data.repository.mergePromptSections
import cn.nabr.chatwithchat.data.textskill.TextSkillInvocationCandidate
import cn.nabr.chatwithchat.data.textskill.TextSkillInvocationCompiler
import cn.nabr.chatwithchat.data.tool.ChatTaskAction
import cn.nabr.chatwithchat.data.tool.ToolCallingMode
import cn.nabr.chatwithchat.data.tool.ToolDefinition
import java.net.URI
import java.time.Clock
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Provider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Ordinary cloud turns only. The caller owns the account/model snapshot and explicit Skill selection. */
class CloudTurnContextBuilder internal constructor(
    private val settingRepository: SettingRepository,
    private val resolveWindow: suspend (PlatformV2) -> Int,
    private val compileSkills: (List<TextSkillInvocationCandidate>) -> String
) {
    @Inject
    constructor(
        settingRepository: SettingRepository,
        windowResolver: ContextWindowResolver,
        compiler: Provider<TextSkillInvocationCompiler>
    ) : this(settingRepository, { windowResolver.resolve(it) }, { checkNotNull(compiler.get().compile(it)).prompt })

    internal suspend fun authorizedEndpoint(ref: CloudModelRef, binding: String?): String? {
        if (!ref.onDevice || binding == null) return null
        return matchingPlatform(ref, binding, settingRepository.fetchPlatformV2s(), settingRepository.fetchPlatformModels())?.deviceEndpoint()
    }

    internal suspend fun build(
        cloudModelRef: CloudModelRef?,
        platformUid: String? = null,
        reasoningMode: ReasoningMode? = null,
        skills: List<TextSkillInvocationCandidate> = emptyList(),
        usePlatformCounter: Boolean = false,
        includeTimezone: Boolean = false,
        serverTemporalAwareness: Boolean = false,
        clock: Clock = Clock.systemDefaultZone()
    ): JsonObject {
        val selected = skills.toList()
        return withContext(Dispatchers.IO) {
            val ref = cloudModelRef?.takeIf { it.valid() }
            val platforms = if (ref != null || selected.isNotEmpty()) settingRepository.fetchPlatformV2s() else emptyList()
            val platform = ref?.let {
                matchingPlatform(it, platformUid, platforms, settingRepository.fetchPlatformModels())
            }
            val strategy = ContextStrategy.fromStorage(platform?.contextStrategy)
            val clientType = platform?.requestClientType ?: when (ref?.protocol) {
                "responses" -> ClientType.OPENAI
                "anthropic" -> ClientType.ANTHROPIC
                "gemini" -> ClientType.GOOGLE
                "openai" -> if (URI(ref.baseUrl).host == "api.openai.com") ClientType.OPENAI else ClientType.CUSTOM
                else -> ClientType.OPENAI
            }
            val window = platform?.let { resolveWindow(it) }
                ?: resolveContextWindowWithoutPersistence(clientType, ref?.upstreamModel.orEmpty()).tokens
            val budget = ContextBudget.of(window, ProviderContextPolicy.forClientType(clientType), strategy.budgetTier)
            val history = if (strategy.sendsRawWhileCapacityAllows) budget.effectiveInputBudget else budget.recentRawTail
            val reasoning = platform?.let {
                val requested = reasoningMode ?: settingRepository.fetchLastSelectedModel()
                    ?.takeIf { it.platformUid == platform.uid && it.model == platform.model }
                    ?.reasoningMode ?: platform.defaultReasoningMode()
                mapReasoningMode(platform, requested)
            }
            val skillPrompt = if (selected.isEmpty()) null else compileSkills(selected).withoutInstallationMetadata()
            listOfNotNull(platform?.systemPrompt, skillPrompt).forEach { checkCloudInstructions(it, platforms) }
            val toolMode = settingRepository.fetchToolCallingMode()
            val searchMode = settingRepository.fetchWebSearchMode()
            val stickers = settingRepository.fetchAutomaticStickerRepliesEnabled()
            val overrides = settingRepository.fetchToolEnablementOverrides()
            val counter = platform?.takeIf { usePlatformCounter }?.let { ContextTokenCounter.forPlatform(it) }
            val jsonToolRichContent = platform?.toolCallStrategy == ToolCallStrategy.JSON &&
                (toolMode != ToolCallingMode.Off || stickers)
            val (prompt, promptCost) = cloudPrompt(
                platform?.systemPrompt,
                skillPrompt,
                budget.effectiveInputBudget,
                counter,
                jsonToolRichContent = jsonToolRichContent,
                includeLegacyRuntimeClock = !serverTemporalAwareness,
                clock = clock
            )
            // Preferences only, never a tool grant. Dynamic MCP names can identify private servers.
            val disabled = overrides.disabledToolNames.intersect(builtInToolNames)
            val enabled = overrides.enabledToolNames.intersect(builtInToolNames) - disabled
            buildJsonObject {
                put("systemPrompt", prompt)
                if (counter != null) put("systemPromptEstimate", promptCost)
                put("inputBudgetTokens", budget.effectiveInputBudget.coerceAtMost(MAX_CLOUD_TOKENS))
                put("historyBudgetTokens", history.coerceAtMost(MAX_CLOUD_TOKENS))
                // A cloud selection has already passed the cloud model's capability check. A
                // local compatibility adapter may otherwise downgrade it to AUTO (e.g. GPT-5).
                put("reasoningMode", (reasoningMode ?: reasoning?.mode ?: ReasoningMode.AUTO).storageValue)
                put("toolCallingMode", toolMode.storageValue)
                put("webSearchMode", searchMode.storageValue)
                put("automaticStickerRepliesEnabled", stickers)
                if (includeTimezone || serverTemporalAwareness) put("timezone", clock.zone.id)
                put("enabledToolNames", JsonArray(enabled.sorted().map(::JsonPrimitive)))
                put("disabledToolNames", JsonArray(disabled.sorted().map(::JsonPrimitive)))
                if (platform != null) {
                    put("contextStrategy", strategy.name)
                    put("toolCallStrategy", platform.toolCallStrategy.name)
                    if (reasoning?.anthropicBudgetTokens == null && reasoning?.openAICompatibleThinkingType == null) {
                        val maxTemperature = if (clientType == ClientType.ANTHROPIC) 1f else 2f
                        platform.temperature?.takeIf { it in 0f..maxTemperature }?.let { put("temperature", it) }
                        platform.topP?.takeIf { it in 0f..1f }?.let { put("topP", it) }
                    }
                }
            }
        }
    }
}

private const val MAX_CLOUD_TOKENS = 16_000_000
private const val MAX_PROMPT_BYTES = 384 * 1024

private fun cloudPrompt(
    platformPrompt: String?,
    skillPrompt: String?,
    inputBudget: Int,
    counter: ContextTokenCounter?,
    jsonToolRichContent: Boolean = false,
    includeLegacyRuntimeClock: Boolean = true,
    clock: Clock = Clock.systemDefaultZone()
): Pair<String, Int> {
    val instructions = mergePromptSections(platformPrompt, skillPrompt)
    // When the server supports temporalAwareness v1, omit minute-varying clock text from the
    // system prompt so the ~11k prefix stays prompt-cache-stable and the server injects temporal
    // context once at the end of the request.
    val runtime = if (includeLegacyRuntimeClock) currentRuntimeContextPrompt(clock.instant(), clock.zone) else null
    val full = checkNotNull(
        chatSystemPrompt(
            instructions,
            runtime,
            null,
            null,
            corePrompt = CoreSystemPrompt.CLOUD_TEXT,
            jsonToolRichContent = jsonToolRichContent
        )
    )
    // fitHistory charges the system prompt before examining history. For small windows, omit only
    // the optional OpenUI contract rather than raising the limit or truncating user instructions.
    val bytes = full.encodeToByteArray().size
    fun cost(value: String, size: Int) = (counter?.estimateText(value) ?: ((size + 2) / 3)).coerceAtLeast((size + 5) / 6) + 4
    val estimate = cost(full, bytes)
    if (bytes <= MAX_PROMPT_BYTES && estimate < inputBudget) return full to estimate
    val plain = checkNotNull(
        chatSystemPrompt(
            instructions,
            runtime,
            null,
            null,
            includeRichContentPrompt = false,
            corePrompt = CoreSystemPrompt.CLOUD_TEXT
        )
    )
    require(plain.encodeToByteArray().size <= MAX_PROMPT_BYTES) { "Cloud instructions exceed the request limit." }
    return plain to cost(plain, plain.encodeToByteArray().size)
}

private val builtInToolNames by lazy {
    ToolDefinition.BuiltIns.map { it.name }.toSet() + ToolDefinition.DiscoverTools.name +
        ChatTaskAction.entries.map { it.toolName } + "read_device_document"
}

private fun matchingPlatform(
    ref: CloudModelRef,
    platformUid: String?,
    platforms: List<PlatformV2>,
    models: List<PlatformModelV2>
): PlatformV2? {
    val byPlatform = models.groupBy { it.platformUid }
    // An explicit link narrows the search, even if it is stale. Never guess by label or default model.
    return platforms.singleOrNull { platform ->
        if (!platform.enabled) return@singleOrNull false
        if (ref.onDevice) {
            if (platformUid == null || platform.deviceBinding() != platformUid) return@singleOrNull false
        } else if (platformUid != null && platform.uid != platformUid) return@singleOrNull false
        val configured = byPlatform[platform.uid].orEmpty()
        val hasModel = if (configured.isEmpty()) {
            platform.model.trim() == ref.upstreamModel
        } else {
            configured.any { it.enabled && it.modelId.trim() == ref.upstreamModel }
        }
        hasModel && (ref.onDevice || platform.matchesCloudEndpoint(ref))
    }?.copy(model = ref.upstreamModel)
}

// Compare actual routes, as in prepareCloudModel, without making a credential or upload eligibility
// a tie-breaker. For example, a second local profile without a key still makes a match ambiguous.
private fun PlatformV2.matchesCloudEndpoint(ref: CloudModelRef): Boolean {
    val endpoint = providerEndpoint()
    val (protocol, path, suffix) = when (resolvedApiProtocol) {
        ApiProtocol.OPENAI_CHAT_COMPLETIONS -> Triple("openai", endpoint.apiPath("chat/completions"), "/chat/completions")
        ApiProtocol.ANTHROPIC_MESSAGES -> Triple("anthropic", "v1/messages", "/messages")
        ApiProtocol.GOOGLE_GENERATIVE_AI -> {
            val method = "/models/${ref.upstreamModel}:streamGenerateContent"
            Triple("gemini", "v1beta$method", method)
        }
        ApiProtocol.OPENAI_RESPONSES -> Triple("responses", "v1/responses", "/responses")
    }
    val route = endpoint.chatUrl(path)
    if (ref.isFullApiUrl) return isFullApiUrl && ref.protocol == protocol && route == ref.baseUrl
    return ref.protocol == protocol && route.endsWith(suffix) &&
        canonicalCloudModelBase(route.removeSuffix(suffix)) == ref.baseUrl
}

// Keep the compiler's safety boundary, selected bodies and validated direct references. Package
// paths and variant identifiers in the local wrapper are not needed by the remote model.
private val skillEntry = Regex("""(?m)^(  <skill source="[^"]*" name="[^"]*") variant="[^"]*" entry="[^"]*">""")
private val skillReference = Regex("""(?m)^(  <skill_reference skill="[^"]*") path="[^"]*">""")

private fun String.withoutInstallationMetadata(): String = replace(skillEntry, "$1>").replace(skillReference, "$1>")

private val embeddedCredential = Regex("""(?i)\b(?:bearer\s+[\w.+/=-]{12,}|sk-[\w-]{16,}|(?:api[_-]?key|password|token|secret)\s*[:=]\s*[\w.+/=-]{12,})""")
private val sensitiveHeader = Regex("(?i)key|auth|cookie|secret|token|password")

private fun checkCloudInstructions(text: String, platforms: List<PlatformV2>) {
    // A platform prompt or selected Skill can itself contain a copied provider secret. Do not log it,
    // or silently change the user's instructions and submit the altered request.
    require('\u0000' !in text && Charsets.UTF_8.newEncoder().canEncode(text) &&
        !embeddedCredential.containsMatchIn(text) && platforms.none { platform ->
            val token = platform.token?.trim().orEmpty()
            (token.isNotEmpty() && text.contains(token)) || platform.customHeaders.lineSequence().any { line ->
                val value = line.substringAfter(':', "").trim()
                val sensitive = sensitiveHeader.containsMatchIn(line.substringBefore(':'))
                value.isNotEmpty() && (sensitive || value.length >= 16) && text.contains(value)
            }
        }
    ) { "Cloud instructions contain restricted content." }
}
