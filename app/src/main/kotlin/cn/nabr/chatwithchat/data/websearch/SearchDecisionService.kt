package cn.nabr.chatwithchat.data.websearch

import cn.nabr.chatwithchat.data.database.entity.PlatformV2
import cn.nabr.chatwithchat.data.dto.ProviderUsage
import cn.nabr.chatwithchat.data.dto.anthropic.common.MessageRole as AnthropicRole
import cn.nabr.chatwithchat.data.dto.anthropic.common.TextContent as AnthropicTextContent
import cn.nabr.chatwithchat.data.dto.anthropic.request.InputMessage
import cn.nabr.chatwithchat.data.dto.anthropic.request.MessageRequest
import cn.nabr.chatwithchat.data.dto.anthropic.response.ContentDeltaResponseChunk
import cn.nabr.chatwithchat.data.dto.anthropic.response.ErrorResponseChunk as AnthropicErrorResponseChunk
import cn.nabr.chatwithchat.data.dto.anthropic.response.MessageDeltaResponseChunk
import cn.nabr.chatwithchat.data.dto.anthropic.response.MessageStartResponseChunk
import cn.nabr.chatwithchat.data.dto.google.common.Content
import cn.nabr.chatwithchat.data.dto.google.common.Part
import cn.nabr.chatwithchat.data.dto.google.common.Role as GoogleRole
import cn.nabr.chatwithchat.data.dto.google.request.GenerateContentRequest
import cn.nabr.chatwithchat.data.dto.google.request.GenerationConfig
import cn.nabr.chatwithchat.data.dto.groq.request.GroqChatCompletionRequest
import cn.nabr.chatwithchat.data.dto.openai.common.Role as OpenAIRole
import cn.nabr.chatwithchat.data.dto.openai.common.TextContent as OpenAITextContent
import cn.nabr.chatwithchat.data.dto.openai.request.ChatCompletionRequest
import cn.nabr.chatwithchat.data.dto.openai.request.ChatCompletionStreamOptions
import cn.nabr.chatwithchat.data.dto.openai.request.ChatCompletionThinkingConfig
import cn.nabr.chatwithchat.data.dto.openai.request.ChatMessage
import cn.nabr.chatwithchat.data.dto.openai.request.ResponseInputContent
import cn.nabr.chatwithchat.data.dto.openai.request.ResponseInputMessage
import cn.nabr.chatwithchat.data.dto.openai.request.ResponsesRequest
import cn.nabr.chatwithchat.data.dto.openai.response.OutputTextDeltaEvent
import cn.nabr.chatwithchat.data.dto.openai.response.ResponseCompletedEvent
import cn.nabr.chatwithchat.data.dto.openai.response.ResponseErrorEvent
import cn.nabr.chatwithchat.data.dto.openai.response.ResponseFailedEvent
import cn.nabr.chatwithchat.data.model.ClientType
import cn.nabr.chatwithchat.data.model.usesOfficialDeepSeekApi
import cn.nabr.chatwithchat.data.network.AnthropicAPI
import cn.nabr.chatwithchat.data.network.GoogleAPI
import cn.nabr.chatwithchat.data.network.GroqAPI
import cn.nabr.chatwithchat.data.network.OpenAIAPI
import cn.nabr.chatwithchat.data.network.providerEndpoint
import cn.nabr.chatwithchat.data.token.TokenUsageEstimator
import cn.nabr.chatwithchat.data.token.TokenUsageRecord
import kotlinx.coroutines.flow.collect

data class SearchDecisionModelResponse(
    val content: String,
    val usage: ProviderUsage? = null
)

data class SearchDecisionOutcome(
    val decision: SearchDecision,
    val usage: TokenUsageRecord?,
    val wasRequested: Boolean,
    val requestPrompt: String?
)

class SearchDecisionService(
    private val modelClient: SearchDecisionModelClient,
    private val promptBuilder: SearchDecisionPromptBuilder = SearchDecisionPromptBuilder()
) {
    suspend fun decide(
        platform: PlatformV2,
        latestUserMessage: String,
        recentContext: String?,
        runtimeContext: String? = null
    ): SearchDecision = decideWithUsage(platform, latestUserMessage, recentContext, runtimeContext).decision

    suspend fun decideWithUsage(
        platform: PlatformV2,
        latestUserMessage: String,
        recentContext: String?,
        runtimeContext: String? = null
    ): SearchDecisionOutcome {
        val normalizedMessage = latestUserMessage.trim()
        if (normalizedMessage.isBlank()) {
            return SearchDecisionOutcome(
                decision = SearchDecision.NoSearch,
                usage = null,
                wasRequested = false,
                requestPrompt = null
            )
        }

        val prompt = promptBuilder.build(
            latestUserMessage = normalizedMessage,
            recentContext = recentContext,
            runtimeContext = runtimeContext
        )
        val response = modelClient.requestDecision(platform, prompt).getOrNull()
            ?: return SearchDecisionOutcome(
                decision = SearchDecision.NoSearch,
                usage = null,
                wasRequested = true,
                requestPrompt = prompt
            )
        val decision = SearchDecisionParser.parse(response.content)
        val usage = response.usage?.toTokenUsageRecord(platform, SEARCH_DECISION_USAGE_LABEL)
            ?: TokenUsageEstimator.estimateRequestUsage(
                requestText = prompt,
                outputText = response.content,
                platform = platform,
                label = SEARCH_DECISION_USAGE_LABEL
            )
        return SearchDecisionOutcome(
            decision = decision,
            usage = usage,
            wasRequested = true,
            requestPrompt = prompt
        )
    }

    private companion object {
        const val SEARCH_DECISION_USAGE_LABEL = "搜索决策"
    }
}

