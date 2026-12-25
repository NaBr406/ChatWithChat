package cn.nabr.chatwithchat.data.repository

import android.content.Context
import androidx.room.withTransaction
import cn.nabr.chatwithchat.data.attachment.DocumentPromptComposer
import cn.nabr.chatwithchat.data.attachment.DocumentTextExtractor
import cn.nabr.chatwithchat.data.context.ContextBudget
import cn.nabr.chatwithchat.data.context.ContextAssemblyRequest
import cn.nabr.chatwithchat.data.context.ContextBuildResult
import cn.nabr.chatwithchat.data.cloud.AccountSyncLocalRecorder
import cn.nabr.chatwithchat.data.context.ContextBuilder
import cn.nabr.chatwithchat.data.context.ContextCheckpointRepository
import cn.nabr.chatwithchat.data.context.ContextFoldScheduler
import cn.nabr.chatwithchat.data.context.ContextTokenCounter
import cn.nabr.chatwithchat.data.context.ContextWindowResolver
import cn.nabr.chatwithchat.data.context.ContextStrategy
import cn.nabr.chatwithchat.data.context.ConversationContext
import cn.nabr.chatwithchat.data.context.ConversationTurn
import cn.nabr.chatwithchat.data.context.NativeCompactionExchange
import cn.nabr.chatwithchat.data.context.OpenAINativeCompactionService
import cn.nabr.chatwithchat.data.context.ProviderContextPolicy
import cn.nabr.chatwithchat.data.context.resolveContextWindowWithoutPersistence
import cn.nabr.chatwithchat.data.context.semanticAssistantContent
import cn.nabr.chatwithchat.data.database.ChatDatabaseV2
import cn.nabr.chatwithchat.data.database.dao.ChatPlatformModelV2Dao
import cn.nabr.chatwithchat.data.database.dao.ChatRoomDao
import cn.nabr.chatwithchat.data.database.dao.ChatRoomV2Dao
import cn.nabr.chatwithchat.data.database.dao.MessageDao
import cn.nabr.chatwithchat.data.database.dao.MessageV2Dao
import cn.nabr.chatwithchat.data.database.dao.TextSkillDao
import cn.nabr.chatwithchat.data.database.entity.ChatPlatformModelV2
import cn.nabr.chatwithchat.data.database.entity.ChatRoom
import cn.nabr.chatwithchat.data.database.entity.ChatRoomV2
import cn.nabr.chatwithchat.data.database.entity.Message
import cn.nabr.chatwithchat.data.database.entity.MessageSourceMetadata
import cn.nabr.chatwithchat.data.database.entity.MessageTextSkillInvocation
import cn.nabr.chatwithchat.data.database.entity.MessageV2
import cn.nabr.chatwithchat.data.database.entity.PlatformV2
import cn.nabr.chatwithchat.data.database.entity.SessionTextSkillBinding
import cn.nabr.chatwithchat.data.database.entity.effectiveContent
import cn.nabr.chatwithchat.data.database.entity.effectiveStickerRefs
import cn.nabr.chatwithchat.data.database.entity.effectiveTokenUsage
import cn.nabr.chatwithchat.data.database.entity.safeDedupeKey
import cn.nabr.chatwithchat.data.debug.PromptTraceStage
import cn.nabr.chatwithchat.data.debug.PromptTraceStore
import cn.nabr.chatwithchat.data.dto.ApiState
import cn.nabr.chatwithchat.data.dto.ProviderUsage
import cn.nabr.chatwithchat.data.dto.anthropic.common.ImageContent as AnthropicImageContent
import cn.nabr.chatwithchat.data.dto.anthropic.common.ImageSource
import cn.nabr.chatwithchat.data.dto.anthropic.common.MediaType
import cn.nabr.chatwithchat.data.dto.anthropic.common.MessageContent as AnthropicMessageContent
import cn.nabr.chatwithchat.data.dto.anthropic.common.MessageRole
import cn.nabr.chatwithchat.data.dto.anthropic.common.TextContent as AnthropicTextContent
import cn.nabr.chatwithchat.data.dto.anthropic.request.AnthropicTool
import cn.nabr.chatwithchat.data.dto.anthropic.request.AnthropicToolChoice
import cn.nabr.chatwithchat.data.dto.anthropic.request.InputMessage
import cn.nabr.chatwithchat.data.dto.anthropic.request.MessageRequest
import cn.nabr.chatwithchat.data.dto.anthropic.request.ThinkingConfig
import cn.nabr.chatwithchat.data.dto.anthropic.response.ContentBlockType
import cn.nabr.chatwithchat.data.dto.anthropic.response.ContentDeltaResponseChunk
import cn.nabr.chatwithchat.data.dto.anthropic.response.ContentStartResponseChunk
import cn.nabr.chatwithchat.data.dto.anthropic.response.ErrorResponseChunk
import cn.nabr.chatwithchat.data.dto.anthropic.response.MessageDeltaResponseChunk
import cn.nabr.chatwithchat.data.dto.anthropic.response.MessageResponseChunk
import cn.nabr.chatwithchat.data.dto.anthropic.response.MessageStartResponseChunk
import cn.nabr.chatwithchat.data.dto.anthropic.response.StopReason
import cn.nabr.chatwithchat.data.dto.google.common.Content
import cn.nabr.chatwithchat.data.dto.google.common.Part
import cn.nabr.chatwithchat.data.dto.google.common.Role as GoogleRole
import cn.nabr.chatwithchat.data.dto.google.request.GenerateContentRequest
import cn.nabr.chatwithchat.data.dto.google.request.GenerationConfig
import cn.nabr.chatwithchat.data.dto.google.request.GoogleTool
import cn.nabr.chatwithchat.data.dto.google.request.GoogleToolConfig
import cn.nabr.chatwithchat.data.dto.google.response.GenerateContentResponse
import cn.nabr.chatwithchat.data.dto.groq.request.GroqChatCompletionRequest
import cn.nabr.chatwithchat.data.dto.openai.common.ImageContent as OpenAIImageContent
import cn.nabr.chatwithchat.data.dto.openai.common.ImageUrl
import cn.nabr.chatwithchat.data.dto.openai.common.MessageContent as OpenAIMessageContent
import cn.nabr.chatwithchat.data.dto.openai.common.Role as OpenAIRole
import cn.nabr.chatwithchat.data.dto.openai.common.TextContent as OpenAITextContent
import cn.nabr.chatwithchat.data.dto.openai.request.ChatCompletionRequest
import cn.nabr.chatwithchat.data.dto.openai.request.ChatCompletionStreamOptions
import cn.nabr.chatwithchat.data.dto.openai.request.ChatCompletionThinkingConfig
import cn.nabr.chatwithchat.data.dto.openai.request.ChatCompletionTool
import cn.nabr.chatwithchat.data.dto.openai.request.ChatCompletionToolChoice
import cn.nabr.chatwithchat.data.dto.openai.request.ChatMessage
import cn.nabr.chatwithchat.data.dto.openai.request.ReasoningConfig
import cn.nabr.chatwithchat.data.dto.openai.request.ResponseContentPart
import cn.nabr.chatwithchat.data.dto.openai.request.ResponseContextManagement
import cn.nabr.chatwithchat.data.dto.openai.request.ResponseInputContent
import cn.nabr.chatwithchat.data.dto.openai.request.ResponseInputItem
import cn.nabr.chatwithchat.data.dto.openai.request.ResponseInputMessage
import cn.nabr.chatwithchat.data.dto.openai.request.ResponseTool
import cn.nabr.chatwithchat.data.dto.openai.request.ResponseToolChoice
import cn.nabr.chatwithchat.data.dto.openai.request.ResponsesRequest
import cn.nabr.chatwithchat.data.dto.openai.response.ChatCompletionChunk
import cn.nabr.chatwithchat.data.dto.openai.response.FunctionCallArgumentsDeltaEvent
import cn.nabr.chatwithchat.data.dto.openai.response.FunctionCallArgumentsDoneEvent
import cn.nabr.chatwithchat.data.dto.openai.response.OutputItemDoneEvent
import cn.nabr.chatwithchat.data.dto.openai.response.OutputTextDeltaEvent
import cn.nabr.chatwithchat.data.dto.openai.response.OutputTextDoneEvent
import cn.nabr.chatwithchat.data.dto.openai.response.ReasoningSummaryTextDeltaEvent
import cn.nabr.chatwithchat.data.dto.openai.response.ReasoningTextDeltaEvent
import cn.nabr.chatwithchat.data.dto.openai.response.ResponseCompletedEvent
import cn.nabr.chatwithchat.data.dto.openai.response.ResponseErrorEvent
import cn.nabr.chatwithchat.data.dto.openai.response.ResponseFailedEvent
import cn.nabr.chatwithchat.data.dto.openai.response.ResponseIncompleteEvent
import cn.nabr.chatwithchat.data.dto.openai.response.ResponseInProgressEvent
import cn.nabr.chatwithchat.data.dto.openai.response.ResponsesStreamEvent
import cn.nabr.chatwithchat.data.history.ChatHistoryIndexCoordinator
import cn.nabr.chatwithchat.data.memory.MemoryTurnBatchScheduler
import cn.nabr.chatwithchat.data.memory.containsInternalMemoryMetadata
import cn.nabr.chatwithchat.data.model.ApiType
import cn.nabr.chatwithchat.data.model.ChatAttachment
import cn.nabr.chatwithchat.data.model.ChatPlatformConfig
import cn.nabr.chatwithchat.data.model.ClientType
import cn.nabr.chatwithchat.data.model.ReasoningMode
import cn.nabr.chatwithchat.data.model.ToolCallStrategy
import cn.nabr.chatwithchat.data.model.defaultReasoningMode
import cn.nabr.chatwithchat.data.model.isGptOssModel
import cn.nabr.chatwithchat.data.network.AnthropicAPI
import cn.nabr.chatwithchat.data.network.GoogleAPI
import cn.nabr.chatwithchat.data.network.GroqAPI
import cn.nabr.chatwithchat.data.network.NetworkClient
import cn.nabr.chatwithchat.data.network.OpenAIAPI
import cn.nabr.chatwithchat.data.network.isChatNetworkFailure
import cn.nabr.chatwithchat.data.network.providerEndpoint
import cn.nabr.chatwithchat.data.prompt.CoreSystemPrompt
import cn.nabr.chatwithchat.data.richcontent.RichContentPromptBuilder
import cn.nabr.chatwithchat.data.sticker.StickerPresentationArtifact
import cn.nabr.chatwithchat.data.sticker.toMessageStickerRef
import cn.nabr.chatwithchat.data.temporal.TemporalAwareness
import cn.nabr.chatwithchat.data.temporal.TemporalConversationPlan
import cn.nabr.chatwithchat.data.textskill.ChatRequestContext
import cn.nabr.chatwithchat.data.textskill.TextSkillInvocationSnapshot
import cn.nabr.chatwithchat.data.token.TokenCacheStatus
import cn.nabr.chatwithchat.data.token.TokenUsageEstimator
import cn.nabr.chatwithchat.data.token.TokenUsageRecord
import cn.nabr.chatwithchat.data.tool.ChatTaskAction
import cn.nabr.chatwithchat.data.tool.JsonFinalAnswerStreamDecoder
import cn.nabr.chatwithchat.data.tool.JsonToolModelOutput
import cn.nabr.chatwithchat.data.tool.STICKER_TOOL_NAMES
import cn.nabr.chatwithchat.data.tool.ToolAdvertisementSizer
import cn.nabr.chatwithchat.data.tool.ToolArgumentStreamLimiter
import cn.nabr.chatwithchat.data.tool.ToolCall
import cn.nabr.chatwithchat.data.tool.ToolCallingMode
import cn.nabr.chatwithchat.data.tool.ToolDefinition
import cn.nabr.chatwithchat.data.tool.ToolEnablementGroup
import cn.nabr.chatwithchat.data.tool.ToolEnablementOverrides
import cn.nabr.chatwithchat.data.tool.ToolEnablementResolver
import cn.nabr.chatwithchat.data.tool.ToolLoopConfig
import cn.nabr.chatwithchat.data.tool.ToolLoopOrchestrator
import cn.nabr.chatwithchat.data.tool.ToolLoopResult
import cn.nabr.chatwithchat.data.tool.ToolResult
import cn.nabr.chatwithchat.data.tool.ToolResultVisualAttachment
import cn.nabr.chatwithchat.data.tool.ToolRoundReasoningPolicy
import cn.nabr.chatwithchat.data.tool.ToolRoundStateMachine
import cn.nabr.chatwithchat.data.tool.appendToolProtocolFragment
import cn.nabr.chatwithchat.data.tool.chatTaskIntentTags
import cn.nabr.chatwithchat.data.tool.hasSuccessfulToolDiscovery
import cn.nabr.chatwithchat.data.tool.maxToolProtocolResponseChars
import cn.nabr.chatwithchat.data.tool.provider.AnthropicNativeToolAdapter
import cn.nabr.chatwithchat.data.tool.provider.AnthropicToolAdapter
import cn.nabr.chatwithchat.data.tool.provider.GoogleNativeToolAdapter
import cn.nabr.chatwithchat.data.tool.provider.GoogleToolAdapter
import cn.nabr.chatwithchat.data.tool.provider.OpenAIChatCompletionsToolAdapter
import cn.nabr.chatwithchat.data.tool.provider.OpenAICompatibleJsonToolAdapter
import cn.nabr.chatwithchat.data.tool.provider.OpenAIResponsesToolAdapter
import cn.nabr.chatwithchat.data.tool.provider.ToolCallingAdapter
import cn.nabr.chatwithchat.data.tool.stickerContinuationInstruction
import cn.nabr.chatwithchat.data.tool.stickerFinalAnswerInstruction
import cn.nabr.chatwithchat.data.tool.stickerToolUsageRules
import cn.nabr.chatwithchat.data.tool.supersedesWebSearchShortcut
import cn.nabr.chatwithchat.data.tool.toolLimitErrorCodeOrNull
import cn.nabr.chatwithchat.data.tool.toolProtocolJson
import cn.nabr.chatwithchat.data.tool.toolSelectionPriorityRules
import cn.nabr.chatwithchat.data.usage.UsageCategory
import cn.nabr.chatwithchat.data.usage.UsageLedgerRecorder
import cn.nabr.chatwithchat.data.usage.UsageStatus
import cn.nabr.chatwithchat.data.visual.VisualAssetGarbageCollector
import cn.nabr.chatwithchat.data.visual.VisualAssetRepository
import cn.nabr.chatwithchat.data.websearch.SearchDecision
import cn.nabr.chatwithchat.data.websearch.SearchDecisionService
import cn.nabr.chatwithchat.data.websearch.WebSearchMode
import cn.nabr.chatwithchat.di.ApplicationScope
import cn.nabr.chatwithchat.util.AttachmentNaming
import cn.nabr.chatwithchat.util.AttachmentPayloadCache
import cn.nabr.chatwithchat.util.FileUtils
import cn.nabr.chatwithchat.util.isAssistantErrorMessage
import cn.nabr.chatwithchat.util.stripAssistantErrorNote
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.IOException
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