fun interface SearchDecisionModelClient {
    suspend fun requestDecision(platform: PlatformV2, prompt: String): Result<SearchDecisionModelResponse>
}

class ProviderSearchDecisionModelClient(
    private val openAIAPI: OpenAIAPI,
    private val groqAPI: GroqAPI,
    private val anthropicAPI: AnthropicAPI,
    private val googleAPI: GoogleAPI
) : SearchDecisionModelClient {

    override suspend fun requestDecision(
        platform: PlatformV2,
        prompt: String
    ): Result<SearchDecisionModelResponse> = runCatching {
        when (platform.requestClientType) {
            ClientType.OPENAI -> requestOpenAIResponsesDecision(platform, prompt)
            ClientType.GROQ -> requestGroqDecision(platform, prompt)
            ClientType.OLLAMA,
            ClientType.OPENROUTER,
            ClientType.CUSTOM,
            ClientType.GLM -> requestOpenAICompatibleDecision(platform, prompt)
            ClientType.ANTHROPIC -> requestAnthropicDecision(platform, prompt)
            ClientType.GOOGLE -> requestGoogleDecision(platform, prompt)
        }
    }

    private suspend fun requestOpenAIResponsesDecision(platform: PlatformV2, prompt: String): SearchDecisionModelResponse {
        val output = StringBuilder()
        var usage: ProviderUsage? = null
        openAIAPI.streamResponses(
            request = ResponsesRequest(
                model = platform.model,
                input = listOf(
                    ResponseInputMessage(
                        role = "user",
                        content = ResponseInputContent.text(prompt)
                    )
                ),
                stream = true,
                instructions = DECISION_SYSTEM_PROMPT,
                maxOutputTokens = DECISION_MAX_OUTPUT_TOKENS
            ),
            timeoutSeconds = platform.timeout,
            endpoint = platform.providerEndpoint()
        ).collect { event ->
            when (event) {
                is OutputTextDeltaEvent -> output.append(event.delta)
                is ResponseCompletedEvent -> usage = event.response.usage ?: usage
                is ResponseFailedEvent -> throw IllegalStateException(event.response.error?.message ?: "search_decision_failed")
                is ResponseErrorEvent -> throw IllegalStateException(event.message)
                else -> Unit
            }
        }
        return SearchDecisionModelResponse(output.toString(), usage)
    }

    private suspend fun requestOpenAICompatibleDecision(platform: PlatformV2, prompt: String): SearchDecisionModelResponse {
        val output = StringBuilder()
        var usage: ProviderUsage? = null
        openAIAPI.streamChatCompletion(
            request = createOpenAICompatibleSearchDecisionRequest(platform, prompt),
            timeoutSeconds = platform.timeout,
            endpoint = platform.providerEndpoint()
        ).collect { chunk ->
            chunk.error?.let { error -> throw IllegalStateException(error.message) }
            chunk.choices?.firstOrNull()?.delta?.content?.let { output.append(it) }
            usage = chunk.usage ?: usage
        }
        return SearchDecisionModelResponse(output.toString(), usage)
    }

    private suspend fun requestGroqDecision(platform: PlatformV2, prompt: String): SearchDecisionModelResponse {
        val output = StringBuilder()
        var usage: ProviderUsage? = null
        groqAPI.streamChatCompletion(
            request = GroqChatCompletionRequest(
                model = platform.model,
                messages = decisionChatMessages(prompt),
                stream = true,
                temperature = 0f,
                topP = 1f,
                maxCompletionTokens = DECISION_MAX_OUTPUT_TOKENS
            ),
            timeoutSeconds = platform.timeout,
            endpoint = platform.providerEndpoint()
        ).collect { chunk ->
            chunk.error?.let { error -> throw IllegalStateException(error.message) }
            val choice = chunk.choices?.firstOrNull()
            choice?.delta?.content?.let { output.append(it) }
            choice?.message?.content?.let { output.append(it) }
            usage = chunk.usage ?: chunk.xGroq?.usage ?: usage
        }
        return SearchDecisionModelResponse(output.toString(), usage)
    }

    private suspend fun requestAnthropicDecision(platform: PlatformV2, prompt: String): SearchDecisionModelResponse {
        val output = StringBuilder()
        var inputTokens: Int? = null
        var outputTokens: Int? = null
        anthropicAPI.streamChatMessage(
            messageRequest = MessageRequest(
                model = platform.model,
                messages = listOf(
                    InputMessage(
                        role = AnthropicRole.USER,
                        content = listOf(AnthropicTextContent(prompt))
                    )
                ),
                maxTokens = DECISION_MAX_OUTPUT_TOKENS,
                stream = true,
                systemPrompt = DECISION_SYSTEM_PROMPT,
                temperature = 0f,
                topP = 1f
            ),
            timeoutSeconds = platform.timeout,
            endpoint = platform.providerEndpoint()
        ).collect { chunk ->
            when (chunk) {
                is ContentDeltaResponseChunk -> chunk.delta.text?.let { output.append(it) }
                is MessageStartResponseChunk -> {
                    inputTokens = chunk.message.usage.let { usage ->
                        usage.inputTokens +
                            (usage.cacheCreationInputTokens ?: 0) +
                            (usage.cacheReadInputTokens ?: 0)
                    }
                    outputTokens = chunk.message.usage.outputTokens
                }
                is MessageDeltaResponseChunk -> outputTokens = chunk.usage.outputTokens
                is AnthropicErrorResponseChunk -> throw IllegalStateException(chunk.error.message)
                else -> Unit
            }
        }
        return SearchDecisionModelResponse(
            content = output.toString(),
            usage = if (inputTokens != null || outputTokens != null) {
                ProviderUsage(inputTokens = inputTokens ?: 0, outputTokens = outputTokens ?: 0)
            } else {
                null
            }
        )
    }

    private suspend fun requestGoogleDecision(platform: PlatformV2, prompt: String): SearchDecisionModelResponse {
        val output = StringBuilder()
        var usage: ProviderUsage? = null
        googleAPI.streamGenerateContent(
            request = GenerateContentRequest(
                contents = listOf(
                    Content(
                        role = GoogleRole.USER,
                        parts = listOf(Part.text(prompt))
                    )
                ),
                generationConfig = GenerationConfig(
                    temperature = 0f,
                    topP = 1f,
                    maxOutputTokens = DECISION_MAX_OUTPUT_TOKENS
                ),
                systemInstruction = Content(parts = listOf(Part.text(DECISION_SYSTEM_PROMPT)))
            ),
            model = platform.model,
            timeoutSeconds = platform.timeout,
            endpoint = platform.providerEndpoint()
        ).collect { response ->
            response.error?.let { error -> throw IllegalStateException(error.message) }
            response.usageMetadata?.let { metadata ->
                usage = ProviderUsage(
                    promptTokens = metadata.promptTokenCount,
                    completionTokens = (metadata.candidatesTokenCount ?: 0) + (metadata.thoughtsTokenCount ?: 0),
                    totalTokens = metadata.totalTokenCount,
                    cachedContentTokenCount = metadata.cachedContentTokenCount,
                    thoughtsTokenCount = metadata.thoughtsTokenCount
                )
            }
            response.candidates?.firstOrNull()?.content?.parts?.forEach { part ->
                if (part.thought != true) {
                    part.text?.let { output.append(it) }
                }
            }
        }
        return SearchDecisionModelResponse(output.toString(), usage)
    }
}

internal fun createOpenAICompatibleSearchDecisionRequest(
    platform: PlatformV2,
    prompt: String
): ChatCompletionRequest {
    val thinking = ChatCompletionThinkingConfig(type = "disabled")
        .takeIf { platform.usesOfficialDeepSeekApi() }
    return ChatCompletionRequest(
        model = platform.model,
        messages = decisionChatMessages(prompt),
        stream = true,
        temperature = 0f.takeIf { thinking == null },
        topP = 1f.takeIf { thinking == null },
        maxTokens = DECISION_MAX_OUTPUT_TOKENS,
        thinking = thinking,
        streamOptions = searchDecisionStreamOptionsFor(platform.requestClientType)
    )
}

internal fun searchDecisionStreamOptionsFor(clientType: ClientType): ChatCompletionStreamOptions? =
    ChatCompletionStreamOptions().takeIf { clientType == ClientType.OPENROUTER }

private fun decisionChatMessages(prompt: String): List<ChatMessage> = listOf(
    ChatMessage(
        role = OpenAIRole.SYSTEM,
        content = listOf(OpenAITextContent(DECISION_SYSTEM_PROMPT))
    ),
    ChatMessage(
        role = OpenAIRole.USER,
        content = listOf(OpenAITextContent(prompt))
    )
)

private const val DECISION_MAX_OUTPUT_TOKENS = 400
private const val DECISION_SYSTEM_PROMPT =
    "你是网页搜索规划器。判断是否需要搜索，并输出优化后的搜索 query。只返回要求的 JSON object，不要输出 Markdown，也不要翻译 JSON key。"