class ChatRepositoryImpl @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val chatRoomDao: ChatRoomDao,
    private val messageDao: MessageDao,
    private val chatRoomV2Dao: ChatRoomV2Dao,
    private val messageV2Dao: MessageV2Dao,
    private val chatPlatformModelV2Dao: ChatPlatformModelV2Dao,
    private val settingRepository: SettingRepository,
    private val openAIAPI: OpenAIAPI,
    private val groqAPI: GroqAPI,
    private val anthropicAPI: AnthropicAPI,
    private val googleAPI: GoogleAPI,
    private val attachmentUploadCoordinator: AttachmentUploadCoordinator,
    private val contextBuilder: ContextBuilder,
    private val toolLoopOrchestrator: ToolLoopOrchestrator,
    private val toolEnablementResolver: ToolEnablementResolver = ToolEnablementResolver(),
    private val searchDecisionService: SearchDecisionService? = null,
    private val openAIResponsesToolAdapter: OpenAIResponsesToolAdapter = OpenAIResponsesToolAdapter(),
    private val openAIChatCompletionsToolAdapter: OpenAIChatCompletionsToolAdapter = OpenAIChatCompletionsToolAdapter(),
    private val anthropicNativeToolAdapter: AnthropicNativeToolAdapter = AnthropicNativeToolAdapter(),
    private val googleNativeToolAdapter: GoogleNativeToolAdapter = GoogleNativeToolAdapter(),
    private val openAICompatibleJsonToolAdapter: ToolCallingAdapter = OpenAICompatibleJsonToolAdapter(),
    private val anthropicToolAdapter: ToolCallingAdapter = AnthropicToolAdapter(),
    private val googleToolAdapter: ToolCallingAdapter = GoogleToolAdapter(),
    private val memoryTurnBatchScheduler: MemoryTurnBatchScheduler? = null,
    private val chatDatabaseV2: ChatDatabaseV2? = null,
    private val accountSyncLocalRecorder: AccountSyncLocalRecorder? = null,
    private val promptTraceStore: PromptTraceStore = PromptTraceStore(),
    private val chatHistoryIndexCoordinator: ChatHistoryIndexCoordinator? = null,
    // Nullable legacy constructor options kept compatible with historical tests.
    // The app provides the window resolver even when local checkpoints are disabled.
    private val contextCheckpointRepository: ContextCheckpointRepository? = null,
    private val contextWindowResolver: ContextWindowResolver? = null,
    private val contextFoldScheduler: ContextFoldScheduler? = null,
    @param:ApplicationScope private val applicationScope: CoroutineScope? = null,
    private val openAINativeCompactionService: OpenAINativeCompactionService? = null,
    private val textSkillDao: TextSkillDao? = null,
    private val visualAssetRepository: VisualAssetRepository? = null,
    private val visualAssetGarbageCollector: VisualAssetGarbageCollector? = null,
    private val clock: Clock = Clock.systemDefaultZone(),
    private val usageLedgerRecorder: UsageLedgerRecorder = UsageLedgerRecorder.NoOp
) : ChatRepository {

    private fun isImageFile(extension: String): Boolean = extension in setOf("jpg", "jpeg", "png", "gif", "bmp", "webp", "tiff", "svg")

    private fun isDocumentFile(extension: String): Boolean = extension in setOf("pdf", "txt", "doc", "docx", "xls", "xlsx")

    private fun getMimeType(extension: String): String = when (extension) {
        // Images
        "jpg", "jpeg" -> "image/jpeg"

        "png" -> "image/png"

        "gif" -> "image/gif"

        "bmp" -> "image/bmp"

        "webp" -> "image/webp"

        "tiff" -> "image/tiff"

        "svg" -> "image/svg+xml"

        // Documents
        "pdf" -> "application/pdf"

        "txt" -> "text/plain"

        "doc" -> "application/msword"

        "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"

        "xls" -> "application/vnd.ms-excel"

        "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"

        else -> "application/octet-stream"
    }

    private fun promptTraceContext(
        userMessages: List<MessageV2>,
        platform: PlatformV2
    ): PromptTraceContext {
        val latestUserMessage = userMessages.lastOrNull()
        return PromptTraceContext(
            chatId = latestUserMessage?.chatId ?: userMessages.firstOrNull()?.chatId ?: 0,
            turnNumber = userMessages.size,
            userMessageId = latestUserMessage?.id?.takeIf { it > 0 },
            platformUid = platform.uid,
            platformName = platform.name,
            clientType = platform.requestClientType,
            model = platform.model
        )
    }

    private fun recordSystemPrompt(
        context: PromptTraceContext,
        stage: String,
        systemPrompt: String?
    ) {
        promptTraceStore.record(
            chatId = context.chatId,
            turnNumber = context.turnNumber,
            userMessageId = context.userMessageId,
            platformUid = context.platformUid,
            platformName = context.platformName,
            clientType = context.clientType,
            model = context.model,
            stage = stage,
            systemPrompt = systemPrompt
        )
    }

    private fun answerPromptStage(extraPrompt: String?): String =
        if (extraPrompt.isNullOrBlank()) PromptTraceStage.ANSWER else PromptTraceStage.ANSWER_WITH_EXTRA_INSTRUCTIONS

    override suspend fun completeChat(
        userMessages: List<MessageV2>,
        assistantMessages: List<List<MessageV2>>,
        platform: PlatformV2,
        requestContext: ChatRequestContext,
        reasoningMode: ReasoningMode
    ): Flow<ApiState> {
        val providerContextPrompt = textSkillPromptEnvelope(
            textSkillPrompt = requestContext.textSkillInvocation?.prompt,
            memoryPrompt = null
        )
        val toolCallingMode = runCatching { settingRepository.fetchToolCallingMode() }
            .getOrNull()
            ?: ToolCallingMode.Off
        val webSearchMode = runCatching { settingRepository.fetchWebSearchMode() }
            .getOrNull()
            ?: WebSearchMode.Off
        val toolEnablementOverrides = runCatching { settingRepository.fetchToolEnablementOverrides() }.getOrNull()
        val automaticStickerRepliesEnabled = runCatching {
            settingRepository.fetchAutomaticStickerRepliesEnabled()
        }.getOrDefault(true)
        val activeToolDefinitions = toolEnablementOverrides
            ?.let { overrides ->
                activeToolDefinitions(
                    toolCallingMode,
                    webSearchMode,
                    overrides,
                    automaticStickerRepliesEnabled,
                    requestContext.scheduledExecution
                )
            }
            .orEmpty()
        return if (activeToolDefinitions.isEmpty()) {
            completeChatByProvider(
                userMessages,
                assistantMessages,
                platform,
                providerContextPrompt,
                reasoningMode,
                scheduledExecution = requestContext.scheduledExecution
            )
        } else if (platform.toolCallStrategy == ToolCallStrategy.JSON) {
            completeChatWithToolLoopFallback(
                userMessages,
                assistantMessages,
                platform,
                providerContextPrompt,
                reasoningMode,
                activeToolDefinitions,
                scheduledExecution = requestContext.scheduledExecution
            )
        } else {
            when (platform.requestClientType) {
                ClientType.OPENAI -> completeChatWithOpenAIResponsesNativeToolLoop(
                    userMessages,
                    assistantMessages,
                    platform,
                    providerContextPrompt,
                    reasoningMode,
                    activeToolDefinitions,
                    scheduledExecution = requestContext.scheduledExecution
                )
                ClientType.ANTHROPIC -> completeChatWithAnthropicNativeToolLoop(
                    userMessages,
                    assistantMessages,
                    platform,
                    providerContextPrompt,
                    reasoningMode,
                    activeToolDefinitions,
                    scheduledExecution = requestContext.scheduledExecution
                )
                ClientType.GOOGLE -> completeChatWithGoogleNativeToolLoop(
                    userMessages,
                    assistantMessages,
                    platform,
                    providerContextPrompt,
                    reasoningMode,
                    activeToolDefinitions,
                    scheduledExecution = requestContext.scheduledExecution
                )
                else -> completeChatWithOpenAIChatCompletionsNativeToolLoop(
                    userMessages,
                    assistantMessages,
                    platform,
                    providerContextPrompt,
                    reasoningMode,
                    activeToolDefinitions,
                    scheduledExecution = requestContext.scheduledExecution
                )
            }
        }
    }

    private suspend fun activeToolDefinitions(
        toolCallingMode: ToolCallingMode,
        webSearchMode: WebSearchMode,
        toolEnablementOverrides: ToolEnablementOverrides,
        automaticStickerRepliesEnabled: Boolean,
        scheduledExecution: Boolean
    ): List<ToolDefinition> {
        val catalog = toolLoopOrchestrator.toolCatalog
        val enabledToolNames = toolEnablementResolver.enabledToolNames(
            catalog = if (scheduledExecution) catalog.filter { it.availableForScheduledRead } else catalog,
            overrides = toolEnablementOverrides,
            automaticStickerRepliesEnabled = automaticStickerRepliesEnabled,
            memoryEnabled = false
        )
        val automaticStickerToolNames = toolLoopOrchestrator.toolCatalog
            .asSequence()
            .filter { entry ->
                entry.settings.enablementGroup == ToolEnablementGroup.AutomaticStickerReplies
            }
            .map { entry -> entry.definition.name }
            .toSet()

        val webSearchToolsAvailable = webSearchMode == WebSearchMode.Auto &&
            runCatching { settingRepository.isWebSearchBackendConfigured() }
                .getOrDefault(false)

        return toolLoopOrchestrator.availableToolDefinitions { definition ->
            definition.name in enabledToolNames &&
                (toolCallingMode == ToolCallingMode.Auto || definition.name in automaticStickerToolNames) &&
                when (definition.name) {
                    ToolDefinition.WebSearch.name,
                    ToolDefinition.FetchUrl.name -> webSearchToolsAvailable
                    else -> true
                }
        }
    }

    private suspend fun completeChatByProvider(
        userMessages: List<MessageV2>,
        assistantMessages: List<List<MessageV2>>,
        platform: PlatformV2,
        memoryPrompt: String?,
        reasoningMode: ReasoningMode,
        extraPrompt: String? = null,
        emitEstimatedUsageWithoutOutput: Boolean = false,
        conversationSnapshot: ProviderConversationSnapshot? = null,
        includeRichContentPrompt: Boolean = true,
        scheduledExecution: Boolean = false
    ): Flow<ApiState> = when (platform.requestClientType) {
        ClientType.OPENAI -> {
            // Use Responses API for OpenAI (supports reasoning/thinking)
            completeChatWithOpenAIResponses(
                userMessages,
                assistantMessages,
                platform,
                memoryPrompt,
                reasoningMode,
                extraPrompt,
                emitEstimatedUsageWithoutOutput,
                conversationSnapshot,
                includeRichContentPrompt,
                scheduledExecution
            )
        }

        ClientType.GROQ -> {
            completeChatWithGroq(
                userMessages,
                assistantMessages,
                platform,
                memoryPrompt,
                reasoningMode,
                extraPrompt,
                emitEstimatedUsageWithoutOutput,
                conversationSnapshot,
                includeRichContentPrompt,
                scheduledExecution
            )
        }

        ClientType.GLM, ClientType.OLLAMA, ClientType.OPENROUTER, ClientType.CUSTOM -> {
            // Use Chat Completions API for OpenAI-compatible services
            completeChatWithOpenAIChatCompletions(
                userMessages,
                assistantMessages,
                platform,
                memoryPrompt,
                reasoningMode,
                extraPrompt,
                emitEstimatedUsageWithoutOutput,
                conversationSnapshot,
                includeRichContentPrompt,
                scheduledExecution
            )
        }

        ClientType.ANTHROPIC -> {
            completeChatWithAnthropic(
                userMessages,
                assistantMessages,
                platform,
                memoryPrompt,
                reasoningMode,
                extraPrompt,
                emitEstimatedUsageWithoutOutput,
                conversationSnapshot,
                includeRichContentPrompt,
                scheduledExecution
            )
        }

        ClientType.GOOGLE -> {
            completeChatWithGoogle(
                userMessages,
                assistantMessages,
                platform,
                memoryPrompt,
                reasoningMode,
                extraPrompt,
                emitEstimatedUsageWithoutOutput,
                conversationSnapshot,
                includeRichContentPrompt,
                scheduledExecution
            )
        }
    }

    private suspend fun completeChatWithToolLoopFallback(
        userMessages: List<MessageV2>,
        assistantMessages: List<List<MessageV2>>,
        platform: PlatformV2,
        memoryPrompt: String?,
        reasoningMode: ReasoningMode,
        activeToolDefinitions: List<ToolDefinition>,
        conversationSnapshot: ProviderConversationSnapshot? = null,
        priorSearchDecisionExecution: SearchDecisionExecution? = null,
        scheduledExecution: Boolean = false
    ): Flow<ApiState> = flow {
        emit(ApiState.Loading)
        val frozenConversationSnapshot = conversationSnapshot ?: withContext(Dispatchers.Default) {
            buildProviderConversationSnapshot(userMessages, assistantMessages, platform, scheduledExecution)
        }
        val searchDecisionExecution = priorSearchDecisionExecution ?: executeSearchDecisionIfNeeded(
            userMessages = userMessages,
            assistantMessages = assistantMessages,
            platform = platform,
            activeToolDefinitions = activeToolDefinitions,
            runtimeContextPrompt = frozenConversationSnapshot.runtimeContextPrompt
        )
        if (searchDecisionExecution?.finalAnswerPrompt != null) {
            emitSearchDecisionFinalStates(
                completeChatByProvider(
                    userMessages = userMessages,
                    assistantMessages = assistantMessages,
                    platform = platform,
                    memoryPrompt = memoryPrompt,
                    reasoningMode = reasoningMode,
                    extraPrompt = searchDecisionExecution.finalAnswerPrompt,
                    conversationSnapshot = frozenConversationSnapshot
                ),
                searchDecisionExecution.usage
            )
            return@flow
        }

        val config = toolLoopOrchestrator.configuration
        val toolCallingAdapter = toolCallingAdapterFor(platform.requestClientType)
        val toolScope = toolLoopOrchestrator.createToolScope(
            activeToolDefinitions = activeToolDefinitions,
            initialIntent = userMessages.latestToolIntent(),
            advertisementSizer = ToolAdvertisementSizer { definitions ->
                toolCallingAdapter.advertisedToolChars(definitions)
            }
        )
        val toolUsageRecords = mutableListOf<TokenUsageRecord>()
        val pendingVisualAttachments = mutableListOf<ToolResultVisualAttachment>()
        searchDecisionExecution?.usage?.let { usage -> toolUsageRecords += usage }
        var streamedFinalAnswer = ""
        val loopResult = toolLoopOrchestrator.runLoopWithRoundPolicy(
            adapter = toolCallingAdapter,
            onProgress = { progress -> emit(progress) },
            scope = toolScope,
            chatId = userMessages.approvalChatId(),
            turnKey = userMessages.memoryTurnKey(),
            supportsVisualInput = platform.supportsVisualAssetInput(),
            supportsUserInteraction = true,
            requestModel = { toolPrompt, reasoningPolicy, canStreamFinalAnswer ->
                val visualMessages = syntheticVisualMessages(
                    sourceMessages = userMessages,
                    attachments = pendingVisualAttachments
                )
                val requestMessages = if (visualMessages == null) {
                    userMessages
                } else {
                    userMessages + visualMessages
                }
                val requestAssistants = if (visualMessages == null) {
                    assistantMessages
                } else {
                    assistantMessages + List(visualMessages.size) { emptyList() }
                }
                collectStreamingToolProtocolText(
                    states = completeChatByProvider(
                        userMessages = requestMessages,
                        assistantMessages = requestAssistants,
                        platform = platform,
                        memoryPrompt = memoryPrompt,
                        reasoningMode = reasoningPolicy.resolve(reasoningMode),
                        extraPrompt = mergePromptSections(
                            toolPrompt,
                            RichContentPromptBuilder().buildJsonAnswerContentPrompt()
                        ),
                        emitEstimatedUsageWithoutOutput = true,
                        conversationSnapshot = frozenConversationSnapshot.takeIf { visualMessages == null },
                        // The scoped appendix above preserves JSON during tool decisions while also
                        // teaching direct final_answer.content responses the normal answer catalog.
                        includeRichContentPrompt = false
                    ),
                    adapter = toolCallingAdapter,
                    config = config,
                    canStreamFinalAnswer = canStreamFinalAnswer,
                    onUsage = { usage -> toolUsageRecords += usage },
                    onStreamedFinalAnswer = { content -> streamedFinalAnswer = content }
                )
            },
            onToolResults = { results ->
                pendingVisualAttachments.clear()
                pendingVisualAttachments += results.flatMap(ToolResult::visualAttachments)
            }
        )

        when (loopResult) {
            is ToolLoopResult.FinalAnswer -> {
                loopResult.content.takeIf { it.isNotBlank() }?.let { content ->
                    content.removePrefix(streamedFinalAnswer).takeIf { it.isNotEmpty() }?.let { remaining ->
                        emit(ApiState.Success(remaining))
                    }
                }
                val answerUsage = toolUsageRecords.lastOrNull()
                val decisionUsage = searchDecisionExecution?.usage
                val visibleUsage = if (answerUsage != null && decisionUsage != null) {
                    answerUsage.withAdditionalToolUsage(listOf(decisionUsage))
                } else {
                    answerUsage
                }
                visibleUsage?.let { usage -> emit(ApiState.UsageUpdated(usage)) }
                emit(ApiState.Done)
            }
            is ToolLoopResult.ToolResults -> {
                emitPresentationArtifacts(loopResult.results)
                toolLoopOrchestrator.sourceMetadata(loopResult.results)
                    .dedupeMessageSources()
                    .takeIf { it.isNotEmpty() }?.let { sources ->
                        emit(ApiState.SourcesUpdated(sources))
                    }
                var finalAnswerUsage: TokenUsageRecord? = null
                var hasVisibleFinalAnswer = false
                var isDone = false
                val visualMessages = syntheticVisualMessages(
                    sourceMessages = userMessages,
                    attachments = pendingVisualAttachments
                )
                completeChatByProvider(
                    userMessages = visualMessages?.let { userMessages + it } ?: userMessages,
                    assistantMessages = visualMessages?.let {
                        assistantMessages + List(it.size) { emptyList() }
                    } ?: assistantMessages,
                    platform = platform,
                    memoryPrompt = memoryPrompt,
                    reasoningMode = reasoningMode,
                    extraPrompt = loopResult.finalAnswerPrompt,
                    emitEstimatedUsageWithoutOutput = true,
                    conversationSnapshot = frozenConversationSnapshot.takeIf { visualMessages == null }
                ).collect { state ->
                    when (state) {
                        is ApiState.Loading -> {}
                        is ApiState.UsageUpdated -> {
                            finalAnswerUsage = state.usage
                            toolUsageRecords += state.usage
                        }
                        is ApiState.Success -> {
                            hasVisibleFinalAnswer = hasVisibleFinalAnswer || state.textChunk.isNotBlank()
                            emit(state)
                        }
                        ApiState.Done -> isDone = true
                        else -> emit(state)
                    }
                }
                aggregateToolUsage(
                    currentAnswerUsage = finalAnswerUsage.takeIf { hasVisibleFinalAnswer },
                    toolUsages = toolUsageRecords
                )?.let { usage -> emit(ApiState.UsageUpdated(usage)) }
                if (isDone) emit(ApiState.Done)
            }
            is ToolLoopResult.CompletedWithToolResults -> {
                emitPresentationArtifacts(loopResult.results)
                toolLoopOrchestrator.sourceMetadata(loopResult.results)
                    .dedupeMessageSources()
                    .takeIf { it.isNotEmpty() }?.let { sources ->
                        emit(ApiState.SourcesUpdated(sources))
                    }
                val hasVisibleFinalAnswer = loopResult.content.isNotBlank()
                if (hasVisibleFinalAnswer) {
                    loopResult.content.removePrefix(streamedFinalAnswer).takeIf { it.isNotEmpty() }?.let { remaining ->
                        emit(ApiState.Success(remaining))
                    }
                }
                aggregateToolUsage(
                    currentAnswerUsage = toolUsageRecords.lastOrNull().takeIf { hasVisibleFinalAnswer },
                    toolUsages = toolUsageRecords
                )?.let { usage -> emit(ApiState.UsageUpdated(usage)) }
                emit(ApiState.Done)
            }
            is ToolLoopResult.Failed -> {
                val limitErrorCode = loopResult.message.toolLimitErrorCodeOrNull()
                if (limitErrorCode != null) {
                    emit(ApiState.Error(limitErrorCode))
                    if (loopResult.hadToolInteraction || searchDecisionExecution?.usage != null) {
                        aggregateToolUsage(currentAnswerUsage = null, toolUsages = toolUsageRecords)?.let { usage ->
                            emit(ApiState.UsageUpdated(usage))
                        }
                    }
                    emit(ApiState.Done)
                } else if (loopResult.hadToolInteraction) {
                    val visualMessages = syntheticVisualMessages(
                        sourceMessages = userMessages,
                        attachments = pendingVisualAttachments
                    )
                    emitToolAggregatedProviderStates(
                        states = completeChatByProvider(
                            userMessages = visualMessages?.let { userMessages + it } ?: userMessages,
                            assistantMessages = visualMessages?.let {
                                assistantMessages + List(it.size) { emptyList() }
                            } ?: assistantMessages,
                            platform = platform,
                            memoryPrompt = memoryPrompt,
                            reasoningMode = reasoningMode,
                            emitEstimatedUsageWithoutOutput = true,
                            conversationSnapshot = frozenConversationSnapshot.takeIf { visualMessages == null }
                        ),
                        initialToolUsages = toolUsageRecords
                    )
                } else if (searchDecisionExecution?.usage != null) {
                    emitToolAggregatedProviderStates(
                        states = completeChatByProvider(
                            userMessages = userMessages,
                            assistantMessages = assistantMessages,
                            platform = platform,
                            memoryPrompt = memoryPrompt,
                            reasoningMode = reasoningMode,
                            emitEstimatedUsageWithoutOutput = true,
                            conversationSnapshot = frozenConversationSnapshot
                        ),
                        initialToolUsages = toolUsageRecords
                    )
                } else {
                    emitProviderStatesSkippingLoading(
                        completeChatByProvider(
                            userMessages = userMessages,
                            assistantMessages = assistantMessages,
                            platform = platform,
                            memoryPrompt = memoryPrompt,
                            reasoningMode = reasoningMode,
                            conversationSnapshot = frozenConversationSnapshot
                        )
                    )
                }
            }
        }
    }.catch { e ->
        if (e is CancellationException) throw e
        emit(ApiState.Error(e.message ?: "未知错误"))
        emit(ApiState.Done)
    }

    private fun toolCallingAdapterFor(clientType: ClientType): ToolCallingAdapter = when (clientType) {
        ClientType.ANTHROPIC -> anthropicToolAdapter
        ClientType.GOOGLE -> googleToolAdapter
        ClientType.OPENAI,
        ClientType.GROQ,
        ClientType.OLLAMA,
        ClientType.OPENROUTER,
        ClientType.CUSTOM -> openAICompatibleJsonToolAdapter
        ClientType.GLM -> openAICompatibleJsonToolAdapter
    }

    private suspend fun kotlinx.coroutines.flow.FlowCollector<ApiState>.executeSearchDecisionIfNeeded(
        userMessages: List<MessageV2>,
        assistantMessages: List<List<MessageV2>>,
        platform: PlatformV2,
        activeToolDefinitions: List<ToolDefinition>,
        runtimeContextPrompt: String
    ): SearchDecisionExecution? {
        if (activeToolDefinitions.none { definition -> definition.name == ToolDefinition.WebSearch.name }) {
            return null
        }
        // A tool that can answer better than a search engine has to be given the chance to. This shortcut
        // ends the turn on its own, so running it first is the same as deciding no other tool may be used.
        if (toolLoopOrchestrator.toolCatalog.supersedesWebSearchShortcut(activeToolDefinitions)) {
            return null
        }

        // A request to schedule a news brief still needs the scheduling tool this turn.
        val latest = userMessages.lastOrNull()?.content.orEmpty()
        if (activeToolDefinitions.any { tool -> ChatTaskAction.entries.any { it.toolName == tool.name } } &&
            chatTaskIntentTags.any { latest.contains(it, ignoreCase = true) }
        ) {
            return null
        }

        val outcome = runCatching {
            searchDecisionService?.decideWithUsage(
                platform = platform,
                latestUserMessage = userMessages.lastOrNull()?.content.orEmpty(),
                recentContext = searchDecisionRecentContext(userMessages, assistantMessages, platform),
                runtimeContext = runtimeContextPrompt
            )
        }.getOrNull() ?: return null
        if (outcome.wasRequested) {
            usageLedgerRecorder.recordActual(
                usage = outcome.usage,
                platform = platform,
                category = UsageCategory.TOOL,
                chatId = userMessages.approvalChatId()
            )
            recordSystemPrompt(
                context = promptTraceContext(userMessages, platform),
                stage = PromptTraceStage.SEARCH_DECISION,
                systemPrompt = outcome.requestPrompt
            )
        }
        if (!outcome.decision.shouldSearch) {
            return SearchDecisionExecution(
                finalAnswerPrompt = null,
                usage = outcome.usage
            )
        }

        val calls = outcome.decision.toWebSearchToolCalls()
        if (calls.isEmpty()) {
            return SearchDecisionExecution(
                finalAnswerPrompt = null,
                usage = outcome.usage
            )
        }

        val results = toolLoopOrchestrator.executeToolCalls(
            calls = calls,
            tools = activeToolDefinitions
        ) { progress -> emit(progress) }
        emitPresentationArtifacts(results)
        toolLoopOrchestrator.sourceMetadata(results)
            .dedupeMessageSources()
            .takeIf { it.isNotEmpty() }?.let { sources ->
                emit(ApiState.SourcesUpdated(sources))
            }

        val finalAnswerPrompt = openAICompatibleJsonToolAdapter.buildFinalAnswerPrompt(
            results = results,
            draftFinalAnswer = null,
            config = toolLoopOrchestrator.configuration
        )
        return SearchDecisionExecution(
            finalAnswerPrompt = finalAnswerPrompt,
            usage = outcome.usage
        )
    }

    private suspend fun kotlinx.coroutines.flow.FlowCollector<ApiState>.emitSearchDecisionFinalStates(
        states: Flow<ApiState>,
        decisionUsage: TokenUsageRecord?
    ) = emitToolAggregatedProviderStates(states, listOfNotNull(decisionUsage))

    private suspend fun kotlinx.coroutines.flow.FlowCollector<ApiState>.checkpointStickerDraft(
        definitions: List<ToolDefinition>
    ): String? {
        if (definitions.none { it.name in STICKER_TOOL_NAMES }) return null
        val requestId = UUID.randomUUID().toString()
        emit(ApiState.StreamCheckpoint(requestId))
        return requestId
    }

    private suspend fun kotlinx.coroutines.flow.FlowCollector<ApiState>.finishStickerDraft(
        requestId: String?,
        calls: List<ToolCall>
    ) {
        if (requestId == null) return
        // Sticker rounds can emit draft prose before choosing a sticker. The next model round
        // writes the reply. Progress text in rounds that call other tools stays in the message.
        if (calls.isNotEmpty() && calls.all { it.name in STICKER_TOOL_NAMES }) {
            emit(ApiState.StreamRollback(requestId, contentOnly = true))
        }
        emit(ApiState.StreamCheckpointReleased(requestId))
    }

    private suspend fun kotlinx.coroutines.flow.FlowCollector<ApiState>.emitPresentationArtifacts(
        results: List<ToolResult>
    ) {
        toolLoopOrchestrator.presentationArtifacts(results)
            .filterIsInstance<StickerPresentationArtifact>()
            .map(StickerPresentationArtifact::toMessageStickerRef)
            .forEach { sticker -> emit(ApiState.StickerAdded(sticker)) }
    }

    private suspend fun kotlinx.coroutines.flow.FlowCollector<ApiState>.emitToolAggregatedProviderStates(
        states: Flow<ApiState>,
        initialToolUsages: List<TokenUsageRecord>
    ) {
        val toolUsages = initialToolUsages.toMutableList()
        var finalAnswerUsage: TokenUsageRecord? = null
        var hasVisibleFinalAnswer = false
        var isDone = false
        states.collect { state ->
            when (state) {
                is ApiState.Loading -> {}
                is ApiState.UsageUpdated -> {
                    finalAnswerUsage = state.usage
                    toolUsages += state.usage
                }
                is ApiState.Success -> {
                    hasVisibleFinalAnswer = hasVisibleFinalAnswer || state.textChunk.isNotBlank()
                    emit(state)
                }
                ApiState.Done -> isDone = true
                else -> emit(state)
            }
        }
        aggregateToolUsage(finalAnswerUsage.takeIf { hasVisibleFinalAnswer }, toolUsages)?.let { usage ->
            emit(ApiState.UsageUpdated(usage))
        }
        if (isDone) emit(ApiState.Done)
    }

    /**
     * The only history assembly that deliberately bypasses [buildProviderConversationSnapshot].
     *
     * This is not conversation context: it is a two-turn, 400-character-per-message hint handed to
     * the search-decision model so it can tell "it" and "that" apart. Routing it through the funnel
     * would make a routing decision depend on the checkpoint chain and could trigger a fold, which
     * is a lot of machinery for a snippet whose entire purpose is to be cheap.
     */
    private fun searchDecisionRecentContext(
        userMessages: List<MessageV2>,
        assistantMessages: List<List<MessageV2>>,
        platform: PlatformV2
    ): String? {
        val recentTurns = userMessages
            .dropLast(1)
            .takeLast(2)
            .mapIndexedNotNull { offset, userMessage ->
                val absoluteIndex = (userMessages.size - 1 - minOf(2, userMessages.size - 1)) + offset
                val assistantMessage = assistantMessages
                    .getOrNull(absoluteIndex)
                    ?.let { candidates ->
                        candidates.firstOrNull { message ->
                            message.platformType == platform.uid &&
                                message.effectiveTokenUsage()?.model == platform.model
                        } ?: candidates.firstOrNull { message -> message.platformType == platform.uid }
                    }
                buildString {
                    userMessage.content.trim().takeIf { it.isNotBlank() }?.let { content ->
                        append("User: ")
                        appendLine(content.take(400))
                    }
                    assistantMessage?.sendableAssistantContent()?.trim()?.takeIf { it.isNotBlank() }?.let { content ->
                        append("Assistant: ")
                        appendLine(content.take(400))
                    }
                }.trim().takeIf { it.isNotBlank() }
            }

        return recentTurns.joinToString(separator = "\n\n").takeIf { it.isNotBlank() }
    }

    private suspend fun collectProviderText(
        states: Flow<ApiState>,
        maxChars: Int = Int.MAX_VALUE,
        onText: suspend (String) -> Unit = {},
        onTextRollback: (String) -> Unit = {},
        onThinking: suspend (String) -> Unit = {},
        onStreamControl: suspend (ApiState) -> Unit = {},
        onUsage: (TokenUsageRecord) -> Unit = {}
    ): Result<String> =
        try {
            val text = StringBuilder()
            val checkpoints = mutableMapOf<String, Int>()
            var errorMessage: String? = null
            states.collect { state ->
                when (state) {
                    is ApiState.StreamCheckpoint -> {
                        checkpoints[state.requestId] = text.length
                        onStreamControl(state)
                    }
                    is ApiState.StreamRollback -> {
                        checkpoints[state.requestId]?.let { text.setLength(it) }
                        onTextRollback(text.toString())
                        onStreamControl(state)
                    }
                    is ApiState.StreamCheckpointReleased -> {
                        checkpoints.remove(state.requestId)
                        onStreamControl(state)
                    }
                    ApiState.ResponseStarted -> onStreamControl(state)
                    is ApiState.Thinking -> onThinking(state.thinkingChunk)
                    is ApiState.Success -> {
                        text.appendToolProtocolFragment(state.textChunk, maxChars)
                        onText(state.textChunk)
                    }
                    is ApiState.Error -> {
                        state.cause?.takeIf { it.isChatNetworkFailure() }?.let { throw it }
                        errorMessage = errorMessage ?: state.message
                    }
                    is ApiState.UsageUpdated -> onUsage(state.usage)
                    else -> {}
                }
            }
            errorMessage?.let { throw IllegalStateException(it) }
            Result.success(text.toString())
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            if (error.isChatNetworkFailure()) throw error
            Result.failure(error)
        }

    /** Keeps JSON/tool arguments private while previewing answer content in a rollback transaction. */
    private suspend fun kotlinx.coroutines.flow.FlowCollector<ApiState>.collectStreamingToolProtocolText(
        states: Flow<ApiState>,
        adapter: ToolCallingAdapter,
        config: ToolLoopConfig,
        canStreamFinalAnswer: Boolean,
        onUsage: (TokenUsageRecord) -> Unit,
        onStreamedFinalAnswer: (String) -> Unit
    ): Result<String> {
        val checkpointId = UUID.randomUUID().toString().takeIf { canStreamFinalAnswer }
        var decoder = checkpointId?.let { JsonFinalAnswerStreamDecoder() }
        var hasPreview = false
        checkpointId?.let { emit(ApiState.StreamCheckpoint(it)) }
        try {
            val result = collectProviderText(
                states = states,
                maxChars = config.maxToolProtocolResponseChars(),
                onText = { fragment ->
                    decoder?.append(fragment)?.takeIf { it.isNotEmpty() }?.let { content ->
                        hasPreview = true
                        emit(ApiState.Success(content))
                    }
                },
                onTextRollback = { text ->
                    // The provider restores the UI through the same rollback event. Rebuild the decoder
                    // from that raw checkpoint so a retry neither duplicates nor skips decoded text.
                    if (decoder != null) {
                        decoder = JsonFinalAnswerStreamDecoder().also { it.append(text) }
                        hasPreview = decoder?.content?.isNotEmpty() == true
                    }
                },
                onThinking = { emit(ApiState.Thinking(it)) },
                onStreamControl = { emit(it) },
                onUsage = onUsage
            )
            val preview = decoder?.content.orEmpty()
            val answer = result.getOrNull()?.let { text ->
                adapter.parseModelOutput(text, config).getOrNull() as? JsonToolModelOutput.FinalAnswer
            }
            if (hasPreview) {
                if (answer != null && answer.content.isNotBlank() && answer.content.startsWith(preview)) {
                    onStreamedFinalAnswer(preview)
                } else {
                    // Validate before returning to the orchestrator, which may execute a tool next.
                    checkpointId?.let { emit(ApiState.StreamRollback(it)) }
                }
            }
            checkpointId?.let { emit(ApiState.StreamCheckpointReleased(it)) }
            return result
        } catch (error: CancellationException) {
            // A user stop saves the visible partial answer; cancellation must not erase that preview.
            throw error
        } catch (error: Throwable) {
            checkpointId?.let {
                if (hasPreview) emit(ApiState.StreamRollback(it))
                emit(ApiState.StreamCheckpointReleased(it))
            }
            throw error
        }
    }

    private suspend fun kotlinx.coroutines.flow.FlowCollector<ApiState>.emitProviderStatesSkippingLoading(states: Flow<ApiState>) {
        states.collect { state ->
            if (state !is ApiState.Loading) {
                emit(state)
            }
        }
    }

    private suspend fun completeChatWithOpenAIResponsesNativeToolLoop(
        userMessages: List<MessageV2>,
        assistantMessages: List<List<MessageV2>>,
        platform: PlatformV2,
        memoryPrompt: String?,
        reasoningMode: ReasoningMode,
        activeToolDefinitions: List<ToolDefinition>,
        scheduledExecution: Boolean = false
    ): Flow<ApiState> = flow {
        emit(ApiState.Loading)
        val traceContext = promptTraceContext(userMessages, platform)
        val toolScope = toolLoopOrchestrator.createToolScope(
            activeToolDefinitions = activeToolDefinitions,
            initialIntent = userMessages.latestToolIntent(),
            advertisementSizer = ToolAdvertisementSizer { definitions ->
                openAIResponsesToolAdapter.advertisedToolChars(definitions)
            }
        )

        val conversationSnapshot = withContext(Dispatchers.Default) {
            buildProviderConversationSnapshot(userMessages, assistantMessages, platform, scheduledExecution)
        }
        val nativeExchange = nativeCompactionExchangeFor(userMessages, platform, conversationSnapshot)
        val prepared = withContext(Dispatchers.Default) {
            val inputMessages = buildResponsesInputMessages(
                conversationSnapshot.context.turns,
                platform.uid,
                conversationSnapshot.temporalPlan
            )
            val instructions = chatSystemPrompt(
                platform.systemPrompt,
                null,
                memoryPrompt,
                conversationSnapshot.context.summary,
                openAINativeToolInstruction(toolScope.definitions, toolLoopOrchestrator.configuration)
            )
            fun requestFor(mode: ReasoningMode): OpenAIResponsesNativeToolRequest {
                val reasoningParameters = mapReasoningMode(platform, mode)
                return OpenAIResponsesNativeToolRequest(
                    model = platform.model,
                    input = inputMessages,
                    instructions = instructions,
                    temperature = if (reasoningParameters.hasExplicitReasoning) null else platform.temperature,
                    topP = if (reasoningParameters.hasExplicitReasoning) null else platform.topP,
                    reasoning = reasoningParameters.openAIEffort?.let { effort ->
                        ReasoningConfig(
                            effort = effort,
                            summary = "auto"
                        )
                    }
                )
            }
            NativeToolRequestTemplates(
                user = requestFor(reasoningMode),
                low = requestFor(ReasoningMode.LOW)
            )
        }

        val config = toolLoopOrchestrator.configuration
        val continuationItems = mutableListOf<ResponseInputItem>()
        val allResults = mutableListOf<ToolResult>()
        val toolUsageRecords = mutableListOf<TokenUsageRecord>()
        var hasToolInteraction = false
        val toolExecutionSession = toolLoopOrchestrator.createExecutionSession(
            chatId = userMessages.approvalChatId(),
            turnKey = userMessages.memoryTurnKey(),
            supportsVisualInput = platform.supportsVisualAssetInput(),
            supportsUserInteraction = true
        )
        val roundStateMachine = ToolRoundStateMachine(toolScope.definitions)
        val maxRounds = config.maxToolRounds.coerceAtLeast(0)

        val searchDecisionExecution = executeSearchDecisionIfNeeded(
            userMessages = userMessages,
            assistantMessages = assistantMessages,
            platform = platform,
            activeToolDefinitions = activeToolDefinitions,
            runtimeContextPrompt = conversationSnapshot.runtimeContextPrompt
        )
        if (searchDecisionExecution?.finalAnswerPrompt != null) {
            emitSearchDecisionFinalStates(
                completeChatWithOpenAIResponses(
                    userMessages = userMessages,
                    assistantMessages = assistantMessages,
                    platform = platform,
                    memoryPrompt = memoryPrompt,
                    reasoningMode = reasoningMode,
                    extraPrompt = searchDecisionExecution.finalAnswerPrompt,
                    conversationSnapshot = conversationSnapshot
                ),
                searchDecisionExecution.usage
            )
            return@flow
        }
        searchDecisionExecution?.usage?.let { usage -> toolUsageRecords += usage }

        if (toolScope.definitions.isEmpty()) {
            emitProviderStatesSkippingLoading(
                completeChatByProvider(
                    userMessages,
                    assistantMessages,
                    platform,
                    memoryPrompt,
                    reasoningMode,
                    conversationSnapshot = conversationSnapshot
                )
            )
            return@flow
        }

        var allowedRounds = maxRounds
        var discoveryRounds = 0
        var roundIndex = 0
        var droppedToolCallInstruction: String? = null
        var lostToolCallInstruction: String? = null
        var lostToolCallRecoveries = 0
        while (roundIndex < allowedRounds) {
            roundStateMachine.updateAvailableDefinitions(
                toolExecutionSession.availableWithinBudget(toolScope.definitions)
            )
            val roundState = roundStateMachine.current
            // Nothing left to offer: the sticker phase ended, or the budget is spent. Either way, fall
            // through to the final-answer request rather than sending an empty tools array.
            if (roundState.isFinalOnly || roundState.definitions.isEmpty()) break
            val draftCheckpoint = checkpointStickerDraft(roundState.definitions)
            val round = collectOpenAIResponsesNativeRound(
                request = prepared.forPolicy(roundState.reasoningPolicy).toRequest(
                    continuationItems = continuationItems,
                    tools = openAIResponsesToolAdapter.toResponseTools(roundState.definitions),
                    toolChoice = ResponseToolChoice.Auto,
                    extraInstruction = mergePromptSections(
                        nativeToolScopeInstruction(roundState.definitions),
                        droppedToolCallInstruction,
                        lostToolCallInstruction,
                        stickerContinuationInstruction(allResults, roundState.allowedToolNames)
                    ),
                    nativePrefixItems = nativeExchange.replayItems,
                    contextManagement = nativeExchange.contextManagement,
                    assembledInputSuperseded = nativeExchange.supersedesAssembledInput
                ),
                timeoutSeconds = platform.timeout,
                platform = platform,
                label = "工具请求 ${roundIndex + 1}",
                traceContext = traceContext,
                traceStage = PromptTraceStage.toolRequest(roundIndex + 1),
                config = config
            )
            nativeExchange.recordRound(round.events)
            round.usage?.let { toolUsageRecords += it }
            hasToolInteraction = hasToolInteraction || openAIResponsesToolAdapter.hasToolCallIntent(round.events)
            if (round.errorMessage != null) {
                finishStickerDraft(draftCheckpoint, emptyList())
                nativeExchange.abandon()
                if (platform.toolCallStrategy == ToolCallStrategy.AUTO &&
                    !hasToolInteraction &&
                    !round.networkFailure &&
                    round.errorMessage.isNativeToolRequestRejected()
                ) {
                    val fallback = completeChatWithToolLoopFallback(
                        userMessages = userMessages,
                        assistantMessages = assistantMessages,
                        platform = platform,
                        memoryPrompt = memoryPrompt,
                        reasoningMode = reasoningMode,
                        activeToolDefinitions = activeToolDefinitions,
                        conversationSnapshot = conversationSnapshot,
                        priorSearchDecisionExecution = searchDecisionExecution
                    )
                    emitToolAggregatedProviderStates(fallback, toolUsageRecords)
                } else {
                    emit(ApiState.Error(round.errorMessage))
                    aggregateToolUsage(currentAnswerUsage = null, toolUsages = toolUsageRecords)?.let { usage ->
                        emit(ApiState.UsageUpdated(usage))
                    }
                    emit(ApiState.Done)
                }
                return@flow
            }

            val calls = toolLoopOrchestrator.boundToolCalls(
                openAIResponsesToolAdapter.toolCallsFromEvents(round.events, config)
            )
            finishStickerDraft(draftCheckpoint, calls)
            droppedToolCallInstruction = nativeDroppedToolCallInstruction(
                executedCallCount = calls.size,
                droppedCallCount = round.droppedToolCallCount
            )
            if (calls.isEmpty()) {
                val evidence = round.lostToolCallEvidence
                // The round meant to call a tool and the call never arrived as one. Ask once for it to be
                // resent through the tool channel rather than reading this as a finished answer. The retry
                // does not spend a round, because the round produced nothing to build on.
                if (evidence.isLostToolCall && lostToolCallRecoveries < MAX_LOST_TOOL_CALL_RECOVERIES) {
                    lostToolCallRecoveries += 1
                    lostToolCallInstruction = LOST_TOOL_CALL_RECOVERY_INSTRUCTION
                    continue
                }
                // The model answered instead of calling a tool, so this round ended the exchange and
                // any compaction item it emitted is final.
                nativeExchange.commit()
                if (evidence.leavesNothingToShow) {
                    emit(ApiState.Error(TOOL_CALL_CHANNEL_LOST))
                }
                val usage = if (hasToolInteraction || searchDecisionExecution?.usage != null) {
                    aggregateToolUsage(round.usage, toolUsageRecords)
                } else {
                    round.usage
                }
                usage?.let { usage ->
                    emit(ApiState.UsageUpdated(usage))
                }
                emit(ApiState.Done)
                return@flow
            }
            hasToolInteraction = true
            lostToolCallInstruction = null

            val results = toolLoopOrchestrator.executeScopedToolCalls(
                calls = calls,
                scope = toolScope,
                allowedToolNames = roundState.allowedToolNames,
                executionSession = toolExecutionSession
            ) { progress -> emit(progress) }
            allResults += results
            emitPresentationArtifacts(results)
            toolLoopOrchestrator.sourceMetadata(allResults)
                .dedupeMessageSources()
                .takeIf { it.isNotEmpty() }?.let { sources ->
                    emit(ApiState.SourcesUpdated(sources))
                }
            val roundContinuation = openAIResponsesToolAdapter.continuationInputItems(round.events, calls, results, config)
            roundStateMachine.onToolResults(results)
            if (roundStateMachine.current.canDropStickerHistory) {
                continuationItems.clear()
            }
            continuationItems += roundContinuation
            // The tool call and its output move into the window together, so a successful write can
            // safely drop the local copy. Order is the whole point: `commit` persists first and only
            // reports true afterwards, so a failed write leaves `continuationItems` untouched and the
            // loop continues exactly as it would have without native compaction.
            nativeExchange.recordContinuationItems(roundContinuation)
            if (nativeExchange.commit()) {
                continuationItems.clear()
            }
            if (results.hasSuccessfulToolDiscovery() &&
                discoveryRounds < toolScope.maxDiscoveryRounds
            ) {
                allowedRounds += 1
                discoveryRounds += 1
            }
            roundIndex += 1
            if (roundStateMachine.current.isFinalOnly) break
        }

        // `supersedesAssembledInput` is part of the condition because a committed window absorbs the
        // continuation items it was built from: without it, a loop that folded on its last round
        // would look like a loop that never called a tool and would answer from the bare snapshot,
        // discarding every tool result.
        if (continuationItems.isEmpty() && !nativeExchange.supersedesAssembledInput) {
            emitProviderStatesSkippingLoading(
                completeChatWithOpenAIResponses(
                    userMessages,
                    assistantMessages,
                    platform,
                    memoryPrompt,
                    reasoningMode,
                    conversationSnapshot = conversationSnapshot
                )
            )
            return@flow
        }

        val finalToolDefinitions = toolScope.definitions.declaredForFinalAnswer(allResults)
        val finalRound = collectOpenAIResponsesNativeRound(
            request = prepared.user.toRequest(
                continuationItems = continuationItems,
                tools = finalToolDefinitions
                    .takeIf { definitions -> definitions.isNotEmpty() }
                    ?.let { definitions -> openAIResponsesToolAdapter.toResponseTools(definitions) },
                toolChoice = ResponseToolChoice.None.takeIf { finalToolDefinitions.isNotEmpty() },
                extraInstruction = nativeFinalToolInstruction(allResults),
                nativePrefixItems = nativeExchange.replayItems,
                contextManagement = nativeExchange.contextManagement,
                assembledInputSuperseded = nativeExchange.supersedesAssembledInput
            ),
            timeoutSeconds = platform.timeout,
            platform = platform,
            label = "工具最终回答",
            traceContext = traceContext,
            traceStage = PromptTraceStage.TOOL_FINAL_ANSWER,
            config = config
        )
        if (finalRound.errorMessage == null) {
            nativeExchange.recordRound(finalRound.events)
            nativeExchange.commit()
        } else {
            nativeExchange.abandon()
        }
        finalRound.usage?.let { toolUsageRecords += it }
        finalRound.errorMessage?.let { message ->
            emit(ApiState.Error(message))
        }
        emitLostToolCallIfSilent(finalRound.errorMessage, finalRound.lostToolCallEvidence)
        aggregateToolUsage(finalRound.usage, toolUsageRecords)?.let { usage ->
            emit(ApiState.UsageUpdated(usage))
        }
        emit(ApiState.Done)
    }.catch { e ->
        if (e is CancellationException) throw e
        emit(ApiState.Error(e.message ?: "未知错误"))
        emit(ApiState.Done)
    }

    private suspend fun kotlinx.coroutines.flow.FlowCollector<ApiState>.collectOpenAIResponsesNativeRound(
        request: ResponsesRequest,
        timeoutSeconds: Int,
        platform: PlatformV2,
        label: String,
        traceContext: PromptTraceContext,
        traceStage: String,
        config: ToolLoopConfig
    ): OpenAIResponsesNativeRound {
        val continued = withOutputContinuation(
            initialRequest = request,
            nextRequest = { initial, text, _ -> initial.continueOutput(text) }
        ) { currentRequest ->
            val round = withChatNetworkReconnect { isFinalAttempt ->
                collectOpenAIResponsesNativeRoundAttempt(currentRequest, timeoutSeconds, platform, label, traceContext, traceStage, config, isFinalAttempt)
            }
            OutputContinuationRound(
                value = round,
                truncated = round.lostToolCallEvidence.outputTruncated,
                usage = round.usage,
                errorMessage = round.errorMessage,
                hasToolCalls = openAIResponsesToolAdapter.hasToolCallIntent(round.events) ||
                    round.lostToolCallEvidence.leakedMarkup
            )
        }
        return continued.value.copy(usage = continued.usage, errorMessage = continued.errorMessage)
    }

    private suspend fun kotlinx.coroutines.flow.FlowCollector<ApiState>.collectOpenAIResponsesNativeRoundAttempt(
        request: ResponsesRequest,
        timeoutSeconds: Int,
        platform: PlatformV2,
        label: String,
        traceContext: PromptTraceContext,
        traceStage: String,
        config: ToolLoopConfig,
        isFinalAttempt: Boolean
    ): OpenAIResponsesNativeRound {
        val events = mutableListOf<ResponsesStreamEvent>()
        val argumentLimiter = ToolArgumentStreamLimiter(
            maxArgumentChars = config.maxToolArgumentChars,
            maxCallIdentities = config.maxToolCallsPerRound
        )
        var errorMessage: String? = null
        var emittedOutputTextDelta = false
        var networkFailure = false
        val outputText = StringBuilder()
        val markupFilter = LeakedToolCallMarkupFilter()
        recordSystemPrompt(traceContext, traceStage, request.instructions)

        try {
            openAIAPI.streamResponses(request, timeoutSeconds, platform.providerEndpoint(traceContext.chatId)).collect { event ->
                events += event
                when (event) {
                    is FunctionCallArgumentsDeltaEvent -> argumentLimiter.append(event.outputIndex, event.delta)
                    is FunctionCallArgumentsDoneEvent -> argumentLimiter.checkComplete(event.outputIndex, event.arguments)
                    is OutputItemDoneEvent -> if (event.item.type == OPENAI_FUNCTION_CALL_TYPE) {
                        argumentLimiter.checkComplete(event.outputIndex, event.item.arguments ?: "{}")
                    }
                    else -> {}
                }
                when (event) {
                    is ResponseInProgressEvent -> emit(ApiState.ResponseStarted)
                    is ReasoningSummaryTextDeltaEvent -> emit(ApiState.Thinking(event.delta))
                    is ReasoningTextDeltaEvent -> emit(ApiState.Thinking(event.delta))

                    is OutputTextDeltaEvent -> {
                        emittedOutputTextDelta = true
                        emitToolRoundStates(
                            states = listOf(ApiState.Success(event.delta)),
                            markupFilter = markupFilter,
                            outputText = outputText
                        )
                    }

                    is OutputTextDoneEvent -> {
                        if (!emittedOutputTextDelta && event.text.isNotBlank()) {
                            emittedOutputTextDelta = true
                            emitToolRoundStates(
                                states = listOf(ApiState.Success(event.text)),
                                markupFilter = markupFilter,
                                outputText = outputText
                            )
                        }
                    }

                    is ResponseIncompleteEvent -> {
                        if (event.response.incompleteDetails?.reason != "max_output_tokens") {
                            errorMessage = "响应未完成：${event.response.incompleteDetails?.reason ?: "unknown"}"
                        }
                    }

                    is ResponseFailedEvent -> {
                        errorMessage = event.response.error?.message ?: event.response.status ?: "响应失败"
                    }

                    is ResponseErrorEvent -> {
                        errorMessage = event.message
                    }

                    else -> {}
                }
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: IllegalArgumentException) {
            errorMessage = error.message?.toolLimitErrorCodeOrNull() ?: throw error
        } catch (error: IOException) {
            if (!isFinalAttempt) throw error
            errorMessage = error.message ?: "provider_stream_failed"
            networkFailure = true
        }

        flushToolRoundMarkupFilter(markupFilter, outputText)

        return OpenAIResponsesNativeRound(
            networkFailure = networkFailure,
            events = events,
            errorMessage = errorMessage,
            droppedToolCallCount = argumentLimiter.droppedIdentityCount,
            lostToolCallEvidence = LostToolCallEvidence(
                leakedMarkup = markupFilter.hasSuppressedToolCallMarkup,
                providerClaimedToolCalls = events.hasFunctionCallOutputItem(),
                outputTruncated = events.hasIncompleteResponseStatus(),
                hadVisibleText = outputText.isNotBlank()
            ),
            usage = openAIResponsesUsageFromEvents(
                events = events,
                request = request,
                outputText = outputText.toString().ifBlank { events.joinToString(separator = "\n") },
                platform = platform,
                label = label
            ).also { roundUsage ->
                usageLedgerRecorder.recordActual(
                    usage = roundUsage,
                    platform = platform,
                    category = if (events.hasFunctionCallOutputItem()) UsageCategory.TOOL else UsageCategory.CHAT,
                    status = if (errorMessage != null) UsageStatus.FAILED else UsageStatus.SUCCEEDED
                )
            }
        )
    }

    private suspend fun completeChatWithOpenAIChatCompletionsNativeToolLoop(
        userMessages: List<MessageV2>,
        assistantMessages: List<List<MessageV2>>,
        platform: PlatformV2,
        memoryPrompt: String?,
        reasoningMode: ReasoningMode,
        activeToolDefinitions: List<ToolDefinition>,
        scheduledExecution: Boolean = false
    ): Flow<ApiState> = flow {
        emit(ApiState.Loading)
        val traceContext = promptTraceContext(userMessages, platform)
        val toolScope = toolLoopOrchestrator.createToolScope(
            activeToolDefinitions = activeToolDefinitions,
            initialIntent = userMessages.latestToolIntent(),
            advertisementSizer = ToolAdvertisementSizer { definitions ->
                openAIChatCompletionsToolAdapter.advertisedToolChars(definitions)
            }
        )
        val conversationSnapshot = withContext(Dispatchers.Default) {
            buildProviderConversationSnapshot(userMessages, assistantMessages, platform, scheduledExecution)
        }

        val searchDecisionExecution = executeSearchDecisionIfNeeded(
            userMessages = userMessages,
            assistantMessages = assistantMessages,
            platform = platform,
            activeToolDefinitions = activeToolDefinitions,
            runtimeContextPrompt = conversationSnapshot.runtimeContextPrompt
        )
        if (searchDecisionExecution?.finalAnswerPrompt != null) {
            emitSearchDecisionFinalStates(
                completeChatWithOpenAIChatCompletions(
                    userMessages = userMessages,
                    assistantMessages = assistantMessages,
                    platform = platform,
                    memoryPrompt = memoryPrompt,
                    reasoningMode = reasoningMode,
                    extraPrompt = searchDecisionExecution.finalAnswerPrompt,
                    conversationSnapshot = conversationSnapshot
                ),
                searchDecisionExecution.usage
            )
            return@flow
        }

        if (toolScope.definitions.isEmpty()) {
            emitProviderStatesSkippingLoading(
                completeChatByProvider(
                    userMessages,
                    assistantMessages,
                    platform,
                    memoryPrompt,
                    reasoningMode,
                    conversationSnapshot = conversationSnapshot
                )
            )
            return@flow
        }

        val prepared = withContext(Dispatchers.Default) {
            validateInlineBudgetIfNeeded(conversationSnapshot.context.turns, platform)
            val messages = buildOpenAIChatMessages(
                conversationSnapshot.context.turns,
                chatSystemPrompt(
                    platform.systemPrompt,
                    null,
                    memoryPrompt,
                    conversationSnapshot.context.summary,
                    openAINativeToolInstruction(toolScope.definitions, toolLoopOrchestrator.configuration)
                ),
                conversationSnapshot.temporalPlan
            )
            fun requestFor(mode: ReasoningMode): OpenAIChatCompletionsNativeToolRequest {
                val reasoningParameters = mapReasoningMode(platform, mode)
                val thinking = reasoningParameters.openAICompatibleThinkingType?.let { type ->
                    ChatCompletionThinkingConfig(
                        type = type,
                        clearThinking = reasoningParameters.openAICompatibleClearThinking
                    )
                }
                return OpenAIChatCompletionsNativeToolRequest(
                    model = platform.model,
                    messages = messages,
                    temperature = platform.temperature.takeIf { thinking == null },
                    topP = platform.topP.takeIf { thinking == null },
                    reasoningEffort = reasoningParameters.openAICompatibleReasoningEffort,
                    thinking = thinking,
                    streamOptions = chatCompletionStreamOptionsFor(platform)
                )
            }
            NativeToolRequestTemplates(
                user = requestFor(reasoningMode),
                low = requestFor(ReasoningMode.LOW)
            )
        }

        val config = toolLoopOrchestrator.configuration
        val continuationMessages = mutableListOf<ChatMessage>()
        val allResults = mutableListOf<ToolResult>()
        val toolUsageRecords = mutableListOf<TokenUsageRecord>()
        searchDecisionExecution?.usage?.let { usage -> toolUsageRecords += usage }
        var hasToolInteraction = false
        val toolExecutionSession = toolLoopOrchestrator.createExecutionSession(
            chatId = userMessages.approvalChatId(),
            turnKey = userMessages.memoryTurnKey(),
            supportsVisualInput = platform.supportsVisualAssetInput(),
            supportsUserInteraction = true
        )
        val roundStateMachine = ToolRoundStateMachine(toolScope.definitions)
        val maxRounds = config.maxToolRounds.coerceAtLeast(0)

        var allowedRounds = maxRounds
        var discoveryRounds = 0
        var roundIndex = 0
        var droppedToolCallInstruction: String? = null
        var lostToolCallInstruction: String? = null
        var lostToolCallRecoveries = 0
        while (roundIndex < allowedRounds) {
            roundStateMachine.updateAvailableDefinitions(
                toolExecutionSession.availableWithinBudget(toolScope.definitions)
            )
            val roundState = roundStateMachine.current
            // Nothing left to offer: the sticker phase ended, or the budget is spent. Either way, fall
            // through to the final-answer request rather than sending an empty tools array.
            if (roundState.isFinalOnly || roundState.definitions.isEmpty()) break
            val draftCheckpoint = checkpointStickerDraft(roundState.definitions)
            val round = collectOpenAIChatCompletionsNativeRound(
                request = prepared.forPolicy(roundState.reasoningPolicy).toRequest(
                    continuationMessages = continuationMessages,
                    tools = openAIChatCompletionsToolAdapter.toChatCompletionTools(roundState.definitions),
                    toolChoice = ChatCompletionToolChoice.Auto,
                    extraInstruction = mergePromptSections(
                        nativeToolScopeInstruction(roundState.definitions),
                        droppedToolCallInstruction,
                        lostToolCallInstruction,
                        stickerContinuationInstruction(allResults, roundState.allowedToolNames)
                    )
                ),
                timeoutSeconds = platform.timeout,
                platform = platform,
                label = "工具请求 ${roundIndex + 1}",
                traceContext = traceContext,
                traceStage = PromptTraceStage.toolRequest(roundIndex + 1),
                config = config
            )
            round.usage?.let { toolUsageRecords += it }
            hasToolInteraction = hasToolInteraction || openAIChatCompletionsToolAdapter.hasToolCallIntent(round.chunks)
            if (round.errorMessage != null) {
                finishStickerDraft(draftCheckpoint, emptyList())
                if (platform.toolCallStrategy == ToolCallStrategy.AUTO &&
                    !hasToolInteraction &&
                    !round.networkFailure &&
                    round.errorMessage.isNativeToolRequestRejected()
                ) {
                    val fallback = completeChatWithToolLoopFallback(
                        userMessages = userMessages,
                        assistantMessages = assistantMessages,
                        platform = platform,
                        memoryPrompt = memoryPrompt,
                        reasoningMode = reasoningMode,
                        activeToolDefinitions = activeToolDefinitions,
                        conversationSnapshot = conversationSnapshot,
                        priorSearchDecisionExecution = searchDecisionExecution
                    )
                    emitToolAggregatedProviderStates(fallback, toolUsageRecords)
                } else {
                    emit(ApiState.Error(round.errorMessage))
                    aggregateToolUsage(currentAnswerUsage = null, toolUsages = toolUsageRecords)?.let { usage ->
                        emit(ApiState.UsageUpdated(usage))
                    }
                    emit(ApiState.Done)
                }
                return@flow
            }

            val calls = toolLoopOrchestrator.boundToolCalls(
                openAIChatCompletionsToolAdapter.toolCallsFromChunks(round.chunks, config)
            )
            finishStickerDraft(draftCheckpoint, calls)
            droppedToolCallInstruction = nativeDroppedToolCallInstruction(
                executedCallCount = calls.size,
                droppedCallCount = round.droppedToolCallCount
            )
            if (calls.isEmpty()) {
                val evidence = round.lostToolCallEvidence
                // The round meant to call a tool and the call never arrived as one. Ask once for it to be
                // resent through the tool channel instead of reading this as a finished answer. The retry
                // does not spend a round, because the round produced nothing to build on.
                if (evidence.isLostToolCall && lostToolCallRecoveries < MAX_LOST_TOOL_CALL_RECOVERIES) {
                    lostToolCallRecoveries += 1
                    lostToolCallInstruction = LOST_TOOL_CALL_RECOVERY_INSTRUCTION
                    continue
                }
                // Out of retries. A leak that came with a real answer still ends the turn on that answer;
                // a leak with nothing visible behind it would otherwise be saved as a successful empty
                // message, which is the failure that looks like the app quit mid-sentence.
                if (evidence.leavesNothingToShow) {
                    emit(ApiState.Error(TOOL_CALL_CHANNEL_LOST))
                }
                val usage = if (hasToolInteraction || searchDecisionExecution?.usage != null) {
                    aggregateToolUsage(round.usage, toolUsageRecords)
                } else {
                    round.usage
                }
                usage?.let { usage ->
                    emit(ApiState.UsageUpdated(usage))
                }
                emit(ApiState.Done)
                return@flow
            }
            hasToolInteraction = true
            lostToolCallInstruction = null

            val results = toolLoopOrchestrator.executeScopedToolCalls(
                calls = calls,
                scope = toolScope,
                allowedToolNames = roundState.allowedToolNames,
                executionSession = toolExecutionSession
            ) { progress -> emit(progress) }
            allResults += results
            emitPresentationArtifacts(results)
            toolLoopOrchestrator.sourceMetadata(allResults)
                .dedupeMessageSources()
                .takeIf { it.isNotEmpty() }?.let { sources ->
                    emit(ApiState.SourcesUpdated(sources))
                }
            val roundContinuation = openAIChatCompletionsToolAdapter.continuationMessages(
                calls = calls,
                results = results,
                config = config,
                reasoningContent = round.reasoningContent.takeIf {
                    platform.model.contains("deepseek", ignoreCase = true) || platform.requestClientType == ClientType.GLM
                }
            )
            roundStateMachine.onToolResults(results)
            if (roundStateMachine.current.canDropStickerHistory) {
                continuationMessages.clear()
            }
            continuationMessages += roundContinuation
            if (results.hasSuccessfulToolDiscovery() &&
                discoveryRounds < toolScope.maxDiscoveryRounds
            ) {
                allowedRounds += 1
                discoveryRounds += 1
            }
            roundIndex += 1
            if (roundStateMachine.current.isFinalOnly) break
        }

        if (continuationMessages.isEmpty()) {
            emitProviderStatesSkippingLoading(
                completeChatWithOpenAIChatCompletions(
                    userMessages,
                    assistantMessages,
                    platform,
                    memoryPrompt,
                    reasoningMode,
                    conversationSnapshot = conversationSnapshot
                )
            )
            return@flow
        }

        val finalToolDefinitions = toolScope.definitions.declaredForFinalAnswer(allResults)
        val finalRound = collectOpenAIChatCompletionsNativeRound(
            request = prepared.user.toRequest(
                continuationMessages = continuationMessages,
                tools = finalToolDefinitions
                    .takeIf { platform.requestClientType != ClientType.GLM && it.isNotEmpty() }
                    ?.let { definitions -> openAIChatCompletionsToolAdapter.toChatCompletionTools(definitions) },
                toolChoice = ChatCompletionToolChoice.None.takeIf {
                    platform.requestClientType != ClientType.GLM && finalToolDefinitions.isNotEmpty()
                },
                extraInstruction = nativeFinalToolInstruction(allResults)
            ),
            timeoutSeconds = platform.timeout,
            platform = platform,
            label = "工具最终回答",
            traceContext = traceContext,
            traceStage = PromptTraceStage.TOOL_FINAL_ANSWER,
            config = config
        )
        finalRound.usage?.let { toolUsageRecords += it }
        finalRound.errorMessage?.let { message ->
            emit(ApiState.Error(message))
        }
        emitLostToolCallIfSilent(finalRound.errorMessage, finalRound.lostToolCallEvidence)
        aggregateToolUsage(finalRound.usage, toolUsageRecords)?.let { usage ->
            emit(ApiState.UsageUpdated(usage))
        }
        emit(ApiState.Done)
    }.catch { e ->
        if (e is CancellationException) throw e
        emit(ApiState.Error(e.message ?: "未知错误"))
        emit(ApiState.Done)
    }

    private suspend fun kotlinx.coroutines.flow.FlowCollector<ApiState>.collectOpenAIChatCompletionsNativeRound(
        request: ChatCompletionRequest,
        timeoutSeconds: Int,
        platform: PlatformV2,
        label: String,
        traceContext: PromptTraceContext,
        traceStage: String,
        config: ToolLoopConfig
    ): OpenAIChatCompletionsNativeRound {
        val continued = withOutputContinuation(
            initialRequest = request,
            nextRequest = { initial, text, thoughts -> initial.continueOutput(text, thoughts) }
        ) { currentRequest ->
            val round = withChatNetworkReconnect { isFinalAttempt ->
                collectOpenAIChatCompletionsNativeRoundAttempt(currentRequest, timeoutSeconds, platform, label, traceContext, traceStage, config, isFinalAttempt)
            }
            OutputContinuationRound(
                value = round,
                truncated = round.lostToolCallEvidence.outputTruncated,
                usage = round.usage,
                errorMessage = round.errorMessage,
                hasToolCalls = openAIChatCompletionsToolAdapter.hasToolCallIntent(round.chunks) ||
                    round.lostToolCallEvidence.leakedMarkup
            )
        }
        return continued.value.copy(usage = continued.usage, errorMessage = continued.errorMessage)
    }

    private suspend fun kotlinx.coroutines.flow.FlowCollector<ApiState>.collectOpenAIChatCompletionsNativeRoundAttempt(
        request: ChatCompletionRequest,
        timeoutSeconds: Int,
        platform: PlatformV2,
        label: String,
        traceContext: PromptTraceContext,
        traceStage: String,
        config: ToolLoopConfig,
        isFinalAttempt: Boolean
    ): OpenAIChatCompletionsNativeRound {
        val chunks = mutableListOf<ChatCompletionChunk>()
        var networkFailure = false
        val argumentLimiter = ToolArgumentStreamLimiter(
            maxArgumentChars = config.maxToolArgumentChars,
            maxCallIdentities = config.maxToolCallsPerRound
        )
        var errorMessage: String? = null
        val outputText = StringBuilder()
        val reasoningParser = ReasoningStreamParser()
        val markupFilter = LeakedToolCallMarkupFilter()
        recordSystemPrompt(traceContext, traceStage, request.systemPromptText())

        try {
            openAIAPI.streamChatCompletion(request, timeoutSeconds, platform.providerEndpoint(traceContext.chatId)).collect { chunk ->
                chunks += chunk
                chunk.choices.orEmpty().forEach { choice ->
                    choice.delta.toolCalls.orEmpty().forEachIndexed { position, call ->
                        val identity = choice.index to (call.index ?: position)
                        if (argumentLimiter.register(identity)) {
                            call.function?.arguments?.let { fragment ->
                                argumentLimiter.append(identity, fragment)
                            }
                        }
                    }
                }
                when {
                    chunk.error != null -> errorMessage = chunk.error.message

                    else -> chunk.choices.orEmpty().forEach { choice ->
                        if (choice.delta.role == "assistant" && choice.delta.content.isNullOrBlank()) {
                            emit(ApiState.ResponseStarted)
                        }
                        emitToolRoundStates(
                            states = reasoningParser.append(
                                contentChunk = choice.delta.content,
                                reasoningChunk = choice.delta.reasoningText
                            ),
                            markupFilter = markupFilter,
                            outputText = outputText
                        )
                    }
                }
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: IllegalArgumentException) {
            errorMessage = error.message?.toolLimitErrorCodeOrNull() ?: throw error
        } catch (error: IOException) {
            if (!isFinalAttempt) throw error
            errorMessage = error.message ?: "provider_stream_failed"
            networkFailure = true
        }

        emitToolRoundStates(reasoningParser.flush(), markupFilter, outputText)
        flushToolRoundMarkupFilter(markupFilter, outputText)

        return OpenAIChatCompletionsNativeRound(
            networkFailure = networkFailure,
            chunks = chunks,
            errorMessage = errorMessage,
            reasoningContent = chunks.toolContinuationReasoning(),
            droppedToolCallCount = argumentLimiter.droppedIdentityCount,
            lostToolCallEvidence = LostToolCallEvidence(
                leakedMarkup = markupFilter.hasSuppressedToolCallMarkup,
                providerClaimedToolCalls = chunks.hasFinishReason(OPENAI_FINISH_REASON_TOOL_CALLS),
                outputTruncated = chunks.hasFinishReason(OPENAI_FINISH_REASON_LENGTH),
                hadVisibleText = outputText.isNotBlank()
            ),
            usage = openAIChatUsageFromChunks(
                chunks = chunks,
                request = request,
                outputText = outputText.toString().ifBlank { chunks.joinToString(separator = "\n") },
                platform = platform,
                label = label
            ).also { roundUsage ->
                usageLedgerRecorder.recordActual(
                    usage = roundUsage,
                    platform = platform,
                    category = if (chunks.hasFinishReason(OPENAI_FINISH_REASON_TOOL_CALLS)) UsageCategory.TOOL else UsageCategory.CHAT,
                    status = if (errorMessage != null) UsageStatus.FAILED else UsageStatus.SUCCEEDED
                )
            }
        )
    }

    /**
     * Streams one round's states to the UI, diverting any leaked tool-call markup out of the visible text.
     *
     * [outputText] tracks what the user actually sees, since it feeds the token-usage estimate — counting
     * suppressed markup there would bill the user for text that was never shown.
     */
    private suspend fun kotlinx.coroutines.flow.FlowCollector<ApiState>.emitToolRoundStates(
        states: List<ApiState>,
        markupFilter: LeakedToolCallMarkupFilter,
        outputText: StringBuilder
    ) {
        states.forEach { state ->
            val visibleStates = if (state is ApiState.Success) {
                markupFilter.append(state.textChunk)
            } else {
                listOf(state)
            }
            visibleStates.forEach { visible ->
                if (visible is ApiState.Success) outputText.append(visible.textChunk)
                emit(visible)
            }
        }
    }

    /** Releases the tail the filter held back in case a sentinel was split across chunks. */
    private suspend fun kotlinx.coroutines.flow.FlowCollector<ApiState>.flushToolRoundMarkupFilter(
        markupFilter: LeakedToolCallMarkupFilter,
        outputText: StringBuilder
    ) {
        markupFilter.flush().forEach { visible ->
            if (visible is ApiState.Success) outputText.append(visible.textChunk)
            emit(visible)
        }
    }

    /**
     * Reports a final-answer round that wanted a tool, got none, and wrote nothing readable.
     *
     * The final round is not retried the way the tool rounds are. It is sent with `tool_choice: none` on
     * purpose, so telling the model to reissue its call through a channel this request has closed would be
     * incoherent — and the situations that reach here are the ones where there is genuinely nothing left to
     * offer: the round budget, the call budget, or the room to carry another result is gone. What was missing
     * is only that the turn ended in silence, saved as a success.
     *
     * Skipped when the round already failed, so one round never reports two errors.
     */
    private suspend fun kotlinx.coroutines.flow.FlowCollector<ApiState>.emitLostToolCallIfSilent(
        errorMessage: String?,
        evidence: LostToolCallEvidence
    ) {
        if (errorMessage == null && evidence.leavesNothingToShow) {
            emit(ApiState.Error(TOOL_CALL_CHANNEL_LOST))
        }
    }

    private suspend fun completeChatWithAnthropicNativeToolLoop(
        userMessages: List<MessageV2>,
        assistantMessages: List<List<MessageV2>>,
        platform: PlatformV2,
        memoryPrompt: String?,
        reasoningMode: ReasoningMode,
        activeToolDefinitions: List<ToolDefinition>,
        scheduledExecution: Boolean = false
    ): Flow<ApiState> = flow {
        emit(ApiState.Loading)
        val traceContext = promptTraceContext(userMessages, platform)
        val toolScope = toolLoopOrchestrator.createToolScope(
            activeToolDefinitions = activeToolDefinitions,
            initialIntent = userMessages.latestToolIntent(),
            advertisementSizer = ToolAdvertisementSizer { definitions ->
                anthropicNativeToolAdapter.advertisedToolChars(definitions)
            }
        )
        val conversationSnapshot = withContext(Dispatchers.Default) {
            buildProviderConversationSnapshot(userMessages, assistantMessages, platform, scheduledExecution)
        }

        val searchDecisionExecution = executeSearchDecisionIfNeeded(
            userMessages = userMessages,
            assistantMessages = assistantMessages,
            platform = platform,
            activeToolDefinitions = activeToolDefinitions,
            runtimeContextPrompt = conversationSnapshot.runtimeContextPrompt
        )
        if (searchDecisionExecution?.finalAnswerPrompt != null) {
            emitSearchDecisionFinalStates(
                completeChatWithAnthropic(
                    userMessages = userMessages,
                    assistantMessages = assistantMessages,
                    platform = platform,
                    memoryPrompt = memoryPrompt,
                    reasoningMode = reasoningMode,
                    extraPrompt = searchDecisionExecution.finalAnswerPrompt,
                    conversationSnapshot = conversationSnapshot
                ),
                searchDecisionExecution.usage
            )
            return@flow
        }

        if (toolScope.definitions.isEmpty()) {
            emitProviderStatesSkippingLoading(
                completeChatByProvider(
                    userMessages,
                    assistantMessages,
                    platform,
                    memoryPrompt,
                    reasoningMode,
                    conversationSnapshot = conversationSnapshot
                )
            )
            return@flow
        }

        val prepared = withContext(Dispatchers.Default) {
            val messages = buildAnthropicInputMessages(
                conversationSnapshot.context.turns,
                platform.uid,
                conversationSnapshot.temporalPlan
            )
            val systemPrompt = chatSystemPrompt(
                platform.systemPrompt,
                null,
                memoryPrompt,
                conversationSnapshot.context.summary,
                openAINativeToolInstruction(toolScope.definitions, toolLoopOrchestrator.configuration)
            )
            fun requestFor(mode: ReasoningMode): AnthropicNativeToolRequest {
                val reasoningParameters = mapReasoningMode(platform, mode)
                return AnthropicNativeToolRequest(
                    model = platform.model,
                    messages = messages,
                    maxTokens = reasoningParameters.anthropicMaxTokens ?: 4096,
                    systemPrompt = systemPrompt,
                    temperature = if (reasoningParameters.hasExplicitReasoning) null else platform.temperature,
                    topP = if (reasoningParameters.hasExplicitReasoning) null else platform.topP,
                    thinking = reasoningParameters.anthropicBudgetTokens?.let { budgetTokens ->
                        ThinkingConfig(
                            type = "enabled",
                            budgetTokens = budgetTokens
                        )
                    }
                )
            }
            NativeToolRequestTemplates(
                user = requestFor(reasoningMode),
                low = requestFor(ReasoningMode.LOW)
            )
        }

        val config = toolLoopOrchestrator.configuration
        val continuationMessages = mutableListOf<InputMessage>()
        val allResults = mutableListOf<ToolResult>()
        val toolUsageRecords = mutableListOf<TokenUsageRecord>()
        searchDecisionExecution?.usage?.let { usage -> toolUsageRecords += usage }
        var hasToolInteraction = false
        val toolExecutionSession = toolLoopOrchestrator.createExecutionSession(
            chatId = userMessages.approvalChatId(),
            turnKey = userMessages.memoryTurnKey(),
            supportsVisualInput = platform.supportsVisualAssetInput(),
            supportsUserInteraction = true
        )
        val roundStateMachine = ToolRoundStateMachine(toolScope.definitions)
        val maxRounds = config.maxToolRounds.coerceAtLeast(0)

        var allowedRounds = maxRounds
        var discoveryRounds = 0
        var roundIndex = 0
        var droppedToolCallInstruction: String? = null
        var lostToolCallInstruction: String? = null
        var lostToolCallRecoveries = 0
        while (roundIndex < allowedRounds) {
            roundStateMachine.updateAvailableDefinitions(
                toolExecutionSession.availableWithinBudget(toolScope.definitions)
            )
            val roundState = roundStateMachine.current
            // Nothing left to offer: the sticker phase ended, or the budget is spent. Either way, fall
            // through to the final-answer request rather than sending an empty tools array.
            if (roundState.isFinalOnly || roundState.definitions.isEmpty()) break
            val draftCheckpoint = checkpointStickerDraft(roundState.definitions)
            val round = collectAnthropicNativeRound(
                request = prepared.forPolicy(roundState.reasoningPolicy).toRequest(
                    continuationMessages = continuationMessages,
                    tools = anthropicNativeToolAdapter.toAnthropicTools(roundState.definitions),
                    toolChoice = AnthropicToolChoice.Auto,
                    extraInstruction = mergePromptSections(
                        nativeToolScopeInstruction(roundState.definitions),
                        droppedToolCallInstruction,
                        lostToolCallInstruction,
                        stickerContinuationInstruction(allResults, roundState.allowedToolNames)
                    )
                ),
                timeoutSeconds = platform.timeout,
                platform = platform,
                label = "工具请求 ${roundIndex + 1}",
                traceContext = traceContext,
                traceStage = PromptTraceStage.toolRequest(roundIndex + 1),
                config = config
            )
            round.usage?.let { toolUsageRecords += it }
            hasToolInteraction = hasToolInteraction || anthropicNativeToolAdapter.hasToolCallIntent(round.chunks)
            if (round.errorMessage != null) {
                finishStickerDraft(draftCheckpoint, emptyList())
                if (platform.toolCallStrategy == ToolCallStrategy.AUTO &&
                    !hasToolInteraction &&
                    !round.networkFailure &&
                    round.errorMessage.isNativeToolRequestRejected()
                ) {
                    val fallback = completeChatWithToolLoopFallback(
                        userMessages = userMessages,
                        assistantMessages = assistantMessages,
                        platform = platform,
                        memoryPrompt = memoryPrompt,
                        reasoningMode = reasoningMode,
                        activeToolDefinitions = activeToolDefinitions,
                        conversationSnapshot = conversationSnapshot,
                        priorSearchDecisionExecution = searchDecisionExecution
                    )
                    emitToolAggregatedProviderStates(fallback, toolUsageRecords)
                } else {
                    emit(ApiState.Error(round.errorMessage))
                    aggregateToolUsage(currentAnswerUsage = null, toolUsages = toolUsageRecords)?.let { usage ->
                        emit(ApiState.UsageUpdated(usage))
                    }
                    emit(ApiState.Done)
                }
                return@flow
            }

            val calls = toolLoopOrchestrator.boundToolCalls(
                anthropicNativeToolAdapter.toolCallsFromChunks(round.chunks, config)
            )
            finishStickerDraft(draftCheckpoint, calls)
            droppedToolCallInstruction = nativeDroppedToolCallInstruction(
                executedCallCount = calls.size,
                droppedCallCount = round.droppedToolCallCount
            )
            if (calls.isEmpty()) {
                val evidence = round.lostToolCallEvidence
                // The round meant to call a tool and the call never arrived as one. Ask once for it to be
                // resent through the tool channel rather than reading this as a finished answer. The retry
                // does not spend a round, because the round produced nothing to build on.
                if (evidence.isLostToolCall && lostToolCallRecoveries < MAX_LOST_TOOL_CALL_RECOVERIES) {
                    lostToolCallRecoveries += 1
                    lostToolCallInstruction = LOST_TOOL_CALL_RECOVERY_INSTRUCTION
                    continue
                }
                // Out of retries. A leak that came with a real answer still ends the turn on that answer;
                // a leak with nothing visible behind it would otherwise be saved as a successful empty
                // message, which is the failure that looks like the app quit mid-sentence.
                if (evidence.leavesNothingToShow) {
                    emit(ApiState.Error(TOOL_CALL_CHANNEL_LOST))
                }
                val usage = if (hasToolInteraction || searchDecisionExecution?.usage != null) {
                    aggregateToolUsage(round.usage, toolUsageRecords)
                } else {
                    round.usage
                }
                usage?.let { usage ->
                    emit(ApiState.UsageUpdated(usage))
                }
                emit(ApiState.Done)
                return@flow
            }
            hasToolInteraction = true
            lostToolCallInstruction = null

            val results = toolLoopOrchestrator.executeScopedToolCalls(
                calls = calls,
                scope = toolScope,
                allowedToolNames = roundState.allowedToolNames,
                executionSession = toolExecutionSession
            ) { progress -> emit(progress) }
            allResults += results
            emitPresentationArtifacts(results)
            toolLoopOrchestrator.sourceMetadata(allResults)
                .dedupeMessageSources()
                .takeIf { it.isNotEmpty() }?.let { sources ->
                    emit(ApiState.SourcesUpdated(sources))
                }
            val roundContinuation = anthropicNativeToolAdapter.continuationMessages(calls, results, config)
            roundStateMachine.onToolResults(results)
            if (roundStateMachine.current.canDropStickerHistory) {
                continuationMessages.clear()
            }
            continuationMessages += roundContinuation
            if (results.hasSuccessfulToolDiscovery() &&
                discoveryRounds < toolScope.maxDiscoveryRounds
            ) {
                allowedRounds += 1
                discoveryRounds += 1
            }
            roundIndex += 1
            if (roundStateMachine.current.isFinalOnly) break
        }

        if (continuationMessages.isEmpty()) {
            emitProviderStatesSkippingLoading(
                completeChatWithAnthropic(
                    userMessages,
                    assistantMessages,
                    platform,
                    memoryPrompt,
                    reasoningMode,
                    conversationSnapshot = conversationSnapshot
                )
            )
            return@flow
        }

        val finalToolDefinitions = toolScope.definitions.declaredForFinalAnswer(allResults)
        val finalRound = collectAnthropicNativeRound(
            request = prepared.user.toRequest(
                continuationMessages = continuationMessages,
                tools = finalToolDefinitions
                    .takeIf { definitions -> definitions.isNotEmpty() }
                    ?.let { definitions -> anthropicNativeToolAdapter.toAnthropicTools(definitions) },
                toolChoice = AnthropicToolChoice.None.takeIf { finalToolDefinitions.isNotEmpty() },
                extraInstruction = nativeFinalToolInstruction(allResults)
            ),
            timeoutSeconds = platform.timeout,
            platform = platform,
            label = "工具最终回答",
            traceContext = traceContext,
            traceStage = PromptTraceStage.TOOL_FINAL_ANSWER,
            config = config
        )
        finalRound.usage?.let { toolUsageRecords += it }
        finalRound.errorMessage?.let { message ->
            emit(ApiState.Error(message))
        }
        emitLostToolCallIfSilent(finalRound.errorMessage, finalRound.lostToolCallEvidence)
        aggregateToolUsage(finalRound.usage, toolUsageRecords)?.let { usage ->
            emit(ApiState.UsageUpdated(usage))
        }
        emit(ApiState.Done)
    }.catch { e ->
        if (e is CancellationException) throw e
        emit(ApiState.Error(e.message ?: "未知错误"))
        emit(ApiState.Done)
    }

    private suspend fun kotlinx.coroutines.flow.FlowCollector<ApiState>.collectAnthropicNativeRound(
        request: MessageRequest,
        timeoutSeconds: Int,
        platform: PlatformV2,
        label: String,
        traceContext: PromptTraceContext,
        traceStage: String,
        config: ToolLoopConfig
    ): AnthropicNativeRound {
        val continued = withOutputContinuation(
            initialRequest = request,
            nextRequest = { initial, text, _ -> initial.continueOutput(text) }
        ) { currentRequest ->
            val round = withChatNetworkReconnect { isFinalAttempt ->
                collectAnthropicNativeRoundAttempt(currentRequest, timeoutSeconds, platform, label, traceContext, traceStage, config, isFinalAttempt)
            }
            OutputContinuationRound(
                value = round,
                truncated = round.lostToolCallEvidence.outputTruncated,
                usage = round.usage,
                errorMessage = round.errorMessage,
                hasToolCalls = anthropicNativeToolAdapter.hasToolCallIntent(round.chunks) ||
                    round.lostToolCallEvidence.leakedMarkup
            )
        }
        return continued.value.copy(usage = continued.usage, errorMessage = continued.errorMessage)
    }

    private suspend fun kotlinx.coroutines.flow.FlowCollector<ApiState>.collectAnthropicNativeRoundAttempt(
        request: MessageRequest,
        timeoutSeconds: Int,
        platform: PlatformV2,
        label: String,
        traceContext: PromptTraceContext,
        traceStage: String,
        config: ToolLoopConfig,
        isFinalAttempt: Boolean
    ): AnthropicNativeRound {
        val chunks = mutableListOf<MessageResponseChunk>()
        var networkFailure = false
        val argumentLimiter = ToolArgumentStreamLimiter(
            maxArgumentChars = config.maxToolArgumentChars,
            maxCallIdentities = config.maxToolCallsPerRound
        )
        var errorMessage: String? = null
        val outputText = StringBuilder()
        val markupFilter = LeakedToolCallMarkupFilter()
        recordSystemPrompt(traceContext, traceStage, request.systemPrompt)

        try {
            anthropicAPI.streamChatMessage(request, timeoutSeconds, platform.providerEndpoint(traceContext.chatId)).collect { chunk ->
                chunks += chunk
                when (chunk) {
                    is ContentStartResponseChunk -> if (chunk.contentBlock.type == ContentBlockType.TOOL_USE) {
                        argumentLimiter.checkComplete(chunk.index, chunk.contentBlock.input?.toString() ?: "{}")
                    }
                    is ContentDeltaResponseChunk -> if (chunk.delta.type == ContentBlockType.INPUT_JSON_DELTA) {
                        chunk.delta.partialJson?.let { fragment ->
                            argumentLimiter.append(chunk.index, fragment)
                        }
                    }
                    else -> {}
                }
                chunk.thinkingStateOrNull()?.let { emit(it) }
                when (chunk) {
                    is MessageStartResponseChunk -> emit(ApiState.ResponseStarted)
                    is ContentDeltaResponseChunk -> if (chunk.delta.type == ContentBlockType.DELTA) {
                        chunk.delta.text?.let { text ->
                            emitToolRoundStates(
                                states = listOf(ApiState.Success(text)),
                                markupFilter = markupFilter,
                                outputText = outputText
                            )
                        }
                    }

                    is ErrorResponseChunk -> {
                        errorMessage = chunk.error.message
                    }

                    else -> {}
                }
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: IllegalArgumentException) {
            errorMessage = error.message?.toolLimitErrorCodeOrNull() ?: throw error
        } catch (error: IOException) {
            if (!isFinalAttempt) throw error
            errorMessage = error.message ?: "provider_stream_failed"
            networkFailure = true
        }

        flushToolRoundMarkupFilter(markupFilter, outputText)

        return AnthropicNativeRound(
            networkFailure = networkFailure,
            chunks = chunks,
            errorMessage = errorMessage,
            droppedToolCallCount = argumentLimiter.droppedIdentityCount,
            lostToolCallEvidence = LostToolCallEvidence(
                leakedMarkup = markupFilter.hasSuppressedToolCallMarkup,
                providerClaimedToolCalls = chunks.hasStopReason(StopReason.TOOL_USE),
                outputTruncated = chunks.hasStopReason(StopReason.MAX_TOKENS),
                hadVisibleText = outputText.isNotBlank()
            ),
            usage = anthropicUsageFromChunks(
                chunks = chunks,
                request = request,
                outputText = outputText.toString().ifBlank { chunks.joinToString(separator = "\n") },
                platform = platform,
                label = label
            ).also { roundUsage ->
                usageLedgerRecorder.recordActual(
                    usage = roundUsage,
                    platform = platform,
                    category = if (chunks.hasStopReason(StopReason.TOOL_USE)) UsageCategory.TOOL else UsageCategory.CHAT,
                    status = if (errorMessage != null) UsageStatus.FAILED else UsageStatus.SUCCEEDED
                )
            }
        )
    }

    private suspend fun completeChatWithGoogleNativeToolLoop(
        userMessages: List<MessageV2>,
        assistantMessages: List<List<MessageV2>>,
        platform: PlatformV2,
        memoryPrompt: String?,
        reasoningMode: ReasoningMode,
        activeToolDefinitions: List<ToolDefinition>,
        scheduledExecution: Boolean = false
    ): Flow<ApiState> = flow {
        emit(ApiState.Loading)
        val traceContext = promptTraceContext(userMessages, platform)
        val toolScope = toolLoopOrchestrator.createToolScope(
            activeToolDefinitions = activeToolDefinitions,
            initialIntent = userMessages.latestToolIntent(),
            advertisementSizer = ToolAdvertisementSizer { definitions ->
                googleNativeToolAdapter.advertisedToolChars(definitions)
            }
        )
        val conversationSnapshot = withContext(Dispatchers.Default) {
            buildProviderConversationSnapshot(userMessages, assistantMessages, platform, scheduledExecution)
        }

        val searchDecisionExecution = executeSearchDecisionIfNeeded(
            userMessages = userMessages,
            assistantMessages = assistantMessages,
            platform = platform,
            activeToolDefinitions = activeToolDefinitions,
            runtimeContextPrompt = conversationSnapshot.runtimeContextPrompt
        )
        if (searchDecisionExecution?.finalAnswerPrompt != null) {
            emitSearchDecisionFinalStates(
                completeChatWithGoogle(
                    userMessages = userMessages,
                    assistantMessages = assistantMessages,
                    platform = platform,
                    memoryPrompt = memoryPrompt,
                    reasoningMode = reasoningMode,
                    extraPrompt = searchDecisionExecution.finalAnswerPrompt,
                    conversationSnapshot = conversationSnapshot
                ),
                searchDecisionExecution.usage
            )
            return@flow
        }

        if (toolScope.definitions.isEmpty()) {
            emitProviderStatesSkippingLoading(
                completeChatByProvider(
                    userMessages,
                    assistantMessages,
                    platform,
                    memoryPrompt,
                    reasoningMode,
                    conversationSnapshot = conversationSnapshot
                )
            )
            return@flow
        }

        val prepared = withContext(Dispatchers.Default) {
            val contents = buildGoogleContents(
                conversationSnapshot.context.turns,
                platform.uid,
                conversationSnapshot.temporalPlan
            )
            val systemInstruction = chatSystemPrompt(
                platform.systemPrompt,
                null,
                memoryPrompt,
                conversationSnapshot.context.summary,
                openAINativeToolInstruction(toolScope.definitions, toolLoopOrchestrator.configuration)
            )?.let { prompt ->
                Content(parts = listOf(Part.text(prompt)))
            }
            fun requestFor(mode: ReasoningMode): GoogleNativeToolRequest {
                val reasoningParameters = mapReasoningMode(platform, mode)
                return GoogleNativeToolRequest(
                    contents = contents,
                    generationConfig = GenerationConfig(
                        temperature = platform.temperature,
                        topP = platform.topP,
                        thinkingConfig = reasoningParameters.googleThinkingBudget?.let { thinkingBudget ->
                            cn.nabr.chatwithchat.data.dto.google.request.ThinkingConfig(
                                thinkingBudget = thinkingBudget,
                                includeThoughts = reasoningParameters.googleIncludeThoughts ?: false
                            )
                        }
                    ),
                    systemInstruction = systemInstruction
                )
            }
            NativeToolRequestTemplates(
                user = requestFor(reasoningMode),
                low = requestFor(ReasoningMode.LOW)
            )
        }

        val config = toolLoopOrchestrator.configuration
        val continuationContents = mutableListOf<Content>()
        val allResults = mutableListOf<ToolResult>()
        val toolUsageRecords = mutableListOf<TokenUsageRecord>()
        searchDecisionExecution?.usage?.let { usage -> toolUsageRecords += usage }
        var hasToolInteraction = false
        val toolExecutionSession = toolLoopOrchestrator.createExecutionSession(
            chatId = userMessages.approvalChatId(),
            turnKey = userMessages.memoryTurnKey(),
            supportsVisualInput = platform.supportsVisualAssetInput(),
            supportsUserInteraction = true
        )
        val roundStateMachine = ToolRoundStateMachine(toolScope.definitions)
        val maxRounds = config.maxToolRounds.coerceAtLeast(0)

        var allowedRounds = maxRounds
        var discoveryRounds = 0
        var roundIndex = 0
        var droppedToolCallInstruction: String? = null
        var lostToolCallInstruction: String? = null
        var lostToolCallRecoveries = 0
        while (roundIndex < allowedRounds) {
            roundStateMachine.updateAvailableDefinitions(
                toolExecutionSession.availableWithinBudget(toolScope.definitions)
            )
            val roundState = roundStateMachine.current
            // Nothing left to offer: the sticker phase ended, or the budget is spent. Either way, fall
            // through to the final-answer request rather than sending an empty tools array.
            if (roundState.isFinalOnly || roundState.definitions.isEmpty()) break
            val draftCheckpoint = checkpointStickerDraft(roundState.definitions)
            val round = collectGoogleNativeRound(
                request = prepared.forPolicy(roundState.reasoningPolicy).toRequest(
                    continuationContents = continuationContents,
                    tools = googleNativeToolAdapter.toGoogleTools(roundState.definitions),
                    toolConfig = GoogleToolConfig.Auto,
                    extraInstruction = mergePromptSections(
                        nativeToolScopeInstruction(roundState.definitions),
                        droppedToolCallInstruction,
                        lostToolCallInstruction,
                        stickerContinuationInstruction(allResults, roundState.allowedToolNames)
                    )
                ),
                model = platform.model,
                timeoutSeconds = platform.timeout,
                platform = platform,
                label = "工具请求 ${roundIndex + 1}",
                traceContext = traceContext,
                traceStage = PromptTraceStage.toolRequest(roundIndex + 1),
                config = config
            )
            round.usage?.let { toolUsageRecords += it }
            hasToolInteraction = hasToolInteraction || googleNativeToolAdapter.hasToolCallIntent(round.responses)
            if (round.errorMessage != null) {
                finishStickerDraft(draftCheckpoint, emptyList())
                if (platform.toolCallStrategy == ToolCallStrategy.AUTO &&
                    !hasToolInteraction &&
                    !round.networkFailure &&
                    round.errorMessage.isNativeToolRequestRejected()
                ) {
                    val fallback = completeChatWithToolLoopFallback(
                        userMessages = userMessages,
                        assistantMessages = assistantMessages,
                        platform = platform,
                        memoryPrompt = memoryPrompt,
                        reasoningMode = reasoningMode,
                        activeToolDefinitions = activeToolDefinitions,
                        conversationSnapshot = conversationSnapshot,
                        priorSearchDecisionExecution = searchDecisionExecution
                    )
                    emitToolAggregatedProviderStates(fallback, toolUsageRecords)
                } else {
                    emit(ApiState.Error(round.errorMessage))
                    aggregateToolUsage(currentAnswerUsage = null, toolUsages = toolUsageRecords)?.let { usage ->
                        emit(ApiState.UsageUpdated(usage))
                    }
                    emit(ApiState.Done)
                }
                return@flow
            }

            val calls = toolLoopOrchestrator.boundToolCalls(
                googleNativeToolAdapter.toolCallsFromResponses(round.responses, config)
            )
            finishStickerDraft(draftCheckpoint, calls)
            droppedToolCallInstruction = nativeDroppedToolCallInstruction(
                executedCallCount = calls.size,
                droppedCallCount = round.droppedToolCallCount
            )
            if (calls.isEmpty()) {
                val evidence = round.lostToolCallEvidence
                // The round meant to call a tool and the call never arrived as one. Ask once for it to be
                // resent through the tool channel rather than reading this as a finished answer. The retry
                // does not spend a round, because the round produced nothing to build on.
                if (evidence.isLostToolCall && lostToolCallRecoveries < MAX_LOST_TOOL_CALL_RECOVERIES) {
                    lostToolCallRecoveries += 1
                    lostToolCallInstruction = LOST_TOOL_CALL_RECOVERY_INSTRUCTION
                    continue
                }
                // Out of retries. A leak that came with a real answer still ends the turn on that answer;
                // a leak with nothing visible behind it would otherwise be saved as a successful empty
                // message, which is the failure that looks like the app quit mid-sentence.
                if (evidence.leavesNothingToShow) {
                    emit(ApiState.Error(TOOL_CALL_CHANNEL_LOST))
                }
                val usage = if (hasToolInteraction || searchDecisionExecution?.usage != null) {
                    aggregateToolUsage(round.usage, toolUsageRecords)
                } else {
                    round.usage
                }
                usage?.let { usage ->
                    emit(ApiState.UsageUpdated(usage))
                }
                emit(ApiState.Done)
                return@flow
            }
            hasToolInteraction = true
            lostToolCallInstruction = null

            val results = toolLoopOrchestrator.executeScopedToolCalls(
                calls = calls,
                scope = toolScope,
                allowedToolNames = roundState.allowedToolNames,
                executionSession = toolExecutionSession
            ) { progress -> emit(progress) }
            allResults += results
            emitPresentationArtifacts(results)
            toolLoopOrchestrator.sourceMetadata(allResults)
                .dedupeMessageSources()
                .takeIf { it.isNotEmpty() }?.let { sources ->
                    emit(ApiState.SourcesUpdated(sources))
                }
            val roundContinuation = googleNativeToolAdapter.continuationContents(calls, results, config)
            roundStateMachine.onToolResults(results)
            if (roundStateMachine.current.canDropStickerHistory) {
                continuationContents.clear()
            }
            continuationContents += roundContinuation
            if (results.hasSuccessfulToolDiscovery() &&
                discoveryRounds < toolScope.maxDiscoveryRounds
            ) {
                allowedRounds += 1
                discoveryRounds += 1
            }
            roundIndex += 1
            if (roundStateMachine.current.isFinalOnly) break
        }

        if (continuationContents.isEmpty()) {
            emitProviderStatesSkippingLoading(
                completeChatWithGoogle(
                    userMessages,
                    assistantMessages,
                    platform,
                    memoryPrompt,
                    reasoningMode,
                    conversationSnapshot = conversationSnapshot
                )
            )
            return@flow
        }

        val finalToolDefinitions = toolScope.definitions.declaredForFinalAnswer(allResults)
        val finalRound = collectGoogleNativeRound(
            request = prepared.user.toRequest(
                continuationContents = continuationContents,
                tools = finalToolDefinitions
                    .takeIf { definitions -> definitions.isNotEmpty() }
                    ?.let { definitions -> googleNativeToolAdapter.toGoogleTools(definitions) },
                toolConfig = GoogleToolConfig.None.takeIf { finalToolDefinitions.isNotEmpty() },
                extraInstruction = nativeFinalToolInstruction(allResults)
            ),
            model = platform.model,
            timeoutSeconds = platform.timeout,
            platform = platform,
            label = "工具最终回答",
            traceContext = traceContext,
            traceStage = PromptTraceStage.TOOL_FINAL_ANSWER,
            config = config
        )
        finalRound.usage?.let { toolUsageRecords += it }
        finalRound.errorMessage?.let { message ->
            emit(ApiState.Error(message))
        }
        emitLostToolCallIfSilent(finalRound.errorMessage, finalRound.lostToolCallEvidence)
        aggregateToolUsage(finalRound.usage, toolUsageRecords)?.let { usage ->
            emit(ApiState.UsageUpdated(usage))
        }
        emit(ApiState.Done)
    }.catch { e ->
        if (e is CancellationException) throw e
        emit(ApiState.Error(e.message ?: "未知错误"))
        emit(ApiState.Done)
    }

    private suspend fun kotlinx.coroutines.flow.FlowCollector<ApiState>.collectGoogleNativeRound(
        request: GenerateContentRequest,
        model: String,
        timeoutSeconds: Int,
        platform: PlatformV2,
        label: String,
        traceContext: PromptTraceContext,
        traceStage: String,
        config: ToolLoopConfig
    ): GoogleNativeRound {
        val continued = withOutputContinuation(
            initialRequest = request,
            nextRequest = { initial, text, _ -> initial.continueOutput(text) }
        ) { currentRequest ->
            val round = withChatNetworkReconnect { isFinalAttempt ->
                collectGoogleNativeRoundAttempt(currentRequest, model, timeoutSeconds, platform, label, traceContext, traceStage, config, isFinalAttempt)
            }
            OutputContinuationRound(
                value = round,
                truncated = round.lostToolCallEvidence.outputTruncated,
                usage = round.usage,
                errorMessage = round.errorMessage,
                hasToolCalls = googleNativeToolAdapter.hasToolCallIntent(round.responses) ||
                    round.lostToolCallEvidence.leakedMarkup
            )
        }
        return continued.value.copy(usage = continued.usage, errorMessage = continued.errorMessage)
    }

    private suspend fun kotlinx.coroutines.flow.FlowCollector<ApiState>.collectGoogleNativeRoundAttempt(
        request: GenerateContentRequest,
        model: String,
        timeoutSeconds: Int,
        platform: PlatformV2,
        label: String,
        traceContext: PromptTraceContext,
        traceStage: String,
        config: ToolLoopConfig,
        isFinalAttempt: Boolean
    ): GoogleNativeRound {
        val responses = mutableListOf<GenerateContentResponse>()
        var networkFailure = false
        val argumentLimiter = ToolArgumentStreamLimiter(
            maxArgumentChars = config.maxToolArgumentChars,
            maxCallIdentities = config.maxToolCallsPerRound
        )
        var errorMessage: String? = null
        val outputText = StringBuilder()
        var functionCallIndex = 0
        val markupFilter = LeakedToolCallMarkupFilter()
        recordSystemPrompt(traceContext, traceStage, request.systemInstructionText())

        try {
            googleAPI.streamGenerateContent(request, model, timeoutSeconds, platform.providerEndpoint(traceContext.chatId)).collect { response ->
                responses += response
                response.candidates.orEmpty().forEach { candidate ->
                    candidate.content.parts.forEach { part ->
                        part.functionCall?.let { call ->
                            argumentLimiter.checkComplete(functionCallIndex, call.args.toString())
                            functionCallIndex += 1
                        }
                    }
                }
                when {
                    response.error != null -> errorMessage = response.error.message

                    response.candidates?.firstOrNull()?.content?.parts != null -> {
                        val parts = response.candidates.first().content.parts
                        parts.forEach { part ->
                            part.text?.let { text ->
                                if (part.thought == true) {
                                    emit(ApiState.Thinking(text))
                                } else {
                                    emitToolRoundStates(
                                        states = listOf(ApiState.Success(text)),
                                        markupFilter = markupFilter,
                                        outputText = outputText
                                    )
                                }
                            }
                        }
                    }
                }
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: IllegalArgumentException) {
            errorMessage = error.message?.toolLimitErrorCodeOrNull() ?: throw error
        } catch (error: IOException) {
            if (!isFinalAttempt) throw error
            errorMessage = error.message ?: "provider_stream_failed"
            networkFailure = true
        }

        flushToolRoundMarkupFilter(markupFilter, outputText)

        return GoogleNativeRound(
            networkFailure = networkFailure,
            responses = responses,
            errorMessage = errorMessage,
            droppedToolCallCount = argumentLimiter.droppedIdentityCount,
            lostToolCallEvidence = LostToolCallEvidence(
                leakedMarkup = markupFilter.hasSuppressedToolCallMarkup,
                // Gemini has no "stopped to call a tool" reason: a function call is a part of a STOP
                // response, so a lost call shows up only as leaked markup or as a truncated one.
                providerClaimedToolCalls = false,
                outputTruncated = responses.hasCandidateFinishReason(GOOGLE_FINISH_REASON_MAX_TOKENS),
                hadVisibleText = outputText.isNotBlank()
            ),
            usage = googleUsageFromResponses(
                responses = responses,
                request = request,
                outputText = outputText.toString().ifBlank { responses.joinToString(separator = "\n") },
                platform = platform,
                label = label
            ).also { roundUsage ->
                val hasFunctionCall = responses.any { r ->
                    r.candidates.orEmpty().any { c -> c.content.parts.any { it.functionCall != null } }
                }
                usageLedgerRecorder.recordActual(
                    usage = roundUsage,
                    platform = platform,
                    category = if (hasFunctionCall) UsageCategory.TOOL else UsageCategory.CHAT,
                    status = if (errorMessage != null) UsageStatus.FAILED else UsageStatus.SUCCEEDED
                )
            }
        )
    }

    private suspend fun completeChatWithOpenAIResponses(
        userMessages: List<MessageV2>,
        assistantMessages: List<List<MessageV2>>,
        platform: PlatformV2,
        memoryPrompt: String?,
        reasoningMode: ReasoningMode,
        extraPrompt: String? = null,
        emitEstimatedUsageWithoutOutput: Boolean = false,
        conversationSnapshot: ProviderConversationSnapshot? = null,
        includeRichContentPrompt: Boolean = true,
        scheduledExecution: Boolean = false
    ): Flow<ApiState> = try {
        val traceContext = promptTraceContext(userMessages, platform)
        // Captured by `prepare` and read back by `stream`. `streamPreparedApiState` runs the two in
        // that order on the same coroutine, so the assignment is visible without extra
        // synchronisation — and the exchange has to be the very same instance, because it carries the
        // window this request replayed.
        var nativeExchange: NativeCompactionExchange? = null

        streamPreparedApiState(
            prepare = {
                val reasoningParameters = mapReasoningMode(platform, reasoningMode)
                val frozenConversation = conversationSnapshot
                    ?: buildProviderConversationSnapshot(userMessages, assistantMessages, platform, scheduledExecution)
                val conversationContext = frozenConversation.context
                val inputMessages = buildResponsesInputMessages(
                    conversationContext.turns,
                    platform.uid,
                    frozenConversation.temporalPlan
                )
                val exchange = nativeCompactionExchangeFor(userMessages, platform, frozenConversation)
                nativeExchange = exchange

                ProviderRequestWithSources(
                    request = ResponsesRequest(
                        model = platform.model,
                        // The stored opaque window stands in for everything already folded, so it has
                        // to precede the turns that came after it.
                        input = exchange.replayItems + inputMessages,
                        stream = true,
                        instructions = chatSystemPrompt(
                            platform.systemPrompt,
                            null,
                            memoryPrompt,
                            conversationContext.summary,
                            extraPrompt,
                            includeRichContentPrompt = includeRichContentPrompt
                        ),
                        temperature = if (reasoningParameters.hasExplicitReasoning) null else platform.temperature,
                        topP = if (reasoningParameters.hasExplicitReasoning) null else platform.topP,
                        reasoning = reasoningParameters.openAIEffort?.let { effort ->
                            ReasoningConfig(
                                effort = effort,
                                summary = "auto"
                            )
                        },
                        contextManagement = exchange.contextManagement,
                        store = if (exchange.isEnabled) false else null
                    ),
                    sources = emptyList()
                )
            },
            stream = { prepared ->
                flow {
                    recordSystemPrompt(
                        traceContext,
                        answerPromptStage(extraPrompt),
                        prepared.request.instructions
                    )
                    val events = mutableListOf<ResponsesStreamEvent>()
                    val outputText = StringBuilder()
                    var emittedOutputTextDelta = false
                    var streamFailed = false
                    openAIAPI.streamResponses(prepared.request, platform.timeout, platform.providerEndpoint(traceContext.chatId)).collect { event ->
                        events += event
                        when (event) {
                            is ResponseInProgressEvent -> emit(ApiState.ResponseStarted)
                            is ReasoningSummaryTextDeltaEvent -> emit(ApiState.Thinking(event.delta))
                            is ReasoningTextDeltaEvent -> emit(ApiState.Thinking(event.delta))

                            is OutputTextDeltaEvent -> {
                                emittedOutputTextDelta = true
                                outputText.append(event.delta)
                                emit(ApiState.Success(event.delta))
                            }

                            is OutputTextDoneEvent -> {
                                if (!emittedOutputTextDelta && event.text.isNotBlank()) {
                                    outputText.append(event.text)
                                    emit(ApiState.Success(event.text))
                                }
                            }

                            is ResponseIncompleteEvent -> {
                                if (event.response.incompleteDetails?.reason != "max_output_tokens") {
                                    streamFailed = true
                                    emit(ApiState.Error("响应未完成：${event.response.incompleteDetails?.reason ?: "unknown"}"))
                                }
                            }

                            is ResponseFailedEvent -> {
                                streamFailed = true
                                val errorMessage = event.response.error?.message ?: "响应失败"
                                emit(ApiState.Error(errorMessage))
                            }

                            is ResponseErrorEvent -> {
                                streamFailed = true
                                emit(ApiState.Error(event.message))
                            }

                            else -> {}
                        }
                    }
                    if (events.hasIncompleteResponseStatus()) emit(ApiState.OutputTruncated)
                    val usage = openAIResponsesUsageFromEvents(
                        events = events,
                        request = prepared.request,
                        outputText = outputText.toString(),
                        platform = platform,
                        label = "OpenAI Responses"
                    )
                    usageLedgerRecorder.recordActual(
                        usage = usage,
                        platform = platform,
                        category = if (scheduledExecution) UsageCategory.SCHEDULED else UsageCategory.CHAT,
                        chatId = userMessages.approvalChatId(),
                        status = if (streamFailed) UsageStatus.FAILED else UsageStatus.SUCCEEDED
                    )
                    // After the stream, never during it: a window is only valid once the response it
                    // came from finished, and a compaction item captured from a stream that then
                    // failed would describe a context the model never actually answered from.
                    nativeExchange?.let { exchange ->
                        exchange.recordRound(events)
                        if (streamFailed || events.hasIncompleteResponseStatus()) exchange.abandon() else exchange.commit()
                    }
                    if (outputText.isNotBlank() || !usage.isEstimated || emitEstimatedUsageWithoutOutput) {
                        emit(ApiState.UsageUpdated(usage))
                    }
                }
            },
            continueRequest = { initial, text, _ ->
                initial.copy(request = initial.request.continueOutput(text))
            },
            sourceMetadata = { it.sources }
        ).catch { e ->
            if (e is CancellationException) throw e
            emit(ApiState.Error(e.message ?: "未知错误", cause = e.takeIf { it.isChatNetworkFailure() }))
        }.onCompletion { cause ->
            if (cause == null) emit(ApiState.Done)
        }
    } catch (e: Exception) {
        flowOf(ApiState.Error(e.message ?: "完成会话失败"))
    }

    private suspend fun completeChatWithGroq(
        userMessages: List<MessageV2>,
        assistantMessages: List<List<MessageV2>>,
        platform: PlatformV2,
        memoryPrompt: String?,
        reasoningMode: ReasoningMode,
        extraPrompt: String? = null,
        emitEstimatedUsageWithoutOutput: Boolean = false,
        conversationSnapshot: ProviderConversationSnapshot? = null,
        includeRichContentPrompt: Boolean = true,
        scheduledExecution: Boolean = false
    ): Flow<ApiState> = try {
        val traceContext = promptTraceContext(userMessages, platform)
        streamPreparedApiState(
            prepare = {
                val frozenConversation = conversationSnapshot
                    ?: buildProviderConversationSnapshot(userMessages, assistantMessages, platform, scheduledExecution)
                val conversationContext = frozenConversation.context
                validateInlineBudgetIfNeeded(conversationContext.turns, platform)
                val messages = buildOpenAIChatMessages(
                    conversationContext.turns,
                    chatSystemPrompt(
                        platform.systemPrompt,
                        null,
                        memoryPrompt,
                        conversationContext.summary,
                        extraPrompt,
                        includeRichContentPrompt = includeRichContentPrompt
                    ),
                    frozenConversation.temporalPlan
                )

                ProviderRequestWithSources(
                    request = createGroqChatCompletionRequest(messages, platform, reasoningMode),
                    sources = emptyList()
                )
            },
            stream = { prepared ->
                flow {
                    recordSystemPrompt(
                        traceContext,
                        answerPromptStage(extraPrompt),
                        prepared.request.systemPromptText()
                    )
                    val parser = ReasoningStreamParser()
                    val chunks = mutableListOf<cn.nabr.chatwithchat.data.dto.groq.response.GroqChatCompletionChunk>()
                    val outputText = StringBuilder()
                    groqAPI.streamChatCompletion(
                        request = prepared.request,
                        timeoutSeconds = platform.timeout,
                        endpoint = platform.providerEndpoint(traceContext.chatId)
                    ).collect { chunk ->
                        chunks += chunk
                        when {
                            chunk.error != null -> {
                                emit(ApiState.Error(chunk.error.message))
                            }

                            else -> {
                                val choice = chunk.choices?.firstOrNull()
                                val content = choice?.delta?.content ?: choice?.message?.content
                                if (choice?.delta?.role == "assistant" && content.isNullOrBlank()) {
                                    emit(ApiState.ResponseStarted)
                                }
                                parser.append(
                                    reasoningChunk = choice?.delta?.reasoning ?: choice?.message?.reasoning,
                                    contentChunk = content
                                ).forEach { state ->
                                    if (state is ApiState.Success) {
                                        outputText.append(state.textChunk)
                                    }
                                    emit(state)
                                }
                            }
                        }
                    }

                    parser.flush().forEach { state ->
                        if (state is ApiState.Success) {
                            outputText.append(state.textChunk)
                        }
                        emit(state)
                    }
                    if (chunks.any { chunk -> chunk.choices.orEmpty().any { it.finishReason == "length" } }) emit(ApiState.OutputTruncated)
                    val usage = groqUsageFromChunks(
                        chunks = chunks,
                        request = prepared.request,
                        outputText = outputText.toString(),
                        platform = platform,
                        label = "Groq"
                    )
                    usageLedgerRecorder.recordActual(
                        usage = usage,
                        platform = platform,
                        category = if (scheduledExecution) UsageCategory.SCHEDULED else UsageCategory.CHAT,
                        chatId = userMessages.approvalChatId()
                    )
                    if (outputText.isNotBlank() || !usage.isEstimated || emitEstimatedUsageWithoutOutput) {
                        emit(ApiState.UsageUpdated(usage))
                    }
                }
            },
            continueRequest = { initial, text, thoughts ->
                initial.copy(request = initial.request.continueOutput(text, thoughts))
            },
            sourceMetadata = { it.sources }
        ).catch { e ->
            if (e is CancellationException) throw e
            emit(ApiState.Error(e.message ?: "未知错误", cause = e.takeIf { it.isChatNetworkFailure() }))
        }.onCompletion { cause ->
            if (cause == null) emit(ApiState.Done)
        }
    } catch (e: Exception) {
        flowOf(ApiState.Error(e.message ?: "完成会话失败"))
    }

    private suspend fun completeChatWithOpenAIChatCompletions(
        userMessages: List<MessageV2>,
        assistantMessages: List<List<MessageV2>>,
        platform: PlatformV2,
        memoryPrompt: String?,
        reasoningMode: ReasoningMode,
        extraPrompt: String? = null,
        emitEstimatedUsageWithoutOutput: Boolean = false,
        conversationSnapshot: ProviderConversationSnapshot? = null,
        includeRichContentPrompt: Boolean = true,
        scheduledExecution: Boolean = false
    ): Flow<ApiState> = try {
        val traceContext = promptTraceContext(userMessages, platform)

        streamPreparedApiState(
            prepare = {
                val reasoningParameters = mapReasoningMode(platform, reasoningMode)
                val frozenConversation = conversationSnapshot
                    ?: buildProviderConversationSnapshot(userMessages, assistantMessages, platform, scheduledExecution)
                val conversationContext = frozenConversation.context
                validateInlineBudgetIfNeeded(conversationContext.turns, platform)
                val messages = buildOpenAIChatMessages(
                    conversationContext.turns,
                    chatSystemPrompt(
                        platform.systemPrompt,
                        null,
                        memoryPrompt,
                        conversationContext.summary,
                        extraPrompt,
                        includeRichContentPrompt = includeRichContentPrompt
                    ),
                    frozenConversation.temporalPlan
                )

                ProviderRequestWithSources(
                    request = ChatCompletionRequest(
                        model = platform.model,
                        messages = messages,
                        stream = platform.stream,
                        temperature = platform.temperature.takeIf {
                            reasoningParameters.openAICompatibleThinkingType == null
                        },
                        topP = platform.topP.takeIf {
                            reasoningParameters.openAICompatibleThinkingType == null
                        },
                        reasoningEffort = reasoningParameters.openAICompatibleReasoningEffort,
                        thinking = reasoningParameters.openAICompatibleThinkingType?.let { type ->
                            ChatCompletionThinkingConfig(
                                type = type,
                                clearThinking = reasoningParameters.openAICompatibleClearThinking
                            )
                        },
                        streamOptions = if (platform.requestClientType == ClientType.OLLAMA && platform.stream) {
                            ChatCompletionStreamOptions()
                        } else chatCompletionStreamOptionsFor(platform)
                    ),
                    sources = emptyList()
                )
            },
            stream = { prepared ->
                flow {
                    recordSystemPrompt(
                        traceContext,
                        answerPromptStage(extraPrompt),
                        prepared.request.systemPromptText()
                    )
                    val chunks = mutableListOf<ChatCompletionChunk>()
                    val outputText = StringBuilder()
                    val reasoningParser = ReasoningStreamParser()
                    openAIAPI.streamChatCompletion(prepared.request, platform.timeout, platform.providerEndpoint(traceContext.chatId)).collect { chunk ->
                        chunks += chunk
                        when {
                            chunk.error != null -> {
                                emit(ApiState.Error(chunk.error.message))
                            }

                            else -> {
                                val delta = chunk.choices?.firstOrNull()?.delta
                                if (delta?.role == "assistant" && delta.content.isNullOrBlank()) {
                                    emit(ApiState.ResponseStarted)
                                }
                                reasoningParser.append(
                                    contentChunk = delta?.content,
                                    reasoningChunk = delta?.reasoningText
                                ).forEach { state ->
                                    if (state is ApiState.Success) {
                                        outputText.append(state.textChunk)
                                    }
                                    emit(state)
                                }
                            }
                        }
                    }
                    reasoningParser.flush().forEach { state ->
                        if (state is ApiState.Success) {
                            outputText.append(state.textChunk)
                        }
                        emit(state)
                    }
                    if (chunks.hasFinishReason(OPENAI_FINISH_REASON_LENGTH)) emit(ApiState.OutputTruncated)
                    val usage = openAIChatUsageFromChunks(
                        chunks = chunks,
                        request = prepared.request,
                        outputText = outputText.toString(),
                        platform = platform,
                        label = "Chat Completions"
                    )
                    usageLedgerRecorder.recordActual(
                        usage = usage,
                        platform = platform,
                        category = if (scheduledExecution) UsageCategory.SCHEDULED else UsageCategory.CHAT,
                        chatId = userMessages.approvalChatId()
                    )
                    if (outputText.isNotBlank() || !usage.isEstimated || emitEstimatedUsageWithoutOutput) {
                        emit(ApiState.UsageUpdated(usage))
                    }
                }
            },
            continueRequest = { initial, text, thoughts ->
                initial.copy(request = initial.request.continueOutput(text, thoughts))
            },
            sourceMetadata = { it.sources }
        ).catch { e ->
            if (e is CancellationException) throw e
            emit(ApiState.Error(e.message ?: "未知错误", cause = e.takeIf { it.isChatNetworkFailure() }))
        }.onCompletion { cause ->
            if (cause == null) emit(ApiState.Done)
        }
    } catch (e: Exception) {
        flowOf(ApiState.Error(e.message ?: "完成会话失败"))
    }

    private suspend fun buildConversationContext(
        userMessages: List<MessageV2>,
        assistantMessages: List<List<MessageV2>>,
        platform: PlatformV2
    ): ConversationContext {
        val base = ProviderContextPolicy.forClientType(platform.requestClientType)
        // The raw history path used to cap all compatible servers at 6K even when a larger
        // model window was known. Preserve the recent-turn and image rules, not that token cap.
        // Reserve a modest token margin for ephemeral temporal context and sparse date anchors.
        val temporalReserveTokens = 128
        val policy = if (userMessages.size <= 1) base else {
            val window = contextWindowResolver?.resolve(platform)
                ?: resolveContextWindowWithoutPersistence(platform.requestClientType, platform.model).tokens
            val budget = ContextBudget.of(window, base)
            val prompt = chatSystemPrompt(platform.systemPrompt, null, null, null).orEmpty()
            val promptCost = ContextTokenCounter.forPlatform(platform).estimateText(prompt) + 4 + temporalReserveTokens
            base.copy(maxContextTokens = (budget.effectiveInputBudget - promptCost).coerceAtLeast(0), summaryTokenBudget = 0)
        }
        val conversationContext = contextBuilder.buildContext(
            userMessages, assistantMessages, platform, policy, includeOmittedSummary = false
        )
        if (!policy.preferProviderFileRefs || conversationContext.turns.isEmpty()) {
            return conversationContext
        }

        return conversationContext.copy(
            turns = ensureProviderReferencesForTurns(conversationContext.turns, platform)
        )
    }

    /**
     * Resolves message ids produced by local scheduled tasks in [chatId] so background runs do not
     * falsely reset the interactive user's last-exchange timestamp.
     */
    private suspend fun resolveScheduledMessageIds(
        chatId: Int,
        userMessages: List<MessageV2>
    ): Set<Int> {
        val db = chatDatabaseV2 ?: return emptySet()
        if (chatId <= 0 || userMessages.size <= 1) return emptySet()
        return runCatching {
            val tasks = db.scheduledTaskDao().list(chatId)
            if (tasks.isEmpty()) return emptySet()
            val runs = db.scheduledTaskRunDao().recentRunsForChat(chatId)
            if (runs.isEmpty()) return emptySet()
            val promptsByTaskId = tasks.associate { it.taskId to it.prompt.trim() }
            val matched = mutableSetOf<Int>()
            for (index in 0 until userMessages.lastIndex) {
                val message = userMessages[index]
                if (message.id <= 0 || message.createdAt <= 0L) continue
                val msgContent = message.content.trim()
                val isScheduled = runs.any { run ->
                    val taskPrompt = promptsByTaskId[run.taskId] ?: return@any false
                    if (taskPrompt != msgContent) return@any false
                    val startBound = minOf(run.scheduledAt, run.startedAt) - 5L
                    val endBound = (run.finishedAt ?: run.startedAt) + 5L
                    message.createdAt in startBound..endBound
                }
                if (isScheduled) matched += message.id
            }
            matched
        }.getOrDefault(emptySet())
    }

    /**
     * All ordinary/direct providers use this raw-recent snapshot. No checkpoint, summary,
     * compaction request or local AI memory can enter it.
     */
    private suspend fun buildProviderConversationSnapshot(
        userMessages: List<MessageV2>,
        assistantMessages: List<List<MessageV2>>,
        platform: PlatformV2,
        scheduledExecution: Boolean = false
    ): ProviderConversationSnapshot {
        indexVisualAssetsForMessages(userMessages + assistantMessages.flatten())
        val now = clock.instant()
        val zoneId = clock.zone
        val runtime = currentRuntimeContextPrompt(now, zoneId)
        val chatId = userMessages.lastOrNull()?.chatId ?: 0
        val repository = contextCheckpointRepository
        val resolver = contextWindowResolver
        val managed = if (chatId > 0 && repository != null && resolver != null) {
            buildManagedContextSnapshot(
                chatId = chatId,
                userMessages = userMessages,
                assistantMessages = assistantMessages,
                platform = platform,
                repository = repository,
                resolver = resolver
            )
        } else {
            null
        }
        val conversationContext = managed?.toConversationContext()
            ?: buildConversationContext(userMessages, assistantMessages, platform)
        val allHistoryTurns = contextBuilder.buildFoldableTurns(userMessages, assistantMessages, platform.uid)
        val scheduledMessageIds = resolveScheduledMessageIds(chatId, userMessages)
        val temporalPlan = TemporalAwareness.buildTemporalPlan(
            selectedTurns = conversationContext.turns,
            allHistoryTurns = allHistoryTurns.ifEmpty { conversationContext.turns },
            now = now,
            zoneId = zoneId,
            scheduledMessageIds = scheduledMessageIds,
            isScheduledExecution = scheduledExecution
        )
        return ProviderConversationSnapshot(
            context = conversationContext,
            runtimeContextPrompt = runtime,
            managedContext = managed,
            temporalPlan = temporalPlan
        )
    }

    /**
     * Builds the persisted direct-runtime context. This stays at the provider request boundary so
     * every direct provider, including tool loops, sees the same range and checkpoint decisions.
     * Folding remains asynchronous: the request is always sendable, and the queued job uses the
     * configured model through [ContextCompactionService].
     */
    private suspend fun buildManagedContextSnapshot(
        chatId: Int,
        userMessages: List<MessageV2>,
        assistantMessages: List<List<MessageV2>>,
        platform: PlatformV2,
        repository: ContextCheckpointRepository,
        resolver: ContextWindowResolver
    ): ContextBuildResult {
        val strategy = ContextStrategy.fromStorage(platform.contextStrategy)
        val policy = ProviderContextPolicy.forClientType(platform.requestClientType)
        val budget = ContextBudget.of(
            modelContextWindow = resolver.resolve(platform),
            policy = policy,
            tier = strategy.budgetTier
        )
        val range = repository.loadRange(chatId, platform.uid)
        val chain = repository.loadChain(chatId, platform.uid)
        val nativeState = repository.loadNativeState(chatId, platform.uid)
        val result = contextBuilder.buildManagedContext(
            ContextAssemblyRequest(
                platform = platform,
                strategy = strategy,
                userMessages = userMessages,
                assistantMessages = assistantMessages,
                budget = budget,
                range = range,
                chain = chain,
                nativeState = nativeState,
                policy = policy
            )
        )

        val scheduler = contextFoldScheduler
        val scope = applicationScope
        if (scheduler != null && scope != null && result.shouldEnqueueBackgroundFold) {
            scope.launch(Dispatchers.IO) {
                try {
                    scheduler.enqueueFoldIfNeeded(chatId, platform, result)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Throwable) {
                    // The current request already has a deterministic fallback. Queueing is
                    // derived maintenance and must not make a chat turn fail.
                }
            }
        }
        return result
    }

    private fun ContextBuildResult.toConversationContext(): ConversationContext = ConversationContext(
        turns = turns,
        // This includes the safety header plus any persisted checkpoint and deterministic fallback.
        summary = contextPromptBlock,
        estimatedTokens = estimatedTokens
    )

    /**
     * Builds the native-compaction bookkeeping for one OpenAI Responses exchange.
     *
     * Created from the snapshot rather than from the platform alone so it agrees with the assembly
     * that actually went out: the snapshot already decided whether this turn takes the native path,
     * and rebuilding that decision here could disagree with the input array being sent.
     *
     * Returns a disabled instance — not null — for every other provider, so the Responses call sites
     * stay branch-free.
     */
    private suspend fun nativeCompactionExchangeFor(
        userMessages: List<MessageV2>,
        platform: PlatformV2,
        snapshot: ProviderConversationSnapshot
    ): NativeCompactionExchange = NativeCompactionExchange.create(
        platform = platform,
        chatRoomId = userMessages.lastOrNull()?.chatId ?: 0,
        managed = snapshot.managedContext,
        service = openAINativeCompactionService,
        checkpointRepository = contextCheckpointRepository,
        memoryTurnBatchScheduler = memoryTurnBatchScheduler
    )

    private suspend fun indexVisualAssetsForMessages(messages: List<MessageV2>) {
        val repository = visualAssetRepository ?: return
        if (messages.isEmpty()) return
        try {
            repository.indexMessages(messages)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Throwable) {
            // Visual indexing is derived state and must not block a request.
        }
    }

    private suspend fun indexVisualAssetsForChat(chatId: Int) {
        if (chatId <= 0 || visualAssetRepository == null) return
        try {
            val messages = messageV2Dao.loadMessages(chatId)
            indexVisualAssetsForMessages(messages)
            visualAssetGarbageCollector?.collect()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Throwable) {
            // Visual indexing and GC are derived maintenance work; chat persistence wins.
        }
    }

    private fun syntheticVisualMessages(
        sourceMessages: List<MessageV2>,
        attachments: List<ToolResultVisualAttachment>
    ): List<MessageV2>? {
        val sendable = attachments
            .distinctBy { attachment -> attachment.assetId to attachment.profile }
            .filter { attachment ->
                val path = attachment.localPath?.takeIf(String::isNotBlank) ?: return@filter false
                File(path).isFile
            }
        if (sendable.isEmpty()) return null

        val chatId = sourceMessages.lastOrNull()?.chatId ?: 0
        val visualMessage = MessageV2(
            chatId = chatId,
            content = "以下是 view_image 读取到的图片像素：" +
                sendable.joinToString(separator = ", ") { attachment ->
                    "${attachment.visualRef ?: attachment.assetId} (${attachment.profile.storageValue})"
                },
            attachments = sendable.map { attachment ->
                val path = requireNotNull(attachment.localPath)
                ChatAttachment(
                    localFilePath = path,
                    preparedFilePath = path,
                    displayName = attachment.visualRef ?: attachment.assetId,
                    mimeType = attachment.mimeType,
                    sizeBytes = attachment.sizeBytes,
                    width = attachment.width,
                    height = attachment.height
                )
            },
            platformType = null
        )
        return listOf(visualMessage)
    }

    private suspend fun ensureProviderReferencesForTurns(
        turns: List<ConversationTurn>,
        platform: PlatformV2
    ): List<ConversationTurn> {
        val preparedUserMessages = prepareMessagesForPlatform(turns.map { it.userMessage }, platform)
        return turns.mapIndexed { index, turn ->
            turn.copy(userMessage = preparedUserMessages[index])
        }
    }

    private suspend fun validateInlineBudgetIfNeeded(
        contextTurns: List<ConversationTurn>,
        platform: PlatformV2
    ) {
        val maxInlineBytes = ProviderContextPolicy.forClientType(platform.requestClientType).maxInlineAttachmentBytes ?: return
        attachmentUploadCoordinator.validateInlineAttachmentBudget(contextTurns, maxInlineBytes)
    }

    private suspend fun buildOpenAIChatMessages(
        contextTurns: List<ConversationTurn>,
        systemPrompt: String?,
        temporalPlan: TemporalConversationPlan = TemporalConversationPlan()
    ): List<ChatMessage> {
        val messages = mutableListOf<ChatMessage>()

        systemPrompt?.takeIf { it.isNotBlank() }?.let { prompt ->
            messages.add(
                ChatMessage(
                    role = OpenAIRole.SYSTEM,
                    content = listOf(OpenAITextContent(text = prompt))
                )
            )
        }

        contextTurns.forEachIndexed { index, turn ->
            if (hasRenderableMessageContent(turn.userMessage, isUser = true)) {
                messages.add(
                    transformMessageV2ToChatMessage(
                        message = turn.userMessage,
                        isUser = true,
                        temporalPrefix = temporalPlan.prefixForUserTurn(index, turn.isCurrentTurn),
                        isCurrentTurn = turn.isCurrentTurn
                    )
                )
            }
            turn.assistantMessage?.takeIf { hasRenderableMessageContent(it, isUser = false) }?.let { assistantMessage ->
                messages.add(transformMessageV2ToChatMessage(assistantMessage, isUser = false))
            }
        }

        return messages
    }

    private suspend fun buildResponsesInputMessages(
        contextTurns: List<ConversationTurn>,
        platformUid: String,
        temporalPlan: TemporalConversationPlan = TemporalConversationPlan()
    ): List<ResponseInputItem> {
        val inputMessages = mutableListOf<ResponseInputItem>()

        contextTurns.forEachIndexed { index, turn ->
            if (hasRenderableMessageContent(turn.userMessage, isUser = true)) {
                inputMessages.add(
                    transformMessageV2ToResponsesInput(
                        turn.userMessage,
                        isUser = true,
                        platformUid = platformUid,
                        temporalPrefix = temporalPlan.prefixForUserTurn(index, turn.isCurrentTurn),
                        isCurrentTurn = turn.isCurrentTurn
                    )
                )
            }
            turn.assistantMessage?.takeIf { hasRenderableMessageContent(it, isUser = false) }?.let { assistantMessage ->
                inputMessages.add(
                    transformMessageV2ToResponsesInput(
                        assistantMessage,
                        isUser = false,
                        platformUid = platformUid
                    )
                )
            }
        }

        return inputMessages
    }

    private suspend fun buildAnthropicInputMessages(
        contextTurns: List<ConversationTurn>,
        platformUid: String,
        temporalPlan: TemporalConversationPlan = TemporalConversationPlan()
    ): List<InputMessage> {
        val messages = mutableListOf<InputMessage>()

        contextTurns.forEachIndexed { index, turn ->
            if (hasRenderableMessageContent(turn.userMessage, isUser = true)) {
                messages.add(
                    transformMessageV2ToAnthropic(
                        message = turn.userMessage,
                        role = MessageRole.USER,
                        platformUid = platformUid,
                        temporalPrefix = temporalPlan.prefixForUserTurn(index, turn.isCurrentTurn),
                        isCurrentTurn = turn.isCurrentTurn
                    )
                )
            }
            turn.assistantMessage?.takeIf { hasRenderableMessageContent(it, isUser = false) }?.let { assistantMessage ->
                messages.add(transformMessageV2ToAnthropic(assistantMessage, MessageRole.ASSISTANT, platformUid))
            }
        }

        return messages
    }

    private suspend fun buildGoogleContents(
        contextTurns: List<ConversationTurn>,
        platformUid: String,
        temporalPlan: TemporalConversationPlan = TemporalConversationPlan()
    ): List<Content> {
        val contents = mutableListOf<Content>()

        contextTurns.forEachIndexed { index, turn ->
            if (hasRenderableMessageContent(turn.userMessage, isUser = true)) {
                contents.add(
                    transformMessageV2ToGoogle(
                        message = turn.userMessage,
                        role = GoogleRole.USER,
                        platformUid = platformUid,
                        temporalPrefix = temporalPlan.prefixForUserTurn(index, turn.isCurrentTurn),
                        isCurrentTurn = turn.isCurrentTurn
                    )
                )
            }
            turn.assistantMessage?.takeIf { hasRenderableMessageContent(it, isUser = false) }?.let { assistantMessage ->
                contents.add(transformMessageV2ToGoogle(assistantMessage, GoogleRole.MODEL, platformUid))
            }
        }

        return contents
    }

    private fun hasRenderableMessageContent(message: MessageV2, isUser: Boolean): Boolean {
        val messageContent = if (isUser) message.content else message.sendableAssistantContent()
        return messageContent.isNotBlank() || message.attachments.isNotEmpty()
    }

    private suspend fun transformMessageV2ToChatMessage(
        message: MessageV2,
        isUser: Boolean,
        temporalPrefix: String? = null,
        isCurrentTurn: Boolean = false
    ): ChatMessage {
        val content = mutableListOf<OpenAIMessageContent>()
        val rawBase = if (isUser) message.content else message.sendableAssistantContent()
        val temporalBase = if (isUser) {
            TemporalAwareness.prependTemporalPrefix(rawBase, temporalPrefix, isCurrentTurn)
        } else {
            rawBase
        }
        val messageContent = composeMessageTextWithDocuments(
            message = message,
            baseText = temporalBase
        )

        // Add text content
        if (messageContent.isNotBlank()) {
            content.add(OpenAITextContent(text = messageContent))
        }

        // Add file content (images)
        message.attachments.forEach { attachment ->
            val filePath = attachment.preparedFilePath.ifBlank { attachment.localFilePath }
            val mimeType = attachment.mimeType.ifBlank { FileUtils.getMimeType(context, filePath) }
            val encodedImage = getEncodedAttachment(filePath, mimeType)
            if (encodedImage != null) {
                content.add(
                    OpenAIImageContent(
                        imageUrl = ImageUrl(url = "data:${encodedImage.mimeType};base64,${encodedImage.base64Data}")
                    )
                )
            }
        }

        return ChatMessage(
            role = if (isUser) OpenAIRole.USER else OpenAIRole.ASSISTANT,
            content = content
        )
    }

    private suspend fun transformMessageV2ToResponsesInput(
        message: MessageV2,
        isUser: Boolean,
        platformUid: String,
        temporalPrefix: String? = null,
        isCurrentTurn: Boolean = false
    ): ResponseInputMessage {
        val role = if (isUser) "user" else "assistant"
        val rawBase = if (isUser) message.content else message.sendableAssistantContent()
        val temporalBase = if (isUser) {
            TemporalAwareness.prependTemporalPrefix(rawBase, temporalPrefix, isCurrentTurn)
        } else {
            rawBase
        }
        val messageContent = composeMessageTextWithDocuments(
            message = message,
            baseText = temporalBase
        )

        // Check if there are any image files
        val imageAttachments = message.attachments.filter { attachment ->
            val filePath = attachment.preparedFilePath.ifBlank { attachment.localFilePath }
            val mimeType = attachment.mimeType.ifBlank { FileUtils.getMimeType(context, filePath) }
            FileUtils.isImage(mimeType)
        }

        // If no images, use simple text content
        if (imageAttachments.isEmpty()) {
            return ResponseInputMessage(
                role = role,
                content = ResponseInputContent.text(messageContent)
            )
        }

        // Build content parts for text + images
        val parts = mutableListOf<ResponseContentPart>()

        // Add text content if not blank
        if (messageContent.isNotBlank()) {
            parts.add(ResponseContentPart.text(messageContent))
        }

        // Add image content
        imageAttachments.forEach { attachment ->
            val providerRef = attachment.providerRefFor(platformUid)
            if (providerRef?.remoteType == cn.nabr.chatwithchat.data.model.AttachmentRemoteType.OPENAI_FILE) {
                parts.add(ResponseContentPart.imageFile(providerRef.remoteId))
            } else {
                val filePath = attachment.preparedFilePath.ifBlank { attachment.localFilePath }
                val mimeType = attachment.mimeType.ifBlank { FileUtils.getMimeType(context, filePath) }
                val encodedImage = getEncodedAttachment(filePath, mimeType)
                if (encodedImage != null) {
                    parts.add(
                        ResponseContentPart.image(
                            "data:${encodedImage.mimeType};base64,${encodedImage.base64Data}"
                        )
                    )
                }
            }
        }

        validateResponseInputPartsOrThrow(messageContent, parts.size, message.id)

        return ResponseInputMessage(
            role = role,
            content = ResponseInputContent.parts(parts)
        )
    }

    private suspend fun completeChatWithAnthropic(
        userMessages: List<MessageV2>,
        assistantMessages: List<List<MessageV2>>,
        platform: PlatformV2,
        memoryPrompt: String?,
        reasoningMode: ReasoningMode,
        extraPrompt: String? = null,
        emitEstimatedUsageWithoutOutput: Boolean = false,
        conversationSnapshot: ProviderConversationSnapshot? = null,
        includeRichContentPrompt: Boolean = true,
        scheduledExecution: Boolean = false
    ): Flow<ApiState> = try {
        val traceContext = promptTraceContext(userMessages, platform)

        streamPreparedApiState(
            prepare = {
                val reasoningParameters = mapReasoningMode(platform, reasoningMode)
                val frozenConversation = conversationSnapshot
                    ?: buildProviderConversationSnapshot(userMessages, assistantMessages, platform, scheduledExecution)
                val conversationContext = frozenConversation.context
                val messages = buildAnthropicInputMessages(
                    conversationContext.turns,
                    platform.uid,
                    frozenConversation.temporalPlan
                )

                ProviderRequestWithSources(
                    request = MessageRequest(
                        model = platform.model,
                        messages = messages,
                        maxTokens = reasoningParameters.anthropicMaxTokens ?: 4096,
                        stream = platform.stream,
                        systemPrompt = chatSystemPrompt(
                            platform.systemPrompt,
                            null,
                            memoryPrompt,
                            conversationContext.summary,
                            extraPrompt,
                            includeRichContentPrompt = includeRichContentPrompt
                        ),
                        temperature = if (reasoningParameters.hasExplicitReasoning) null else platform.temperature,
                        topP = if (reasoningParameters.hasExplicitReasoning) null else platform.topP,
                        thinking = reasoningParameters.anthropicBudgetTokens?.let { budgetTokens ->
                            cn.nabr.chatwithchat.data.dto.anthropic.request.ThinkingConfig(
                                type = "enabled",
                                budgetTokens = budgetTokens
                            )
                        }
                    ),
                    sources = emptyList()
                )
            },
            stream = { prepared ->
                flow {
                    recordSystemPrompt(
                        traceContext,
                        answerPromptStage(extraPrompt),
                        prepared.request.systemPrompt
                    )
                    val chunks = mutableListOf<MessageResponseChunk>()
                    val outputText = StringBuilder()
                    anthropicAPI.streamChatMessage(prepared.request, platform.timeout, platform.providerEndpoint(traceContext.chatId)).collect { chunk ->
                        chunks += chunk
                        chunk.thinkingStateOrNull()?.let { emit(it) }
                        when (chunk) {
                            is MessageStartResponseChunk -> emit(ApiState.ResponseStarted)
                            is ContentDeltaResponseChunk -> if (chunk.delta.type == ContentBlockType.DELTA) {
                                chunk.delta.text?.let { text ->
                                    outputText.append(text)
                                    emit(ApiState.Success(text))
                                }
                            }

                            is cn.nabr.chatwithchat.data.dto.anthropic.response.ErrorResponseChunk -> {
                                emit(ApiState.Error(chunk.error.message))
                            }

                            else -> {}
                        }
                    }
                    if (chunks.hasStopReason(StopReason.MAX_TOKENS)) emit(ApiState.OutputTruncated)
                    val usage = anthropicUsageFromChunks(
                        chunks = chunks,
                        request = prepared.request,
                        outputText = outputText.toString(),
                        platform = platform,
                        label = "Anthropic"
                    )
                    usageLedgerRecorder.recordActual(
                        usage = usage,
                        platform = platform,
                        category = if (scheduledExecution) UsageCategory.SCHEDULED else UsageCategory.CHAT,
                        chatId = userMessages.approvalChatId()
                    )
                    if (outputText.isNotBlank() || !usage.isEstimated || emitEstimatedUsageWithoutOutput) {
                        emit(ApiState.UsageUpdated(usage))
                    }
                }
            },
            continueRequest = { initial, text, _ ->
                initial.copy(request = initial.request.continueOutput(text))
            },
            sourceMetadata = { it.sources }
        ).catch { e ->
            if (e is CancellationException) throw e
            emit(ApiState.Error(e.message ?: "未知错误", cause = e.takeIf { it.isChatNetworkFailure() }))
        }.onCompletion { cause ->
            if (cause == null) emit(ApiState.Done)
        }
    } catch (e: Exception) {
        flowOf(ApiState.Error(e.message ?: "完成会话失败"))
    }

    private suspend fun transformMessageV2ToAnthropic(
        message: MessageV2,
        role: MessageRole,
        platformUid: String,
        temporalPrefix: String? = null,
        isCurrentTurn: Boolean = false
    ): InputMessage {
        val content = mutableListOf<AnthropicMessageContent>()
        val rawBase = if (role == MessageRole.USER) message.content else message.sendableAssistantContent()
        val temporalBase = if (role == MessageRole.USER) {
            TemporalAwareness.prependTemporalPrefix(rawBase, temporalPrefix, isCurrentTurn)
        } else {
            rawBase
        }
        val messageContent = composeMessageTextWithDocuments(
            message = message,
            baseText = temporalBase
        )

        // Add text content
        if (messageContent.isNotBlank()) {
            content.add(AnthropicTextContent(text = messageContent))
        }

        // Add file content (images)
        message.attachments.forEach { attachment ->
            val providerRef = attachment.providerRefFor(platformUid)
            if (providerRef?.remoteType == cn.nabr.chatwithchat.data.model.AttachmentRemoteType.ANTHROPIC_FILE) {
                content.add(AnthropicImageContent(source = ImageSource.file(providerRef.remoteId)))
            } else {
                val filePath = attachment.preparedFilePath.ifBlank { attachment.localFilePath }
                val mimeType = attachment.mimeType.ifBlank { FileUtils.getMimeType(context, filePath) }
                val encodedImage = getEncodedAttachment(filePath, mimeType)
                if (encodedImage != null) {
                    val mediaType = when {
                        encodedImage.mimeType.contains("jpeg") || encodedImage.mimeType.contains("jpg") -> MediaType.JPEG
                        encodedImage.mimeType.contains("png") -> MediaType.PNG
                        encodedImage.mimeType.contains("gif") -> MediaType.GIF
                        encodedImage.mimeType.contains("webp") -> MediaType.WEBP
                        else -> MediaType.JPEG
                    }

                    content.add(
                        AnthropicImageContent(
                            source = ImageSource.base64(mediaType, encodedImage.base64Data)
                        )
                    )
                }
            }
        }

        return InputMessage(role = role, content = content)
    }

    private suspend fun completeChatWithGoogle(
        userMessages: List<MessageV2>,
        assistantMessages: List<List<MessageV2>>,
        platform: PlatformV2,
        memoryPrompt: String?,
        reasoningMode: ReasoningMode,
        extraPrompt: String? = null,
        emitEstimatedUsageWithoutOutput: Boolean = false,
        conversationSnapshot: ProviderConversationSnapshot? = null,
        includeRichContentPrompt: Boolean = true,
        scheduledExecution: Boolean = false
    ): Flow<ApiState> = try {
        val traceContext = promptTraceContext(userMessages, platform)

        streamPreparedApiState(
            prepare = {
                val reasoningParameters = mapReasoningMode(platform, reasoningMode)
                val frozenConversation = conversationSnapshot
                    ?: buildProviderConversationSnapshot(userMessages, assistantMessages, platform, scheduledExecution)
                val conversationContext = frozenConversation.context
                val contents = buildGoogleContents(
                    conversationContext.turns,
                    platform.uid,
                    frozenConversation.temporalPlan
                )

                ProviderRequestWithSources(
                    request = GenerateContentRequest(
                        contents = contents,
                        generationConfig = GenerationConfig(
                            temperature = platform.temperature,
                            topP = platform.topP,
                            thinkingConfig = reasoningParameters.googleThinkingBudget?.let { thinkingBudget ->
                                cn.nabr.chatwithchat.data.dto.google.request.ThinkingConfig(
                                    thinkingBudget = thinkingBudget,
                                    includeThoughts = reasoningParameters.googleIncludeThoughts ?: false
                                )
                            }
                        ),
                        systemInstruction = chatSystemPrompt(
                            platform.systemPrompt,
                            null,
                            memoryPrompt,
                            conversationContext.summary,
                            extraPrompt,
                            includeRichContentPrompt = includeRichContentPrompt
                        )?.let {
                            Content(
                                parts = listOf(Part.text(it))
                            )
                        }
                    ),
                    sources = emptyList()
                )
            },
            stream = { prepared ->
                flow {
                    recordSystemPrompt(
                        traceContext,
                        answerPromptStage(extraPrompt),
                        prepared.request.systemInstructionText()
                    )
                    val responses = mutableListOf<GenerateContentResponse>()
                    val outputText = StringBuilder()
                    googleAPI.streamGenerateContent(prepared.request, platform.model, platform.timeout, platform.providerEndpoint(traceContext.chatId)).collect { response ->
                        responses += response
                        when {
                            response.error != null -> {
                                emit(ApiState.Error(response.error.message))
                            }

                            response.candidates?.firstOrNull()?.content?.parts != null -> {
                                val parts = response.candidates.first().content.parts
                                parts.forEach { part ->
                                    part.text?.let { text ->
                                        if (part.thought == true) {
                                            emit(ApiState.Thinking(text))
                                        } else {
                                            outputText.append(text)
                                            emit(ApiState.Success(text))
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (responses.hasCandidateFinishReason(GOOGLE_FINISH_REASON_MAX_TOKENS)) emit(ApiState.OutputTruncated)
                    val usage = googleUsageFromResponses(
                        responses = responses,
                        request = prepared.request,
                        outputText = outputText.toString(),
                        platform = platform,
                        label = "Google"
                    )
                    usageLedgerRecorder.recordActual(
                        usage = usage,
                        platform = platform,
                        category = if (scheduledExecution) UsageCategory.SCHEDULED else UsageCategory.CHAT,
                        chatId = userMessages.approvalChatId()
                    )
                    if (outputText.isNotBlank() || !usage.isEstimated || emitEstimatedUsageWithoutOutput) {
                        emit(ApiState.UsageUpdated(usage))
                    }
                }
            },
            continueRequest = { initial, text, _ ->
                initial.copy(request = initial.request.continueOutput(text))
            },
            sourceMetadata = { it.sources }
        ).catch { e ->
            if (e is CancellationException) throw e
            emit(ApiState.Error(e.message ?: "未知错误", cause = e.takeIf { it.isChatNetworkFailure() }))
        }.onCompletion { cause ->
            if (cause == null) emit(ApiState.Done)
        }
    } catch (e: Exception) {
        flowOf(ApiState.Error(e.message ?: "完成会话失败"))
    }

    private suspend fun transformMessageV2ToGoogle(
        message: MessageV2,
        role: GoogleRole,
        platformUid: String,
        temporalPrefix: String? = null,
        isCurrentTurn: Boolean = false
    ): Content {
        val parts = mutableListOf<Part>()
        val rawBase = if (role == GoogleRole.USER) message.content else message.sendableAssistantContent()
        val temporalBase = if (role == GoogleRole.USER) {
            TemporalAwareness.prependTemporalPrefix(rawBase, temporalPrefix, isCurrentTurn)
        } else {
            rawBase
        }
        val messageContent = composeMessageTextWithDocuments(
            message = message,
            baseText = temporalBase
        )

        // Add text content
        if (messageContent.isNotBlank()) {
            parts.add(Part.text(messageContent))
        }

        // Add file content (images)
        message.attachments.forEach { attachment ->
            val providerRef = attachment.providerRefFor(platformUid)
            if (providerRef?.remoteType == cn.nabr.chatwithchat.data.model.AttachmentRemoteType.GOOGLE_FILE) {
                parts.add(Part.fileData(providerRef.mimeType, providerRef.remoteId))
            } else {
                val filePath = attachment.preparedFilePath.ifBlank { attachment.localFilePath }
                val mimeType = attachment.mimeType.ifBlank { FileUtils.getMimeType(context, filePath) }
                val encodedImage = getEncodedAttachment(filePath, mimeType)
                if (encodedImage != null) {
                    parts.add(Part.inlineData(encodedImage.mimeType, encodedImage.base64Data))
                }
            }
        }

        return Content(role = role, parts = parts)
    }

    /**
     * 把消息里的文字类附件在本地抽成正文，作为 `<attachment>` 块追加到消息文本后面。
     * 四个 provider transform 共用这一处，图片链路完全不受影响。
     */
    private suspend fun composeMessageTextWithDocuments(message: MessageV2, baseText: String): String {
        if (message.attachments.isEmpty()) return baseText

        val sections = message.attachments.mapNotNull { attachment ->
            val filePath = attachment.preparedFilePath.ifBlank { attachment.localFilePath }
            val mimeType = attachment.mimeType.ifBlank { FileUtils.getMimeType(context, filePath) }
            if (!FileUtils.isTextDocumentMimeType(mimeType)) return@mapNotNull null
            val documentText = DocumentTextExtractor.extract(context, filePath, mimeType) ?: return@mapNotNull null
            DocumentPromptComposer.DocumentSection(
                name = AttachmentNaming.attachmentDisplayName(attachment.resolvedDisplayName),
                mimeType = mimeType,
                text = documentText.text,
                truncated = documentText.truncated
            )
        }

        return DocumentPromptComposer.compose(baseText, sections)
    }

    private suspend fun getEncodedAttachment(filePath: String, mimeType: String): FileUtils.EncodedImage? {
        if (!FileUtils.isInlineImageMimeType(mimeType)) return null
        AttachmentPayloadCache.get(filePath)?.let { return it }

        return withContext(Dispatchers.IO) {
            FileUtils.encodeFileForUpload(context, filePath, mimeType)?.also { encodedImage ->
                AttachmentPayloadCache.put(filePath, encodedImage)
            }
        }
    }

    private suspend fun prepareMessagesForPlatform(
        messages: List<MessageV2>,
        platform: PlatformV2
    ): List<MessageV2> {
        val updatedMessages = messages.map { attachmentUploadCoordinator.ensureMessageAttachmentsForPlatform(it, platform) }
        val changedMessages = updatedMessages
            .zip(messages)
            .mapNotNull { (updated, original) -> updated.takeIf { it != original } }

        if (changedMessages.isNotEmpty()) {
            messageV2Dao.editMessages(*changedMessages.toTypedArray())
            indexVisualAssetsForMessages(changedMessages)
        }

        return updatedMessages
    }

    override suspend fun fetchChatList(): List<ChatRoom> = chatRoomDao.getChatRooms()

    override suspend fun fetchChatListV2(): List<ChatRoomV2> = chatRoomV2Dao.getChatRooms()

    override suspend fun searchChatsV2(query: String): List<ChatRoomV2> {
        if (query.isBlank()) {
            return chatRoomV2Dao.getChatRooms()
        }

        // Search by title
        val titleMatches = chatRoomV2Dao.searchChatRoomsByTitle(query)

        // Search by message content and get chat IDs
        val messageMatchChatIds = messageV2Dao.searchMessagesByContent(query)

        // Get all chat rooms and filter by message match IDs
        val allChatRooms = chatRoomV2Dao.getChatRooms()
        val messageMatches = allChatRooms.filter { it.id in messageMatchChatIds }

        // Combine results and remove duplicates, maintaining order by updatedAt
        return (titleMatches + messageMatches)
            .distinctBy { it.id }
            .sortedByDescending { it.updatedAt }
    }

    override suspend fun fetchMessages(chatId: Int): List<Message> = messageDao.loadMessages(chatId)

    override suspend fun fetchMessagesV2(chatId: Int): List<MessageV2> = messageV2Dao.loadMessages(chatId)

    override suspend fun findChatIdByInitialRequestId(initialRequestId: Int): Int? =
        messageV2Dao.findChatIdByInitialRequestId(initialRequestId)

    override suspend fun fetchChatPlatformModels(chatId: Int): Map<String, ChatPlatformConfig> = chatPlatformModelV2Dao.getByChatId(chatId).associate {
        it.platformUid to ChatPlatformConfig(
            platformUid = it.platformUid,
            model = it.model,
            reasoningMode = ReasoningMode.fromStorageValue(it.reasoningMode)
        )
    }

    override suspend fun saveChatPlatformModels(chatId: Int, models: Map<String, ChatPlatformConfig>) {
        val rows = models
            .filterKeys { it.isNotBlank() }
            .mapNotNull { (platformUid, config) ->
                val sanitizedModel = config.model.trim()
                if (sanitizedModel.isBlank()) return@mapNotNull null

                ChatPlatformModelV2(
                    chatId = chatId,
                    platformUid = platformUid,
                    model = sanitizedModel,
                    reasoningMode = config.reasoningMode.storageValue
                )
            }

        if (rows.isNotEmpty()) {
            chatPlatformModelV2Dao.upsertAll(*rows.toTypedArray())
        }
    }

    override suspend fun migrateToChatRoomV2MessageV2() {
        val leftOverChatRoomV2s = chatRoomV2Dao.getChatRooms()
        leftOverChatRoomV2s.forEach { chatPlatformModelV2Dao.deleteByChatId(it.id) }
        chatRoomV2Dao.deleteChatRooms(*leftOverChatRoomV2s.toTypedArray())

        val chatList = fetchChatList()
        val platforms = settingRepository.fetchPlatformV2s()
        val apiTypeMap = mutableMapOf<ApiType, String>()
        val configByPlatformUid = mutableMapOf<String, ChatPlatformConfig>()

        platforms.forEach { platform ->
            configByPlatformUid[platform.uid] = ChatPlatformConfig(
                platformUid = platform.uid,
                model = platform.model,
                reasoningMode = platform.defaultReasoningMode()
            )
            when (platform.name) {
                "OpenAI" -> apiTypeMap[ApiType.OPENAI] = platform.uid
                "GLM" -> apiTypeMap[ApiType.GLM] = platform.uid
                "Anthropic" -> apiTypeMap[ApiType.ANTHROPIC] = platform.uid
                "Google" -> apiTypeMap[ApiType.GOOGLE] = platform.uid
                "Groq" -> apiTypeMap[ApiType.GROQ] = platform.uid
                "Ollama" -> apiTypeMap[ApiType.OLLAMA] = platform.uid
            }
        }

        chatList.forEach { chatRoom ->
            val messages = messageDao.loadMessages(chatRoom.id).map { m ->
                MessageV2(
                    id = m.id,
                    chatId = m.chatId,
                    content = m.content,
                    attachments = listOf(),
                    revisions = listOf(),
                    linkedMessageId = m.linkedMessageId,
                    platformType = m.platformType?.let { apiTypeMap[it] },
                    createdAt = m.createdAt
                )
            }

            val enabledPlatformUids = chatRoom.enabledPlatform.mapNotNull { apiTypeMap[it] }.filter { it.isNotBlank() }
            chatRoomV2Dao.addChatRoom(
                ChatRoomV2(
                    id = chatRoom.id,
                    title = chatRoom.title,
                    enabledPlatform = enabledPlatformUids,
                    createdAt = chatRoom.createdAt,
                    updatedAt = chatRoom.createdAt
                )
            )

            val modelRows = enabledPlatformUids.map { platformUid ->
                val config = configByPlatformUid[platformUid] ?: ChatPlatformConfig(
                    platformUid = platformUid,
                    model = "",
                    reasoningMode = ReasoningMode.AUTO
                )
                ChatPlatformModelV2(
                    chatId = chatRoom.id,
                    platformUid = platformUid,
                    model = config.model,
                    reasoningMode = config.reasoningMode.storageValue
                )
            }

            if (modelRows.isNotEmpty()) {
                chatPlatformModelV2Dao.upsertAll(*modelRows.toTypedArray())
            }

            messageV2Dao.addMessages(*messages.toTypedArray())
        }
    }

    override fun generateDefaultChatTitle(messages: List<MessageV2>): String? = messages.sortedBy { it.createdAt }.firstOrNull { it.platformType == null }?.content?.replace('\n', ' ')?.take(50)

    override suspend fun updateChatTitle(chatRoom: ChatRoomV2, title: String) {
        // Title-only write: renaming a chat is not "using" it, so `updated_at` must keep its stored
        // value rather than being overwritten by whatever the caller's copy of the row happens to hold.
        val normalizedTitle = title.replace('\n', ' ').take(50)
        chatRoomV2Dao.updateChatRoomTitle(chatRoom.id, normalizedTitle)
        accountSyncLocalRecorder?.recordChat(chatRoom.copy(title = normalizedTitle))
        enqueueHistoryReconciliation(chatRoom.id)
    }

    override suspend fun saveChat(chatRoom: ChatRoomV2, messages: List<MessageV2>, chatPlatformModels: Map<String, ChatPlatformConfig>): ChatRoomV2 =
        saveChatWithActiveBranch(chatRoom, messages, chatPlatformModels, messages.lastOrNull { it.platformType == null })

    override suspend fun saveChatWithActiveBranch(
        chatRoom: ChatRoomV2,
        messages: List<MessageV2>,
        chatPlatformModels: Map<String, ChatPlatformConfig>,
        activeBranchHead: MessageV2?
    ): ChatRoomV2 {
        val savedAt = System.currentTimeMillis() / 1000
        if (chatRoom.id == 0) {
            val savedChat = runInChatTransaction {
                val chatId = chatRoomV2Dao.addChatRoom(chatRoom)
                val updatedMessages = messages.map { it.copy(chatId = chatId.toInt()) }
                messageV2Dao.addMessages(*updatedMessages.toTypedArray())
                val persistedAfterInsert = messageV2Dao.loadMessages(chatId.toInt())
                val activeHeadId = persistedAfterInsert.firstOrNull { candidate -> sameBranchHead(candidate, activeBranchHead) }?.id ?: 0
                saveChatPlatformModels(
                    chatId = chatId.toInt(),
                    models = chatPlatformModels.filterKeys { it in chatRoom.enabledPlatform }
                )

                val savedChatRoom = chatRoom.copy(
                    id = chatId.toInt(),
                    title = updatedMessages[0].content.replace('\n', ' ').take(50),
                    updatedAt = savedAt,
                    activeBranchHeadId = activeHeadId
                )
                chatRoomV2Dao.editChatRoom(savedChatRoom)

                savedChatRoom
            }
            indexVisualAssetsForChat(savedChat.id)
            accountSyncLocalRecorder?.recordChat(savedChat)
            enqueueHistoryReconciliation(savedChat.id)
            return savedChat
        }

        val savedChat = runInChatTransaction {
            val savedMessages = fetchMessagesV2(chatRoom.id)
            val updatedMessages = messages.map { it.copy(chatId = chatRoom.id) }

            val shouldBeUpdated = updatedMessages.filter { m ->
                m.id > 0 && savedMessages.firstOrNull { it.id == m.id && it != m } != null
            }
            val shouldBeAdded = updatedMessages.filter { m ->
                m.id <= 0 || savedMessages.none { it.id == m.id }
            }
            if (shouldBeAdded.isNotEmpty()) messageV2Dao.addMessages(*shouldBeAdded.toTypedArray())
            val persistedAfterInsert = messageV2Dao.loadMessages(chatRoom.id)
            val resolvedHeadId = when {
                activeBranchHead == null -> chatRoom.activeBranchHeadId
                else -> persistedAfterInsert.firstOrNull { candidate -> sameBranchHead(candidate, activeBranchHead) }?.id
                    ?: chatRoom.activeBranchHeadId
            }

            // Keep rows omitted from this active path: they may belong to a recoverable sibling branch.
            val touchedChatRoom = chatRoom.copy(updatedAt = savedAt, activeBranchHeadId = resolvedHeadId)
            chatRoomV2Dao.editChatRoom(touchedChatRoom)
            messageV2Dao.editMessages(*shouldBeUpdated.toTypedArray())
            saveChatPlatformModels(
                chatId = chatRoom.id,
                models = chatPlatformModels.filterKeys { it in chatRoom.enabledPlatform }
            )

            touchedChatRoom
        }
        indexVisualAssetsForChat(savedChat.id)
        accountSyncLocalRecorder?.recordChat(savedChat)
        enqueueHistoryReconciliation(savedChat.id)
        return savedChat
    }

    override suspend fun saveChatWithTextSkillInvocation(
        chatRoom: ChatRoomV2,
        messages: List<MessageV2>,
        chatPlatformModels: Map<String, ChatPlatformConfig>,
        snapshot: TextSkillInvocationSnapshot
    ): ChatRoomV2 {
        require(messages.any { it.platformType == null }) { "Skill invocation is missing its user message." }
        val dao = requireNotNull(textSkillDao) { "Text Skill storage is unavailable." }
        val savedChatRoom = saveChat(chatRoom, messages, chatPlatformModels)
        val persistedUserMessage = messageV2Dao.loadMessages(savedChatRoom.id)
            .firstOrNull { message -> message.id == savedChatRoom.activeBranchHeadId }
            ?: messageV2Dao.loadMessages(savedChatRoom.id)
                .asSequence()
                .filter { message -> message.platformType == null }
                .maxByOrNull(MessageV2::id)
            ?: throw IllegalStateException("The Skill invocation user message was not persisted.")
        dao.insertInvocation(
            MessageTextSkillInvocation(
                userMessageId = persistedUserMessage.id,
                chatId = savedChatRoom.id,
                snapshotSchemaVersion = snapshot.schemaVersion,
                snapshotJson = toolProtocolJson.encodeToString(snapshot),
                promptHash = snapshot.promptHash
            )
        )
        indexVisualAssetsForChat(savedChatRoom.id)
        enqueueHistoryReconciliation(savedChatRoom.id)
        return savedChatRoom
    }

    override suspend fun duplicateChatV2(chatRoom: ChatRoomV2): ChatRoomV2 {
        val duplicatedTitle = "${chatRoom.title}（副本）".take(50)
        val duplicatedChatId = chatRoomV2Dao.addChatRoom(
            ChatRoomV2(title = duplicatedTitle, enabledPlatform = chatRoom.enabledPlatform)
        ).toInt()
        val messages = fetchMessagesV2(chatRoom.id).map { message ->
            message.copy(id = 0, chatId = duplicatedChatId, linkedMessageId = 0)
        }
        if (messages.isNotEmpty()) messageV2Dao.addMessages(*messages.toTypedArray())
        indexVisualAssetsForChat(duplicatedChatId)
        saveChatPlatformModels(duplicatedChatId, fetchChatPlatformModels(chatRoom.id))
        enqueueHistoryReconciliation(duplicatedChatId)
        val duplicated = chatRoom.copy(
            id = duplicatedChatId,
            title = duplicatedTitle,
            activeBranchHeadId = 0,
            createdAt = System.currentTimeMillis() / 1000,
            updatedAt = System.currentTimeMillis() / 1000
        )
        accountSyncLocalRecorder?.recordChat(duplicated)
        return duplicated
    }

    override suspend fun deleteChats(chatRooms: List<ChatRoom>) {
        chatRoomDao.deleteChatRooms(*chatRooms.toTypedArray())
    }

    override suspend fun deleteChatsV2(chatRooms: List<ChatRoomV2>) {
        chatRooms.forEach { chatHistoryIndexCoordinator?.invalidateDeletedChat(it.id) }
        chatRooms.forEach { accountSyncLocalRecorder?.deleteChat(it) }
        chatRoomV2Dao.deleteChatRooms(*chatRooms.toTypedArray())
        runCatching { visualAssetGarbageCollector?.collect() }
    }

    override suspend fun fetchSessionTextSkillBindings(chatId: Int): List<SessionTextSkillBinding> =
        textSkillDao?.loadSessionBindings(chatId).orEmpty()

    override suspend fun fetchSessionTextSkillBindingsForPackage(packageId: String): List<SessionTextSkillBinding> =
        textSkillDao?.loadBindingsForPackage(packageId).orEmpty()

    override suspend fun saveSessionTextSkillBinding(binding: SessionTextSkillBinding) {
        requireNotNull(textSkillDao) { "Text Skill storage is unavailable." }.upsertBinding(binding)
    }

    override suspend fun setSessionTextSkillBindingEnabled(
        chatId: Int,
        packageId: String,
        skillId: String,
        variantKey: String,
        enabled: Boolean
    ) {
        requireNotNull(textSkillDao) { "Text Skill storage is unavailable." }
            .setBindingEnabled(chatId, packageId, skillId, variantKey, enabled)
    }

    override suspend fun removeSessionTextSkillBinding(chatId: Int, packageId: String, skillId: String, variantKey: String) {
        requireNotNull(textSkillDao) { "Text Skill storage is unavailable." }
            .removeBinding(chatId, packageId, skillId, variantKey)
    }

    override suspend fun disableTextSkillBindingsForPackage(packageId: String) {
        textSkillDao?.disableBindingsForPackage(packageId)
    }

    override suspend fun textSkillBindingCount(packageId: String): Int = textSkillDao?.countBindingsForPackage(packageId) ?: 0

    override suspend fun saveTextSkillInvocation(
        userMessageId: Int,
        chatId: Int,
        snapshot: TextSkillInvocationSnapshot
    ) {
        require(userMessageId > 0 && chatId > 0) { "Skill invocation requires a persisted user message." }
        val dao = requireNotNull(textSkillDao) { "Text Skill storage is unavailable." }
        runInChatTransaction {
            dao.insertInvocation(
                MessageTextSkillInvocation(
                    userMessageId = userMessageId,
                    chatId = chatId,
                    snapshotSchemaVersion = snapshot.schemaVersion,
                    snapshotJson = toolProtocolJson.encodeToString(snapshot),
                    promptHash = snapshot.promptHash
                )
            )
        }
    }

    override suspend fun fetchTextSkillInvocation(userMessageId: Int): TextSkillInvocationSnapshot? =
        textSkillDao?.loadInvocation(userMessageId)
            ?.let { record -> runCatching { toolProtocolJson.decodeFromString<TextSkillInvocationSnapshot>(record.snapshotJson) }.getOrNull() }

    private suspend fun <T> runInChatTransaction(block: suspend () -> T): T =
        chatDatabaseV2?.withTransaction { block() } ?: block()

    private suspend fun enqueueHistoryReconciliation(chatId: Int) {
        val coordinator = chatHistoryIndexCoordinator ?: return
        try {
            coordinator.enqueueChatReconciliation(chatId)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Throwable) {
            // History indexing is derived state and must never block chat persistence.
        }
    }
}

private fun validateProviderMemoryPrompt(memoryPrompt: String?) {
    if (memoryPrompt.isNullOrBlank()) return

    require(!memoryPrompt.containsInternalMemoryMetadata()) {
        UNSAFE_PROVIDER_MEMORY_PROMPT_MESSAGE
    }
}

private const val UNSAFE_PROVIDER_MEMORY_PROMPT_MESSAGE =
    "Memory prompt contains internal metadata and cannot be sent to a provider."

internal fun createGroqChatCompletionRequest(
    messages: List<ChatMessage>,
    platform: PlatformV2,
    reasoningMode: ReasoningMode = platform.defaultReasoningMode()
): GroqChatCompletionRequest {
    val reasoningParameters = mapReasoningMode(platform, reasoningMode)

    return GroqChatCompletionRequest(
        model = platform.model,
        messages = messages,
        stream = platform.stream,
        temperature = platform.temperature,
        topP = platform.topP,
        reasoningEffort = reasoningParameters.groqReasoningEffort,
        reasoningFormat = reasoningParameters.groqReasoningFormat,
        includeReasoning = reasoningParameters.groqIncludeReasoning,
        streamOptions = ChatCompletionStreamOptions()
    )
}

internal fun isGroqGptOssModel(model: String): Boolean = isGptOssModel(model)

private const val MAX_SEARCH_QUERY_COUNT = 2
private const val OPENAI_FUNCTION_CALL_TYPE = "function_call"
private const val OPENAI_NATIVE_WEB_SEARCH_INSTRUCTION =
    "只有需要当前网页信息或核查来源时才调用 web_search。" +
        "query 应简洁，并加入有用的实体、主题、时间范围、地区、来源范围和一手来源词。" +
        "查询区域事实时优先使用用户的语言；不要用 web_search 查询本地日期、时间、时区、设备状态或应用设置。" +
        "回答采用网页信息时引用来源 URL：在所依据的句子后写成 Markdown 链接 [站点名](工具结果中的原样 URL)。"

/**
 * Ends with the rule the native paths were missing.
 *
 * The JSON fallback prompt has always said `Never use Markdown, XML, tool tags, or bare IDs`, twice. The
 * native paths said nothing of the kind, and the native paths are where a model was observed writing its
 * whole tool-call envelope into the answer text. Saying it costs a few tokens on every request of a tool
 * turn; a leak costs the round.
 *
 * A `stop` sequence would be stronger but is not usable here: the delimiter varies (`<|`, `<||`, `<｜`), the
 * only shared prefix would truncate any answer that discusses chat templates, and some providers build their
 * real tool-call channel out of those same tokens — a stop on them could cut a legitimate call in half.
 */
private const val OPENAI_NATIVE_GENERIC_TOOL_INSTRUCTION =
    "除非工具定义明确允许用于自主表达，否则只有最新用户请求确实需要相应能力时才调用工具。" +
        "参数保持简洁；仅凭对话即可回答的事实问题应直接作答。" +
        "调用工具只能走工具调用通道；不要把调用写进正文，也不要用标签或伪代码模拟调用。"
private const val OPENAI_NATIVE_FINAL_TOOL_INSTRUCTION =
    "不要再调用工具。相关时使用已有 function_call_output，并给出最终回答。" +
        "若请求较宽泛或不够具体但工具结果可用，请按最合理的默认范围直接回答，简短说明该范围，不要在给出有用内容前先追问。"

private data class ProviderRequestWithSources<T>(
    val request: T,
    val sources: List<MessageSourceMetadata>
)

private data class PromptTraceContext(
    val chatId: Int,
    val turnNumber: Int,
    val userMessageId: Int?,
    val platformUid: String,
    val platformName: String,
    val clientType: ClientType,
    val model: String
)

private data class SearchDecisionExecution(
    val finalAnswerPrompt: String?,
    val usage: TokenUsageRecord?
)

private data class ProviderConversationSnapshot(
    val context: ConversationContext,
    val runtimeContextPrompt: String,
    /**
     * The assembly decision behind [context]. Null only on the legacy fallback path. Carried so the
     * OpenAI native path can reach `nativeCompactionItemsJson` without rebuilding the context, and so
     * the UI can report what was compacted.
     */
    val managedContext: ContextBuildResult? = null,
    val temporalPlan: TemporalConversationPlan = TemporalConversationPlan()
)

private data class NativeToolRequestTemplates<T>(
    val user: T,
    val low: T
) {
    fun forPolicy(policy: ToolRoundReasoningPolicy): T = when (policy) {
        ToolRoundReasoningPolicy.USER -> user
        ToolRoundReasoningPolicy.LOW -> low
    }
}

private data class OpenAIResponsesNativeToolRequest(
    val model: String,
    val input: List<ResponseInputItem>,
    val instructions: String?,
    val temperature: Float?,
    val topP: Float?,
    val reasoning: ReasoningConfig?
) {
    fun toRequest(
        continuationItems: List<ResponseInputItem>,
        tools: List<ResponseTool>?,
        toolChoice: ResponseToolChoice?,
        extraInstruction: String? = null,
        /** The stored opaque compaction window, replayed ahead of everything else. */
        nativePrefixItems: List<ResponseInputItem> = emptyList(),
        contextManagement: List<ResponseContextManagement>? = null,
        /**
         * True once a compaction item covering [input] has been persisted, so the assembled turns
         * would only be re-sending history the server already folded.
         */
        assembledInputSuperseded: Boolean = false
    ): ResponsesRequest = ResponsesRequest(
        model = model,
        input = nativePrefixItems +
            (if (assembledInputSuperseded) input.currentUserMessageTail() else input) +
            continuationItems,
        stream = true,
        instructions = mergePromptSections(instructions, extraInstruction),
        temperature = temperature,
        topP = topP,
        reasoning = reasoning,
        tools = tools,
        toolChoice = toolChoice,
        contextManagement = contextManagement,
        // Stateless chaining: the window travels in the input array, so nothing needs to be retained
        // server-side. See ResponsesRequest.store.
        store = if (contextManagement != null) false else null
    )
}

/**
 * The trailing slice of an assembled input array starting at the newest user message.
 *
 * Kept verbatim even when a compaction item already covers it. The window is opaque, so there is no
 * way to verify from here that the question the user just asked survived the fold intact — and the
 * one thing a request must never do is drop the message it is supposed to be answering.
 */
private fun List<ResponseInputItem>.currentUserMessageTail(): List<ResponseInputItem> {
    val index = indexOfLast { item -> item is ResponseInputMessage && item.role == "user" }
    return if (index < 0) emptyList() else drop(index)
}

private data class OpenAIResponsesNativeRound(
    val networkFailure: Boolean,
    val events: List<ResponsesStreamEvent>,
    val errorMessage: String?,
    val droppedToolCallCount: Int,
    val lostToolCallEvidence: LostToolCallEvidence,
    val usage: TokenUsageRecord?
)

/**
 * Whether the stream announced a finished `function_call` output item.
 *
 * The Responses API has no `finish_reason: tool_calls`; a completed call item is the equivalent claim. If one
 * arrived and no call could be parsed out of the stream, the round wanted a tool and did not get one.
 */
private fun List<ResponsesStreamEvent>.hasFunctionCallOutputItem(): Boolean = any { event ->
    event is OutputItemDoneEvent && event.item.type == OPENAI_FUNCTION_CALL_TYPE
}

/** Only an explicit output-token limit is eligible for automatic continuation. */
private fun List<ResponsesStreamEvent>.hasIncompleteResponseStatus(): Boolean = any { event ->
    val response = when (event) {
        is ResponseIncompleteEvent -> event.response
        is ResponseCompletedEvent -> event.response
        else -> null
    }
    response?.incompleteDetails?.reason == "max_output_tokens"
}

private data class OpenAIChatCompletionsNativeToolRequest(
    val model: String,
    val messages: List<ChatMessage>,
    val temperature: Float?,
    val topP: Float?,
    val reasoningEffort: String?,
    val thinking: ChatCompletionThinkingConfig?,
    val streamOptions: ChatCompletionStreamOptions?
) {
    fun toRequest(
        continuationMessages: List<ChatMessage>,
        tools: List<ChatCompletionTool>?,
        toolChoice: ChatCompletionToolChoice?,
        extraInstruction: String? = null
    ): ChatCompletionRequest = ChatCompletionRequest(
        model = model,
        messages = messages.withAdditionalSystemInstruction(extraInstruction) + continuationMessages,
        stream = true,
        temperature = temperature,
        topP = topP,
        reasoningEffort = reasoningEffort,
        thinking = thinking,
        tools = tools,
        toolChoice = toolChoice,
        streamOptions = streamOptions
    )
}

private data class OpenAIChatCompletionsNativeRound(
    val networkFailure: Boolean,
    val chunks: List<ChatCompletionChunk>,
    val errorMessage: String?,
    val reasoningContent: String,
    val droppedToolCallCount: Int,
    val lostToolCallEvidence: LostToolCallEvidence,
    val usage: TokenUsageRecord?
)

private fun List<ChatCompletionChunk>.toolContinuationReasoning(): String = asSequence()
    .flatMap { chunk -> chunk.choices.orEmpty().asSequence() }
    .filter { choice -> choice.index == 0 }
    .mapNotNull { it.delta.reasoningText }
    .joinToString(separator = "")

/**
 * Whether any choice in the stream ended for [reason].
 *
 * Parsed since the DTO was written and read nowhere until now, which is why the tool loops could not tell a
 * model that had finished answering from one whose call never made it into the tool-call field.
 */
private fun List<ChatCompletionChunk>.hasFinishReason(reason: String): Boolean = any { chunk ->
    chunk.choices.orEmpty().any { choice -> choice.finishReason.equals(reason, ignoreCase = true) }
}

private const val OPENAI_FINISH_REASON_TOOL_CALLS = "tool_calls"
private const val OPENAI_FINISH_REASON_LENGTH = "length"

private fun String.isNativeToolRequestRejected(): Boolean {
    val normalized = lowercase()
    // Malformed tool definitions are configuration errors, not missing native tool support.
    if (normalized.contains("schema") || normalized.contains("invalid value") || normalized.contains("invalid parameter")) return false
    val namesNativeToolField = normalized.contains("tool") ||
        normalized.contains("function_call") ||
        normalized.contains("function call")
    val indicatesUnsupportedField = normalized.contains("unsupported") ||
        normalized.contains("unknown parameter") ||
        normalized.contains("not support") ||
        normalized.contains("not supported") ||
        normalized.contains("not allowed")
    return namesNativeToolField && indicatesUnsupportedField
}

private data class AnthropicNativeToolRequest(
    val model: String,
    val messages: List<InputMessage>,
    val maxTokens: Int,
    val systemPrompt: String?,
    val temperature: Float?,
    val topP: Float?,
    val thinking: ThinkingConfig?
) {
    fun toRequest(
        continuationMessages: List<InputMessage>,
        tools: List<AnthropicTool>?,
        toolChoice: AnthropicToolChoice?,
        extraInstruction: String? = null
    ): MessageRequest = MessageRequest(
        model = model,
        messages = messages + continuationMessages,
        maxTokens = maxTokens,
        stream = true,
        systemPrompt = mergePromptSections(systemPrompt, extraInstruction),
        temperature = temperature,
        topP = topP,
        thinking = thinking,
        tools = tools,
        toolChoice = toolChoice
    )
}

private data class AnthropicNativeRound(
    val networkFailure: Boolean,
    val chunks: List<MessageResponseChunk>,
    val errorMessage: String?,
    val droppedToolCallCount: Int,
    val lostToolCallEvidence: LostToolCallEvidence,
    val usage: TokenUsageRecord?
)

private fun MessageResponseChunk.thinkingStateOrNull(): ApiState.Thinking? {
    val text = when (this) {
        is ContentStartResponseChunk -> contentBlock.takeIf { it.type == ContentBlockType.THINKING }?.thinking
        is ContentDeltaResponseChunk -> delta.takeIf { it.type == ContentBlockType.THINKING_DELTA }?.thinking
        else -> null
    }
    return text?.takeIf { it.isNotEmpty() }?.let { ApiState.Thinking(it) }
}

/**
 * Whether the message stopped for [reason].
 *
 * `tool_use` is Anthropic's way of saying it stopped in order to call a tool. The adapter already reads it
 * for `hasToolCallIntent`; the loop needs the same fact to tell a call that went missing from an answer that
 * simply finished.
 */
private fun List<MessageResponseChunk>.hasStopReason(reason: StopReason): Boolean = asSequence()
    .filterIsInstance<MessageDeltaResponseChunk>()
    .any { chunk -> chunk.delta.stopReason == reason }

private fun List<GenerateContentResponse>.hasCandidateFinishReason(reason: String): Boolean = any { response ->
    response.candidates.orEmpty().any { candidate ->
        candidate.finishReason.equals(reason, ignoreCase = true)
    }
}

private const val GOOGLE_FINISH_REASON_MAX_TOKENS = "MAX_TOKENS"

private data class GoogleNativeToolRequest(
    val contents: List<Content>,
    val generationConfig: GenerationConfig?,
    val systemInstruction: Content?
) {
    fun toRequest(
        continuationContents: List<Content>,
        tools: List<GoogleTool>?,
        toolConfig: GoogleToolConfig?,
        extraInstruction: String? = null
    ): GenerateContentRequest = GenerateContentRequest(
        contents = contents + continuationContents,
        generationConfig = generationConfig,
        systemInstruction = systemInstruction.withAdditionalText(extraInstruction),
        tools = tools,
        toolConfig = toolConfig
    )
}

private data class GoogleNativeRound(
    val networkFailure: Boolean,
    val responses: List<GenerateContentResponse>,
    val errorMessage: String?,
    val droppedToolCallCount: Int,
    val lostToolCallEvidence: LostToolCallEvidence,
    val usage: TokenUsageRecord?
)

private fun ChatCompletionRequest.systemPromptText(): String? = messages.systemPromptText()

private fun GroqChatCompletionRequest.systemPromptText(): String? = messages.systemPromptText()

private fun List<ChatMessage>.systemPromptText(): String? =
    filter { message -> message.role == OpenAIRole.SYSTEM }
        .mapNotNull { message ->
            (
                message.contentText ?: message.content
                    .filterIsInstance<OpenAITextContent>()
                    .joinToString(separator = "\n\n") { content -> content.text }
                )
                .takeIf { prompt -> prompt.isNotBlank() }
        }
        .takeIf { prompts -> prompts.isNotEmpty() }
        ?.joinToString(separator = "\n\n")

private fun GenerateContentRequest.systemInstructionText(): String? = systemInstruction
    ?.parts
    ?.mapNotNull { part -> part.text }
    ?.joinToString(separator = "\n\n")
    ?.takeIf { prompt -> prompt.isNotBlank() }

private fun List<ChatMessage>.withAdditionalSystemInstruction(extraInstruction: String?): List<ChatMessage> {
    val instruction = extraInstruction?.trim()?.takeIf { it.isNotBlank() } ?: return this
    val first = firstOrNull()
    return if (
        first?.role == OpenAIRole.SYSTEM &&
        first.toolCalls == null &&
        first.toolCallId == null &&
        first.contentText == null
    ) {
        listOf(first.copy(content = first.content + OpenAITextContent(instruction))) + drop(1)
    } else {
        listOf(
            ChatMessage(
                role = OpenAIRole.SYSTEM,
                content = listOf(OpenAITextContent(instruction))
            )
        ) + this
    }
}

private fun Content?.withAdditionalText(extraInstruction: String?): Content? {
    val instruction = extraInstruction?.trim()?.takeIf { it.isNotBlank() } ?: return this
    return this?.copy(parts = parts + Part.text(instruction))
        ?: Content(parts = listOf(Part.text(instruction)))
}

private fun SearchDecision.toWebSearchToolCalls(): List<ToolCall> = queries
    .map { it.trim() }
    .filter { it.isNotBlank() }
    .distinct()
    .take(MAX_SEARCH_QUERY_COUNT)
    .mapIndexed { index, query ->
        ToolCall(
            id = "search_decision_${index + 1}",
            name = ToolDefinition.WebSearch.name,
            arguments = toolProtocolJson.encodeToString(
                buildJsonObject {
                    put("query", JsonPrimitive(query))
                }
            )
        )
    }

private fun List<MessageSourceMetadata>.dedupeMessageSources(): List<MessageSourceMetadata> =
    mapNotNull { source -> source.safeDedupeKey()?.let { key -> key to source } }
        .distinctBy { (key, _) -> key }
        .map { (_, source) -> source }

/**
 * 供应商的提示词缓存只认逐字节相同的前缀，所以各段按变化频率从低到高排列：Core 与富文本契约是固定文本，
 * 平台提示词和 Skill 随用户配置变化，运行时日期按天变化，记忆、摘要和额外指令每轮都可能不同。
 * 富文本契约约有 37K 字符，此前排在最后，位于每轮都变的记忆之后，因此永远落在缓存前缀之外。
 */
internal fun chatSystemPrompt(
    platformSystemPrompt: String?,
    runtimeContextPrompt: String?,
    memoryPrompt: String?,
    contextSummary: String?,
    extraPrompt: String? = null,
    includeRichContentPrompt: Boolean = true,
    corePrompt: String = CoreSystemPrompt.TEXT,
    jsonToolRichContent: Boolean = false
): String? = mergePromptSections(
    corePrompt,
    if (includeRichContentPrompt) {
        RichContentPromptBuilder().let { builder ->
            if (jsonToolRichContent) builder.buildJsonAnswerContentPrompt() else builder.build()
        }
    } else {
        null
    },
    mergePromptSections(
        platformSystemPrompt,
        runtimeContextPrompt,
        memoryPrompt,
        contextSummary,
        extraPrompt
    )
)

internal fun mergeSystemPrompt(basePrompt: String?, memoryPrompt: String?): String? = mergePromptSections(basePrompt, memoryPrompt)

/** Capture the sending device's clock once per request (used for search decision and legacy cloud fallback). */
internal fun currentRuntimeContextPrompt(
    nowInstant: Instant = Instant.now(),
    zoneId: ZoneId = ZoneId.systemDefault()
): String {
    val now = ZonedDateTime.ofInstant(nowInstant, zoneId)
    return "运行时上下文：\n" +
        "- 当前本地日期：${now.format(RUNTIME_CONTEXT_DATE_FORMATTER)}（${now.zone.id}，${now.format(RUNTIME_CONTEXT_TIME_FORMATTER)}）。\n" +
        "- 日期、星期、时区和发送时刻以此为准，不要查询外部服务。"
}

private val RUNTIME_CONTEXT_TIME_FORMATTER = DateTimeFormatter.ofPattern("HH:mm XXX", Locale.ROOT)

private val RUNTIME_CONTEXT_DATE_FORMATTER: DateTimeFormatter =
    DateTimeFormatter.ofPattern("yyyy-MM-dd EEEE", Locale.SIMPLIFIED_CHINESE)

internal fun openAINativeToolInstruction(
    activeToolDefinitions: List<ToolDefinition>,
    config: ToolLoopConfig = ToolLoopConfig.Default
): String {
    val webInstruction = OPENAI_NATIVE_WEB_SEARCH_INSTRUCTION.takeIf {
        activeToolDefinitions.any { definition -> definition.name == ToolDefinition.WebSearch.name }
    }
    val priorityInstruction = toolSelectionPriorityRules(activeToolDefinitions)
        .joinToString(separator = "")
        .takeIf(String::isNotBlank)
    val stickerInstruction = stickerToolUsageRules(activeToolDefinitions)
        .joinToString(separator = " ")
        .takeIf(String::isNotBlank)
    return listOfNotNull(
        OPENAI_NATIVE_GENERIC_TOOL_INSTRUCTION,
        nativeToolCallBudgetInstruction(config),
        webInstruction,
        priorityInstruction,
        stickerInstruction
    ).joinToString(separator = "\n\n")
}

/**
 * The per-round call cap, which the native paths never used to mention.
 *
 * The JSON fallback prompt has always stated it (`ToolPromptBuilder.buildJsonFallbackPrompt`); the native
 * ones enforced it and stayed silent, so a model that batched more calls than allowed was penalised for a
 * rule it was never given.
 */
private fun nativeToolCallBudgetInstruction(config: ToolLoopConfig): String {
    val maxCallsPerRound = config.maxToolCallsPerRound.coerceAtLeast(1)
    return "相互独立的调用可放进同一次响应（最多 $maxCallsPerRound 个），超出的不会执行；" +
        "后一步依赖前一步结果时留到下一次响应。"
}

private fun nativeToolScopeInstruction(toolDefinitions: List<ToolDefinition>): String? = buildList {
    val toolNames = toolDefinitions.map(ToolDefinition::name).toSet()
    if (ToolDefinition.DiscoverTools.name in toolNames) {
        add(
            "只有本次请求中列出的 functions 可以执行。" +
                "所需能力未列出时先调用 discover_tools；返回的 functions 只能从下一次响应开始使用。"
        )
    }
    if (ToolDefinition.WebSearch.name in toolNames) {
        add("调用 web_search 时，使用聚焦的 query，并加入有用的实体、日期、地点和来源词。")
    }
}.joinToString(separator = "\n")
    .takeIf(String::isNotBlank)

/**
 * Which tools stay declared on the final-answer request, as name-only stubs.
 *
 * The final round used to send no tools at all, which is what gave a model that was not finished a reason to
 * write its next call out as prose: the history is full of `tool_calls` and tool results, then the interface
 * they belong to vanishes. Declaring them again with a "must not call" choice leaves nothing to improvise
 * around.
 *
 * Two economies keep that from being expensive, because the first cut of this measured at roughly 350 extra
 * estimated tokens on every native tool turn — more than the leak it guards against is worth:
 *  - only the tools that actually ran are named, since those are the ones the history references;
 *  - descriptions and parameter schemas are dropped. `tool_choice` forbids calling, so nothing can consume a
 *    schema, and the full sticker pair alone was 803 chars of it.
 *
 * Empty means nothing ran, so there is no history to be coherent with and the old no-tools request is right.
 *
 * Worth being clear about the evidence: that a declared-but-disabled interface discourages the prose
 * fallback is a hypothesis about model behaviour, not something measured here. The deterministic backstop is
 * recovering the prose call itself.
 */
private fun List<ToolDefinition>.declaredForFinalAnswer(results: List<ToolResult>): List<ToolDefinition> {
    val usedToolNames = results.mapTo(mutableSetOf(), ToolResult::name)
    return filter { definition -> definition.name in usedToolNames }
        .map { definition ->
            ToolDefinition(
                name = definition.name,
                description = "",
                parameters = ToolDefinition.Parameters()
            )
        }
}

private fun nativeFinalToolInstruction(results: Collection<ToolResult>): String = listOfNotNull(
    OPENAI_NATIVE_FINAL_TOOL_INSTRUCTION,
    stickerFinalAnswerInstruction(results)
).joinToString(separator = "\n\n")

/**
 * Tells the model which of its calls did not run, so it can reissue them.
 *
 * Delivered as an instruction rather than a synthetic tool result because a dropped call has no id to
 * attach one to: the assistant continuation message is built from the calls that survived bounding
 * (`OpenAIChatCompletionsToolAdapter.continuationMessages`), and a tool message referencing an id that is
 * not in it is a protocol error.
 */
private fun nativeDroppedToolCallInstruction(
    executedCallCount: Int,
    droppedCallCount: Int
): String? {
    if (droppedCallCount <= 0) return null
    return "上一轮你提交了 ${executedCallCount + droppedCallCount} 个工具调用，" +
        "只执行了前 $executedCallCount 个，其余 $droppedCallCount 个未执行（超出单轮上限或与已有调用重复）。" +
        "仍然需要的请在本轮重新提交。"
}

private fun ToolRoundReasoningPolicy.resolve(userMode: ReasoningMode): ReasoningMode = when (this) {
    ToolRoundReasoningPolicy.USER -> userMode
    ToolRoundReasoningPolicy.LOW -> ReasoningMode.LOW
}

internal fun mergePromptSections(vararg sections: String?): String? {
    val envelopePosition = sections.indexOfFirst { section -> TextSkillPromptEnvelope.parse(section) != null }
    val envelope = sections.getOrNull(envelopePosition)?.let(TextSkillPromptEnvelope::parse)
    val withoutEnvelope = sections.filterIndexed { index, _ -> index != envelopePosition }
        .mapNotNull { section -> section?.trim()?.takeIf { it.isNotBlank() } }
        .toMutableList()
    if (envelope != null && envelopePosition >= 0) {
        // The normal provider call shape is platform prompt, runtime context, memory, summary. Put
        // explicit user-selected Skills directly after the platform prompt without changing the
        // established position of runtime context or memory for requests without Skills.
        val precedingCount = sections.take(envelopePosition).count { !it.isNullOrBlank() }
        val memoryInsertionIndex = precedingCount.coerceIn(0, withoutEnvelope.size)
        envelope.memoryPrompt?.trim()?.takeIf { it.isNotBlank() }?.let { memory ->
            withoutEnvelope.add(memoryInsertionIndex, memory)
        }
        val skillInsertionIndex = if (sections.firstOrNull().isNullOrBlank()) 0 else 1
        withoutEnvelope.add(skillInsertionIndex.coerceAtMost(withoutEnvelope.size), envelope.textSkillPrompt)
    }
    return withoutEnvelope.takeIf { it.isNotEmpty() }?.joinToString(separator = "\n\n")
}

private const val VISUAL_ASSET_CATALOG_LIMIT = 200

internal fun PlatformV2.supportsVisualAssetInput(): Boolean {
    val normalizedModel = model.trim().lowercase()
    return when (requestClientType) {
        ClientType.OPENAI,
        ClientType.ANTHROPIC,
        ClientType.GOOGLE -> true
        ClientType.GROQ,
        ClientType.GLM,
        ClientType.OLLAMA,
        ClientType.OPENROUTER,
        ClientType.CUSTOM -> VISION_MODEL_MARKERS.any(normalizedModel::contains)
    }
}

private val VISION_MODEL_MARKERS = listOf(
    "vision",
    "multimodal",
    "gemini",
    "claude",
    "gpt-4o",
    "gpt-4.1",
    "gpt-5",
    "o3",
    "o4",
    "llama-4",
    "llama4",
    "scout",
    "maverick",
    "llava",
    "qwen-vl",
    "qwen2.5-vl",
    "glm-4v",
    "glm-4.5v",
    "deepseek-flash",
    "deepseek-v4-flash",
    "deepseek-v4-pro"
)

private fun textSkillPromptEnvelope(textSkillPrompt: String?, memoryPrompt: String?): String? =
    if (textSkillPrompt.isNullOrBlank()) memoryPrompt else TextSkillPromptEnvelope.encode(textSkillPrompt, memoryPrompt)

private data class TextSkillPromptEnvelope(
    val textSkillPrompt: String,
    val memoryPrompt: String?
) {
    companion object {
        private const val PREFIX = "\u0000chatwithchat-text-skill-v1\u0000"
        private const val SEPARATOR = "\u0000chatwithchat-memory-v1\u0000"

        fun encode(textSkillPrompt: String, memoryPrompt: String?): String =
            PREFIX + textSkillPrompt + SEPARATOR + memoryPrompt.orEmpty()

        fun parse(value: String?): TextSkillPromptEnvelope? {
            if (value == null || !value.startsWith(PREFIX)) return null
            val payload = value.removePrefix(PREFIX)
            val separatorIndex = payload.indexOf(SEPARATOR)
            if (separatorIndex < 0) return null
            return TextSkillPromptEnvelope(
                textSkillPrompt = payload.substring(0, separatorIndex),
                memoryPrompt = payload.substring(separatorIndex + SEPARATOR.length).takeIf(String::isNotBlank)
            )
        }
    }
}

private fun List<MessageV2>.latestToolIntent(): String = lastOrNull()
    ?.effectiveContent()
    ?.trim()
    ?.take(MAX_TOOL_SCOPE_INTENT_CHARS)
    .orEmpty()

private const val MAX_TOOL_SCOPE_INTENT_CHARS = 1_000

internal fun MessageV2.sendableAssistantContent(): String {
    val strippedContent = stripAssistantErrorNote(semanticAssistantContent()).trim()
    return if (isAssistantErrorMessage(strippedContent)) "" else strippedContent
}

internal fun MessageV2.hasSendableAssistantPayload(): Boolean =
    sendableAssistantContent().isNotBlank() ||
        attachments.isNotEmpty() ||
        effectiveStickerRefs().isNotEmpty()

internal fun validateResponseInputPartsOrThrow(messageContent: String, partCount: Int, messageId: Int) {
    if (messageContent.isBlank() && partCount == 0) {
        throw IllegalStateException("消息没有可编码内容：messageId=$messageId")
    }
}

internal fun <T> streamPreparedApiState(
    prepare: suspend () -> T,
    stream: suspend (T) -> Flow<ApiState>,
    sourceMetadata: (T) -> List<MessageSourceMetadata> = { emptyList() },
    continueRequest: ((T, String, String) -> T)? = null
): Flow<ApiState> = flow {
    emit(ApiState.Loading)
    val preparedRequest = withContext(Dispatchers.Default) { prepare() }
    sourceMetadata(preparedRequest).dedupeMessageSources().takeIf { it.isNotEmpty() }?.let { sources ->
        emit(ApiState.SourcesUpdated(sources))
    }
    if (continueRequest == null) {
        withChatNetworkReconnect { emitAll(stream(preparedRequest)) }
    } else {
        var providerErrorEmitted = false
        val result = withOutputContinuation(preparedRequest, continueRequest) { request ->
            withChatNetworkReconnect {
                var truncated = false
                var usage: TokenUsageRecord? = null
                var error: String? = null
                stream(request).collect { state ->
                    when (state) {
                        ApiState.OutputTruncated -> truncated = true
                        is ApiState.UsageUpdated -> usage = state.usage
                        is ApiState.Error -> {
                            error = state.message
                            providerErrorEmitted = true
                            emit(state)
                        }
                        else -> emit(state)
                    }
                }
                OutputContinuationRound(Unit, truncated, usage, error)
            }
        }
        result.usage?.let { emit(ApiState.UsageUpdated(it)) }
        if (!providerErrorEmitted) result.errorMessage?.let { emit(ApiState.Error(it)) }
    }
}

private fun usageFromProviderOrEstimate(
    providerUsage: ProviderUsage?,
    requestText: () -> String,
    outputText: String,
    platform: PlatformV2,
    label: String
): TokenUsageRecord = providerUsage
    ?.toTokenUsageRecord(
        platform = platform,
        label = label
    )
    ?: TokenUsageEstimator.estimateRequestUsage(
        requestText = requestText(),
        outputText = outputText,
        platform = platform,
        label = label
    )

private fun openAIResponsesUsageFromEvents(
    events: List<ResponsesStreamEvent>,
    request: ResponsesRequest,
    outputText: String,
    platform: PlatformV2,
    label: String
): TokenUsageRecord = usageFromProviderOrEstimate(
    providerUsage = events.asReversed().firstNotNullOfOrNull { event ->
        when (event) {
            is ResponseCompletedEvent -> event.response.usage
            is ResponseFailedEvent -> event.response.usage
            is ResponseIncompleteEvent -> event.response.usage
            else -> null
        }
    },
    requestText = { NetworkClient.openAIJson.encodeToString(request) },
    outputText = outputText,
    platform = platform,
    label = label
)

private fun openAIChatUsageFromChunks(
    chunks: List<ChatCompletionChunk>,
    request: ChatCompletionRequest,
    outputText: String,
    platform: PlatformV2,
    label: String
): TokenUsageRecord = usageFromProviderOrEstimate(
    providerUsage = chunks.lastOrNull { chunk -> chunk.usage != null }?.usage,
    requestText = { NetworkClient.openAIJson.encodeToString(request) },
    outputText = outputText,
    platform = platform,
    label = label
)

private fun groqUsageFromChunks(
    chunks: List<cn.nabr.chatwithchat.data.dto.groq.response.GroqChatCompletionChunk>,
    request: GroqChatCompletionRequest,
    outputText: String,
    platform: PlatformV2,
    label: String
): TokenUsageRecord = usageFromProviderOrEstimate(
    providerUsage = chunks
        .mapNotNull { chunk -> chunk.usage ?: chunk.xGroq?.usage }
        .lastOrNull(),
    requestText = { NetworkClient.openAIJson.encodeToString(request) },
    outputText = outputText,
    platform = platform,
    label = label
)

private fun anthropicUsageFromChunks(
    chunks: List<MessageResponseChunk>,
    request: MessageRequest,
    outputText: String,
    platform: PlatformV2,
    label: String
): TokenUsageRecord {
    val startUsage = chunks
        .filterIsInstance<MessageStartResponseChunk>()
        .lastOrNull()
        ?.message
        ?.usage
    val deltaUsage = chunks
        .filterIsInstance<MessageDeltaResponseChunk>()
        .lastOrNull()
        ?.usage
    val inputTokens = startUsage?.inputTokens
    val providerUsage = if (inputTokens != null || deltaUsage != null || startUsage != null) {
        ProviderUsage(
            inputTokens = inputTokens ?: 0,
            outputTokens = deltaUsage?.outputTokens ?: startUsage?.outputTokens ?: 0,
            cacheReadInputTokens = startUsage?.cacheReadInputTokens,
            cacheCreationInputTokens = startUsage?.cacheCreationInputTokens
        )
    } else {
        null
    }

    return usageFromProviderOrEstimate(
        providerUsage = providerUsage,
        requestText = { kotlinx.serialization.json.Json.encodeToString(request) },
        outputText = outputText,
        platform = platform,
        label = label
    )
}

private fun googleUsageFromResponses(
    responses: List<GenerateContentResponse>,
    request: GenerateContentRequest,
    outputText: String,
    platform: PlatformV2,
    label: String
): TokenUsageRecord {
    val usageMetadata = responses.lastOrNull { response -> response.usageMetadata != null }?.usageMetadata
    val providerUsage = usageMetadata?.let { metadata ->
        ProviderUsage(
            promptTokens = metadata.promptTokenCount,
            completionTokens = (metadata.candidatesTokenCount ?: 0) + (metadata.thoughtsTokenCount ?: 0),
            totalTokens = metadata.totalTokenCount,
            cachedContentTokenCount = metadata.cachedContentTokenCount,
            thoughtsTokenCount = metadata.thoughtsTokenCount
        )
    }

    return usageFromProviderOrEstimate(
        providerUsage = providerUsage,
        requestText = { NetworkClient.json.encodeToString(request) },
        outputText = outputText,
        platform = platform,
        label = label
    )
}

private fun TokenUsageRecord.withToolAggregate(toolUsages: List<TokenUsageRecord>): TokenUsageRecord {
    val relatedUsages = toolUsages.map { usage -> usage.asToolRelated() }
    val toolInputTokens = relatedUsages.sumOf { usage -> usage.inputTokens }
    val toolOutputTokens = relatedUsages.sumOf { usage -> usage.outputTokens }
    val toolTotalTokens = relatedUsages.sumOf { usage -> usage.totalTokens }
    val cacheUsages = listOf(this) + toolUsages
    val knownCacheUsages = cacheUsages.filter { usage -> usage.cacheStatus == TokenCacheStatus.KNOWN }
    val cacheHitTokens = knownCacheUsages.sumOf { usage -> usage.cacheHitTokens ?: 0 }
        .takeIf { knownCacheUsages.isNotEmpty() }
    val cacheMissTokens = knownCacheUsages.sumOf { usage -> usage.cacheMissTokens ?: 0 }
        .takeIf { knownCacheUsages.isNotEmpty() }
    val cacheWriteTokens = cacheUsages.mapNotNull { usage -> usage.cacheWriteTokens }
        .sum()
        .takeIf { cacheUsages.any { usage -> usage.cacheWriteTokens != null } }
    val cacheStatus = when {
        knownCacheUsages.isEmpty() && cacheUsages.any { usage -> usage.cacheStatus == TokenCacheStatus.PARTIAL } ->
            TokenCacheStatus.PARTIAL
        knownCacheUsages.isEmpty() -> TokenCacheStatus.UNAVAILABLE
        cacheUsages.any { usage -> usage.cacheStatus != TokenCacheStatus.KNOWN } -> TokenCacheStatus.PARTIAL
        else -> TokenCacheStatus.KNOWN
    }
    return copy(
        toolInputTokens = toolInputTokens,
        toolOutputTokens = toolOutputTokens,
        toolTotalTokens = toolTotalTokens,
        isEstimated = isEstimated || relatedUsages.any { usage -> usage.isEstimated },
        details = relatedUsages.flatMap { usage -> usage.details },
        cacheHitTokens = cacheHitTokens,
        cacheMissTokens = cacheMissTokens,
        cacheWriteTokens = cacheWriteTokens,
        cacheStatus = cacheStatus
    )
}

private fun TokenUsageRecord.withAdditionalToolUsage(toolUsages: List<TokenUsageRecord>): TokenUsageRecord {
    val relatedUsages = toolUsages.map { usage -> usage.asToolRelated() }
    return withToolAggregate(toolUsages).copy(
        details = relatedUsages.flatMap { usage -> usage.details } + details
    )
}

private fun TokenUsageRecord.asToolRelated(): TokenUsageRecord = copy(
    toolInputTokens = inputTokens,
    toolOutputTokens = outputTokens,
    toolTotalTokens = totalTokens,
    details = details.map { detail -> detail.copy(isToolRelated = true) }
)

private fun aggregateToolUsage(
    currentAnswerUsage: TokenUsageRecord?,
    toolUsages: List<TokenUsageRecord>
): TokenUsageRecord? {
    val answerUsage = currentAnswerUsage ?: toolUsages.lastOrNull()?.copy(
        inputTokens = 0,
        outputTokens = 0,
        totalTokens = 0,
        details = emptyList()
    )
    return answerUsage?.withToolAggregate(toolUsages)
}

private fun chatCompletionStreamOptionsFor(platform: PlatformV2): ChatCompletionStreamOptions? = when (platform.requestClientType) {
    ClientType.OPENAI,
    ClientType.OPENROUTER -> ChatCompletionStreamOptions()
    ClientType.GLM,
    ClientType.GROQ,
    ClientType.OLLAMA,
    ClientType.ANTHROPIC,
    ClientType.GOOGLE,
    ClientType.CUSTOM -> null
}

/**
 * Conversation id used to scope approval grants, or 0 before the chat row exists.
 *
 * Zero deliberately disables grants rather than sharing one bucket across unsaved chats, which would let a
 * grant made in one conversation authorize calls in another.
 */
private fun List<MessageV2>.approvalChatId(): Int = lastOrNull()?.chatId?.takeIf { id -> id > 0 } ?: 0

private fun List<MessageV2>.memoryTurnKey(): String? = lastOrNull()
    ?.takeIf { message -> message.id > 0 && message.chatId > 0 }
    ?.let { message -> "chat:${message.chatId}:user:${message.id}" }

private fun sameBranchHead(candidate: MessageV2, head: MessageV2?): Boolean {
    if (head == null || candidate.platformType != null) return false
    if (head.id > 0) return candidate.id == head.id
    return candidate.content == head.content && candidate.createdAt == head.createdAt &&
        candidate.linkedMessageId == head.linkedMessageId && candidate.attachments == head.attachments
}
