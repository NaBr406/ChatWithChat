package cn.nabr.chatwithchat.data.repository

import android.content.ContextWrapper
import android.net.Uri
import cn.nabr.chatwithchat.data.context.ContextBuilder
import cn.nabr.chatwithchat.data.textskill.ChatRequestContext
import cn.nabr.chatwithchat.data.textskill.TextSkillInvocationSnapshot
import cn.nabr.chatwithchat.data.database.dao.ChatRoomV2Dao
import cn.nabr.chatwithchat.data.database.dao.MemoryMaintenanceJobDao
import cn.nabr.chatwithchat.data.database.dao.MemoryTurnBatchDao
import cn.nabr.chatwithchat.data.database.dao.MessageV2Dao
import cn.nabr.chatwithchat.data.database.entity.ChatRoomV2
import cn.nabr.chatwithchat.data.database.entity.MessageSourceMetadata
import cn.nabr.chatwithchat.data.database.entity.MessageStickerRef
import cn.nabr.chatwithchat.data.database.entity.MessageV2
import cn.nabr.chatwithchat.data.database.entity.PlatformV2
import cn.nabr.chatwithchat.data.debug.PromptTraceStage
import cn.nabr.chatwithchat.data.debug.PromptTraceStore
import cn.nabr.chatwithchat.data.dto.ApiState
import cn.nabr.chatwithchat.data.dto.ProviderUsage
import cn.nabr.chatwithchat.data.dto.anthropic.common.MessageRole
import cn.nabr.chatwithchat.data.dto.anthropic.common.TextContent as AnthropicTextContent
import cn.nabr.chatwithchat.data.dto.anthropic.common.ToolResultContent
import cn.nabr.chatwithchat.data.dto.anthropic.common.ToolUseContent
import cn.nabr.chatwithchat.data.dto.anthropic.request.AnthropicToolChoice
import cn.nabr.chatwithchat.data.dto.anthropic.request.MessageRequest
import cn.nabr.chatwithchat.data.dto.anthropic.response.ContentBlock
import cn.nabr.chatwithchat.data.dto.anthropic.response.ContentBlockType
import cn.nabr.chatwithchat.data.dto.anthropic.response.ContentDeltaResponseChunk
import cn.nabr.chatwithchat.data.dto.anthropic.response.ContentStartResponseChunk
import cn.nabr.chatwithchat.data.dto.anthropic.response.MessageDeltaResponseChunk
import cn.nabr.chatwithchat.data.dto.anthropic.response.MessageResponse
import cn.nabr.chatwithchat.data.dto.anthropic.response.MessageResponseChunk
import cn.nabr.chatwithchat.data.dto.anthropic.response.MessageStartResponseChunk
import cn.nabr.chatwithchat.data.dto.anthropic.response.StopReason
import cn.nabr.chatwithchat.data.dto.anthropic.response.StopReasonDelta
import cn.nabr.chatwithchat.data.dto.anthropic.response.Usage
import cn.nabr.chatwithchat.data.dto.anthropic.response.UsageDelta
import cn.nabr.chatwithchat.data.dto.google.common.Content
import cn.nabr.chatwithchat.data.dto.google.common.Part
import cn.nabr.chatwithchat.data.dto.google.common.Role as GoogleRole
import cn.nabr.chatwithchat.data.dto.google.request.GenerateContentRequest
import cn.nabr.chatwithchat.data.dto.google.request.GoogleToolConfig
import cn.nabr.chatwithchat.data.dto.google.response.Candidate
import cn.nabr.chatwithchat.data.dto.google.response.GenerateContentResponse
import cn.nabr.chatwithchat.data.dto.google.response.UsageMetadata
import cn.nabr.chatwithchat.data.dto.groq.request.GroqChatCompletionRequest
import cn.nabr.chatwithchat.data.dto.groq.response.GroqChatCompletionChunk
import cn.nabr.chatwithchat.data.dto.groq.response.GroqChoice
import cn.nabr.chatwithchat.data.dto.groq.response.GroqDelta
import cn.nabr.chatwithchat.data.dto.openai.common.Role as OpenAIRole
import cn.nabr.chatwithchat.data.dto.openai.common.TextContent as OpenAITextContent
import cn.nabr.chatwithchat.data.dto.openai.request.ChatCompletionRequest
import cn.nabr.chatwithchat.data.dto.openai.request.ChatCompletionToolChoice
import cn.nabr.chatwithchat.data.dto.openai.request.ChatMessage
import cn.nabr.chatwithchat.data.dto.openai.request.ResponseFunctionCallInputItem
import cn.nabr.chatwithchat.data.dto.openai.request.ResponseFunctionCallOutputItem
import cn.nabr.chatwithchat.data.dto.openai.request.ResponseInputContent
import cn.nabr.chatwithchat.data.dto.openai.request.ResponseInputMessage
import cn.nabr.chatwithchat.data.dto.openai.request.ResponseToolChoice
import cn.nabr.chatwithchat.data.dto.openai.request.ResponsesCompactRequest
import cn.nabr.chatwithchat.data.dto.openai.request.ResponsesRequest
import cn.nabr.chatwithchat.data.dto.openai.response.ChatCompletionChunk
import cn.nabr.chatwithchat.data.dto.openai.response.ChatCompletionFunctionCallDelta
import cn.nabr.chatwithchat.data.dto.openai.response.ChatCompletionToolCallDelta
import cn.nabr.chatwithchat.data.dto.openai.response.Choice
import cn.nabr.chatwithchat.data.dto.openai.response.Delta
import cn.nabr.chatwithchat.data.dto.openai.response.ErrorDetail
import cn.nabr.chatwithchat.data.dto.openai.response.FunctionCallArgumentsDoneEvent
import cn.nabr.chatwithchat.data.dto.openai.response.IncompleteDetails
import cn.nabr.chatwithchat.data.dto.openai.response.OutputTextDeltaEvent
import cn.nabr.chatwithchat.data.dto.openai.response.ReasoningSummaryTextDeltaEvent
import cn.nabr.chatwithchat.data.dto.openai.response.ReasoningTextDeltaEvent
import cn.nabr.chatwithchat.data.dto.openai.response.ResponseCompletedEvent
import cn.nabr.chatwithchat.data.dto.openai.response.ResponseError
import cn.nabr.chatwithchat.data.dto.openai.response.ResponseFailedEvent
import cn.nabr.chatwithchat.data.dto.openai.response.ResponseIncompleteEvent
import cn.nabr.chatwithchat.data.dto.openai.response.ResponseObject
import cn.nabr.chatwithchat.data.dto.openai.response.ResponsesCompactResult
import cn.nabr.chatwithchat.data.dto.openai.response.ResponsesStreamEvent
import cn.nabr.chatwithchat.data.memory.MemoryMaintenanceScheduler
import cn.nabr.chatwithchat.data.memory.MemoryMaintenanceWorkEnqueuer
import cn.nabr.chatwithchat.data.memory.MemoryTurnBatchScheduler
import cn.nabr.chatwithchat.data.model.ApiProtocol
import cn.nabr.chatwithchat.data.model.ChatAttachment
import cn.nabr.chatwithchat.data.model.ClientType
import cn.nabr.chatwithchat.data.model.ReasoningMode
import cn.nabr.chatwithchat.data.model.ToolCallStrategy
import cn.nabr.chatwithchat.data.network.AnthropicAPI
import cn.nabr.chatwithchat.data.network.GoogleAPI
import cn.nabr.chatwithchat.data.network.GroqAPI
import cn.nabr.chatwithchat.data.network.NetworkClient
import cn.nabr.chatwithchat.data.network.OpenAIAPI
import cn.nabr.chatwithchat.data.network.ProviderEndpoint
import cn.nabr.chatwithchat.data.network.UploadedProviderFile
import cn.nabr.chatwithchat.data.prompt.CoreSystemPrompt
import cn.nabr.chatwithchat.data.richcontent.RichContentParser
import cn.nabr.chatwithchat.data.richcontent.RichContentPromptBuilder
import cn.nabr.chatwithchat.data.richcontent.RichNode
import cn.nabr.chatwithchat.data.sticker.StickerCatalogItem
import cn.nabr.chatwithchat.data.sticker.StickerImportBatchResult
import cn.nabr.chatwithchat.data.sticker.StickerItemMetadata
import cn.nabr.chatwithchat.data.sticker.StickerPresentationArtifact
import cn.nabr.chatwithchat.data.sticker.StickerRepository
import cn.nabr.chatwithchat.data.sticker.StickerResolution
import cn.nabr.chatwithchat.data.sticker.StickerSearchCandidate
import cn.nabr.chatwithchat.data.token.TokenUsageEstimator
import cn.nabr.chatwithchat.data.token.TokenUsageRecord
import cn.nabr.chatwithchat.data.tool.BuiltInTools
import cn.nabr.chatwithchat.data.tool.SearchStickersToolProvider
import cn.nabr.chatwithchat.data.tool.SendStickerToolProvider
import cn.nabr.chatwithchat.data.tool.ToolCall
import cn.nabr.chatwithchat.data.tool.ToolCallingMode
import cn.nabr.chatwithchat.data.tool.ToolDefinition
import cn.nabr.chatwithchat.data.tool.ToolDiscoveryMetadata
import cn.nabr.chatwithchat.data.tool.ToolEnablementOverrides
import cn.nabr.chatwithchat.data.tool.ToolExecutor
import cn.nabr.chatwithchat.data.tool.ToolExposure
import cn.nabr.chatwithchat.data.tool.ToolLoopConfig
import cn.nabr.chatwithchat.data.tool.ToolLoopOrchestrator
import cn.nabr.chatwithchat.data.tool.ToolProvider
import cn.nabr.chatwithchat.data.tool.ToolRegistry
import cn.nabr.chatwithchat.data.tool.ToolResult
import cn.nabr.chatwithchat.data.tool.ToolSecurityPolicy
import cn.nabr.chatwithchat.data.tool.ToolSource
import cn.nabr.chatwithchat.data.websearch.SearchDecisionModelClient
import cn.nabr.chatwithchat.data.websearch.SearchDecisionModelResponse
import cn.nabr.chatwithchat.data.websearch.SearchDecisionService
import cn.nabr.chatwithchat.data.websearch.WebPageExtractor
import cn.nabr.chatwithchat.data.websearch.WebSearchBackend
import cn.nabr.chatwithchat.data.websearch.WebSearchMode
import cn.nabr.chatwithchat.data.websearch.WebSearchRepository
import cn.nabr.chatwithchat.data.websearch.WebSearchResult
import cn.nabr.chatwithchat.presentation.ui.chat.ChatViewModel
import cn.nabr.chatwithchat.util.handleStates
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Proxy
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatRepositoryImplTest {

    @Test
    fun `continuation retains tool results without executing the tool again`() = runBlocking {
        val search = RecordingWebSearchRepository(Result.success(listOf(webSearchResult())))
        val api = RecordingOpenAIAPI(
            chatCompletionResponses = mutableListOf(
                chatToolCallFlow("search_1", ToolDefinition.WebSearch.name, """{"query":"svg"}"""),
                flowOf(ChatCompletionChunk(choices = listOf(Choice(0, Delta(content = "<sv"), "length")))),
                chatCompletionFlow("g/>")
            )
        )
        val states = createRepository(
            openAIAPI = api,
            webSearchRepository = search,
            settingRepository = settingRepository(WebSearchMode.Auto, ToolCallingMode.Auto)
        ).completeChat(
            listOf(MessageV2(content = "Draw SVG", platformType = null)),
            emptyList(),
            customPlatform().copy(toolCallStrategy = ToolCallStrategy.NATIVE)
        ).toList()
        assertEquals(listOf("svg"), search.queries)
        assertEquals("<svg/>", states.visibleBodyAfterStreamControls())
        assertEquals(3, api.chatCompletionRequests.size)
        val continuation = api.chatCompletionRequests.last()
        assertTrue(continuation.messages.any { it.role == OpenAIRole.TOOL && it.toolCallId == "search_1" })
        assertNull(continuation.tools)
        assertFalse(states.any { it is ApiState.Error })
    }

    @Test
    fun `output cap with a partial tool call fails without executing or retrying it`() = runBlocking {
        val search = RecordingWebSearchRepository()
        val api = RecordingOpenAIAPI(
            chatCompletionResponses = mutableListOf(
                flowOf(
                    ChatCompletionChunk(
                        choices = listOf(
                            Choice(
                                index = 0,
                                delta = Delta(
                                    toolCalls = listOf(
                                        ChatCompletionToolCallDelta(
                                            index = 0,
                                            id = "search_1",
                                            type = "function",
                                            function = ChatCompletionFunctionCallDelta(ToolDefinition.WebSearch.name, "{\"query\":")
                                        )
                                    )
                                ),
                                finishReason = "length"
                            )
                        )
                    )
                )
            )
        )
        val states = createRepository(
            openAIAPI = api,
            webSearchRepository = search,
            settingRepository = settingRepository(WebSearchMode.Auto, ToolCallingMode.Auto)
        ).completeChat(
            listOf(MessageV2(content = "search", platformType = null)),
            emptyList(),
            customPlatform().copy(toolCallStrategy = ToolCallStrategy.NATIVE)
        ).toList()
        assertTrue(search.queries.isEmpty())
        assertEquals(1, api.chatCompletionRequests.size)
        assertTrue(states.filterIsInstance<ApiState.Error>().any { it.message.contains("工具调用参数") })
    }

    @Test
    fun `assistant role event reaches chat before the answer in plain and tool modes`() = runBlocking {
        val modes = listOf(
            ToolCallingMode.Off to ToolCallStrategy.NATIVE,
            ToolCallingMode.Auto to ToolCallStrategy.NATIVE,
            ToolCallingMode.Auto to ToolCallStrategy.JSON
        )
        for ((mode, strategy) in modes) {
            val answer = if (strategy == ToolCallStrategy.JSON) {
                """{"type":"final_answer","content":"Final"}"""
            } else {
                "Final"
            }
            val api = RecordingOpenAIAPI(
                chatCompletionResponses = mutableListOf(
                    flowOf(
                        ChatCompletionChunk(choices = listOf(Choice(0, Delta(role = "assistant")))),
                        ChatCompletionChunk(choices = listOf(Choice(0, Delta(role = "assistant", content = answer), "stop")))
                    )
                )
            )
            val states = createRepository(
                openAIAPI = api,
                settingRepository = settingRepository(WebSearchMode.Off, mode)
            ).completeChat(
                userMessages = listOf(MessageV2(content = "Hello", platformType = null)),
                assistantMessages = emptyList(),
                platform = customPlatform().copy(toolCallStrategy = strategy)
            ).toList()

            val responseStart = states.indexOf(ApiState.ResponseStarted)
            assertTrue(responseStart in 0 until states.indexOfFirst { it is ApiState.Success })
            assertEquals(1, states.count { it == ApiState.ResponseStarted })
            assertEquals("Final", states.visibleBodyAfterStreamControls())
            assertFalse(states.any { it is ApiState.Thinking })
        }
    }

    @Test
    fun `chat output length continues in plain and native tool modes`() = runBlocking {
        for (mode in listOf(ToolCallingMode.Off, ToolCallingMode.Auto)) {
            val api = RecordingOpenAIAPI(
                chatCompletionResponses = mutableListOf(
                    flowOf(
                        ChatCompletionChunk(
                            choices = listOf(Choice(0, Delta(content = "<sv", reasoningContent = "plan"), "length")),
                            usage = ProviderUsage(promptTokens = 10, completionTokens = 5)
                        )
                    ),
                    chatCompletionFlow("g/>", ProviderUsage(promptTokens = 20, completionTokens = 3))
                )
            )
            val states = createRepository(
                openAIAPI = api,
                settingRepository = settingRepository(WebSearchMode.Off, mode)
            ).completeChat(
                listOf(MessageV2(content = "Draw SVG", platformType = null)),
                emptyList(),
                customPlatform().copy(toolCallStrategy = ToolCallStrategy.NATIVE)
            ).toList()
            assertEquals("<svg/>", states.visibleBodyAfterStreamControls())
            assertEquals(2, api.chatCompletionRequests.size)
            val next = api.chatCompletionRequests[1]
            assertEquals("<sv", next.messages[next.messages.lastIndex - 1].contentText)
            assertEquals("plan", next.messages[next.messages.lastIndex - 1].reasoningContent)
            assertEquals(OUTPUT_CONTINUATION_INSTRUCTION, next.messages.last().contentText)
            assertNull(next.tools)
            assertEquals(38, states.filterIsInstance<ApiState.UsageUpdated>().last().usage.totalTokens)
            assertEquals(1, states.count { it == ApiState.Done })
            assertFalse(states.any { it is ApiState.Error || it == ApiState.OutputTruncated })
        }
    }

    @Test
    fun `responses incomplete token limit continues in plain and native tool modes`() = runBlocking {
        for (mode in listOf(ToolCallingMode.Off, ToolCallingMode.Auto)) {
            val api = RecordingOpenAIAPI(
                responsesResponses = mutableListOf(
                    flowOf(
                        OutputTextDeltaEvent("item", 0, 0, "<sv"),
                        ResponseIncompleteEvent(
                            ResponseObject(
                                id = "first",
                                status = "incomplete",
                                incompleteDetails = IncompleteDetails("max_output_tokens"),
                                usage = ProviderUsage(inputTokens = 10, outputTokens = 5)
                            )
                        )
                    ),
                    responseTextFlow("g/>", ProviderUsage(inputTokens = 20, outputTokens = 3))
                )
            )
            val states = createRepository(
                openAIAPI = api,
                settingRepository = settingRepository(WebSearchMode.Off, mode)
            ).completeChat(
                listOf(MessageV2(content = "Draw SVG", platformType = null)),
                emptyList(),
                openAIPlatform()
            ).toList()
            assertEquals("<svg/>", states.visibleBodyAfterStreamControls())
            assertEquals(2, api.responsesRequests.size)
            val next = api.responsesRequests[1]
            val assistant = next.input[next.input.lastIndex - 1] as ResponseInputMessage
            assertEquals("assistant", assistant.role)
            assertEquals(ResponseInputContent.text("<sv"), assistant.content)
            assertNull(next.tools)
            assertEquals(38, states.filterIsInstance<ApiState.UsageUpdated>().last().usage.totalTokens)
            assertEquals(1, states.count { it == ApiState.Done })
            assertFalse(states.any { it is ApiState.Error || it == ApiState.OutputTruncated })
        }
    }

    @Test
    fun `anthropic streams thinking block start before deltas and answer in both modes`() = runBlocking {
        for (mode in listOf(ToolCallingMode.Off, ToolCallingMode.Auto)) {
            val receivedStart = CompletableDeferred<Unit>()
            val stream = flow<MessageResponseChunk> {
                emit(anthropicMessageStart(10, 0, 0))
                emit(ContentStartResponseChunk(0, ContentBlock(ContentBlockType.THINKING, thinking = "First")))
                withTimeout(5_000) { receivedStart.await() }
                emit(ContentDeltaResponseChunk(0, ContentBlock(ContentBlockType.THINKING_DELTA, thinking = " part")))
                emit(ContentDeltaResponseChunk(0, ContentBlock(ContentBlockType.SIGNATURE_DELTA, thinking = "ignored")))
                emit(ContentStartResponseChunk(1, ContentBlock(ContentBlockType.THINKING, thinking = "")))
                emit(ContentDeltaResponseChunk(1, ContentBlock(ContentBlockType.THINKING_DELTA, thinking = " next")))
                emit(ContentDeltaResponseChunk(2, ContentBlock(ContentBlockType.DELTA, text = "Answer")))
                emit(anthropicMessageDelta(5, StopReason.END_TURN))
            }
            val states = mutableListOf<ApiState>()
            createRepository(
                anthropicAPI = RecordingAnthropicAPI(mutableListOf(stream)),
                settingRepository = settingRepository(WebSearchMode.Off, mode)
            ).completeChat(
                listOf(MessageV2(content = "Hi", platformType = null)),
                emptyList(),
                anthropicPlatform()
            ).collect { state ->
                if (state == ApiState.Thinking("First")) receivedStart.complete(Unit)
                states += state
            }
            assertEquals(
                listOf(ApiState.Thinking("First"), ApiState.Thinking(" part"), ApiState.Thinking(" next"), ApiState.Success("Answer")),
                states.filter { it is ApiState.Thinking || it is ApiState.Success }
            )
            assertFalse(states.any { it is ApiState.Error })
        }
    }

    @Test
    fun `anthropic output cap continues in plain and native tool modes`() = runBlocking {
        for (mode in listOf(ToolCallingMode.Off, ToolCallingMode.Auto)) {
            val api = RecordingAnthropicAPI(
                mutableListOf(
                    flowOf(
                        anthropicMessageStart(10, 0, 0),
                        ContentDeltaResponseChunk(0, ContentBlock(type = ContentBlockType.DELTA, text = "<sv")),
                        anthropicMessageDelta(5, StopReason.MAX_TOKENS)
                    ),
                    anthropicTextFlow("g/>", 20, 0, 0, 3, true)
                )
            )
            val states = createRepository(
                anthropicAPI = api,
                settingRepository = settingRepository(WebSearchMode.Off, mode)
            ).completeChat(
                listOf(MessageV2(content = "Draw SVG", platformType = null)),
                emptyList(),
                anthropicPlatform()
            ).toList()
            assertEquals("<svg/>", states.visibleBodyAfterStreamControls())
            assertEquals(2, api.requests.size)
            val next = api.requests[1]
            assertEquals(listOf(AnthropicTextContent("<sv")), next.messages[next.messages.lastIndex - 1].content)
            assertNull(next.tools)
            assertEquals(38, states.filterIsInstance<ApiState.UsageUpdated>().last().usage.totalTokens)
            assertFalse(states.any { it is ApiState.Error })
        }
    }

    @Test
    fun `google output cap continues in plain and native tool modes`() = runBlocking {
        for (mode in listOf(ToolCallingMode.Off, ToolCallingMode.Auto)) {
            val api = RecordingGoogleAPI(
                mutableListOf(
                    flowOf(
                        GenerateContentResponse(
                            candidates = listOf(Candidate(Content(GoogleRole.MODEL, listOf(Part.text("<sv"))), "MAX_TOKENS")),
                            usageMetadata = UsageMetadata(promptTokenCount = 10, candidatesTokenCount = 5)
                        )
                    ),
                    googleTextFlow("g/>", UsageMetadata(promptTokenCount = 20, candidatesTokenCount = 3))
                )
            )
            val states = createRepository(
                googleAPI = api,
                settingRepository = settingRepository(WebSearchMode.Off, mode)
            ).completeChat(
                listOf(MessageV2(content = "Draw SVG", platformType = null)),
                emptyList(),
                googlePlatform()
            ).toList()
            assertEquals("<svg/>", states.visibleBodyAfterStreamControls())
            assertEquals(2, api.requests.size)
            val next = api.requests[1]
            assertEquals(listOf(Part.text("<sv")), next.contents[next.contents.lastIndex - 1].parts)
            assertNull(next.tools)
            assertEquals(38, states.filterIsInstance<ApiState.UsageUpdated>().last().usage.totalTokens)
            assertFalse(states.any { it is ApiState.Error })
        }
    }

    @Test
    fun `groq output cap continues without replacing the first segment`() = runBlocking {
        val api = FakeGroqAPI(
            responses = mutableListOf(
                flowOf(
                    GroqChatCompletionChunk(
                        choices = listOf(GroqChoice(0, GroqDelta(content = "<sv"), finishReason = "length")),
                        usage = ProviderUsage(promptTokens = 10, completionTokens = 5)
                    )
                ),
                groqCompletionFlow("g/>", ProviderUsage(promptTokens = 20, completionTokens = 3))
            )
        )
        val states = createRepository(groqAPI = api).completeChat(
            listOf(MessageV2(content = "Draw SVG", platformType = null)),
            emptyList(),
            groqPlatform(false, "test")
        ).toList()
        assertEquals("<svg/>", states.visibleBodyAfterStreamControls())
        assertEquals(2, api.requests.size)
        assertEquals(38, states.filterIsInstance<ApiState.UsageUpdated>().last().usage.totalTokens)
    }

    @Test
    fun `responses content filter is not continued`() = runBlocking {
        val api = RecordingOpenAIAPI(
            responsesResponses = mutableListOf(
                flowOf(
                    OutputTextDeltaEvent("item", 0, 0, "partial"),
                    ResponseIncompleteEvent(ResponseObject("first", "incomplete", incompleteDetails = IncompleteDetails("content_filter")))
                )
            )
        )
        val states = createRepository(openAIAPI = api).completeChat(
            listOf(MessageV2(content = "Draw SVG", platformType = null)),
            emptyList(),
            openAIPlatform()
        ).toList()
        assertEquals(1, api.responsesRequests.size)
        assertTrue(states.any { it is ApiState.Error })
    }

    @Test
    fun `chat sessions stay stable across turns and isolate other chats for both openai protocols`() = runBlocking {
        listOf(customPlatform(), openAIPlatform()).forEach { configuredPlatform ->
            val api = RecordingOpenAIAPI()
            val repository = createRepository(openAIAPI = api)
            val platform = configuredPlatform.copy(apiUrl = "https://opencode.ai/zen/go/v1")
            listOf(73, 73, 74).forEach { chatId ->
                repository.completeChat(
                    userMessages = listOf(MessageV2(chatId = chatId, content = "hello", platformType = null)),
                    assistantMessages = emptyList(),
                    platform = platform
                ).toList()
            }

            assertEquals(3, api.endpoints.size)
            assertEquals(api.endpoints[0].sessionId, api.endpoints[1].sessionId)
            assertTrue(api.endpoints[0].sessionId != null)
            assertTrue(api.endpoints[0].sessionId != api.endpoints[2].sessionId)
        }
    }

    @Test(expected = IllegalStateException::class)
    fun `blank response input without encodable parts throws`() {
        validateResponseInputPartsOrThrow("", 0, 42)
    }

    @Test
    fun `response input with text does not throw when image encoding fails`() {
        validateResponseInputPartsOrThrow("hello", 0, 42)
    }

    @Test
    fun `response input with encoded image parts does not throw when text is blank`() {
        validateResponseInputPartsOrThrow("", 1, 42)
    }

    @Test
    fun `sticker history stays semantic text and never enters upload or image parts`() = runBlocking {
        val expectedMarker = "[assistant sent sticker: A crying cat offering empathy]"
        val userMessage = MessageV2(
            id = 1,
            chatId = 73,
            content = "hello",
            platformType = null
        )
        val assistantMessage = MessageV2(
            id = 2,
            chatId = 73,
            content = "",
            platformType = "provider",
            stickerRefs = listOf(
                MessageStickerRef(
                    instanceId = "instance-1",
                    stickerId = "builtin.reactions.crying_cat",
                    assetKey = "sha256:sticker",
                    altText = "A crying cat offering empathy"
                )
            )
        )
        val assistantHistory = listOf(listOf(assistantMessage))

        val openAIResponses = RecordingOpenAIAPI(
            responsesResponses = mutableListOf(responseTextFlow("ok", null))
        )
        createRepository(openAIAPI = openAIResponses).completeChat(
            userMessages = listOf(userMessage),
            assistantMessages = assistantHistory,
            platform = openAIPlatform().copy(uid = "provider")
        ).toList()
        val responsesAssistant = openAIResponses.responsesRequests
            .single()
            .input
            .filterIsInstance<ResponseInputMessage>()
            .single { input -> input.role == "assistant" }
        assertEquals(ResponseInputContent.Text(expectedMarker), responsesAssistant.content)
        assertEquals(0, openAIResponses.uploadFileCalls)

        val openAIChat = RecordingOpenAIAPI(
            chatCompletionResponses = mutableListOf(chatCompletionFlow("ok"))
        )
        createRepository(openAIAPI = openAIChat).completeChat(
            userMessages = listOf(userMessage),
            assistantMessages = assistantHistory,
            platform = openRouterPlatform().copy(uid = "provider")
        ).toList()
        val chatAssistant = openAIChat.chatCompletionRequests
            .single()
            .messages
            .single { message -> message.role == OpenAIRole.ASSISTANT }
        assertEquals(listOf(OpenAITextContent(text = expectedMarker)), chatAssistant.content)
        assertEquals(0, openAIChat.uploadFileCalls)

        val anthropic = RecordingAnthropicAPI(
            responses = mutableListOf(
                anthropicTextFlow(
                    content = "ok",
                    inputTokens = 0,
                    cacheCreationInputTokens = 0,
                    cacheReadInputTokens = 0,
                    outputTokens = 0,
                    includeProviderUsage = false
                )
            )
        )
        createRepository(anthropicAPI = anthropic).completeChat(
            userMessages = listOf(userMessage),
            assistantMessages = assistantHistory,
            platform = anthropicPlatform().copy(uid = "provider")
        ).toList()
        val anthropicAssistant = anthropic.requests
            .single()
            .messages
            .single { message -> message.role == MessageRole.ASSISTANT }
        assertEquals(listOf(AnthropicTextContent(text = expectedMarker)), anthropicAssistant.content)
        assertEquals(0, anthropic.uploadFileCalls)

        val google = RecordingGoogleAPI(
            responses = mutableListOf(googleTextFlow("ok", null))
        )
        createRepository(googleAPI = google).completeChat(
            userMessages = listOf(userMessage),
            assistantMessages = assistantHistory,
            platform = googlePlatform().copy(uid = "provider")
        ).toList()
        val googleAssistant = google.requests
            .single()
            .contents
            .single { content -> content.role == GoogleRole.MODEL }
        assertEquals(listOf(Part.text(expectedMarker)), googleAssistant.parts)
        assertEquals(0, google.uploadFileCalls)
    }

    @Test
    fun `sticker-only assistant payload remains sendable`() {
        val assistantMessage = MessageV2(
            content = "",
            platformType = "provider",
            stickerRefs = listOf(
                MessageStickerRef(
                    instanceId = "instance-only",
                    stickerId = "builtin.reactions.crying_cat",
                    assetKey = "a".repeat(64),
                    altText = "A crying cat"
                )
            )
        )

        assertTrue(assistantMessage.hasSendableAssistantPayload())
    }

    @Test
    fun `loading is emitted before expensive request preparation finishes`() = runBlocking {
        val firstState = withTimeout(100) {
            streamPreparedApiState(
                prepare = {
                    Thread.sleep(200)
                },
                stream = {
                    flowOf(ApiState.Success("done"))
                }
            ).first()
        }

        assertEquals(ApiState.Loading, firstState)
    }

    @Test
    fun `groq path uses groq api and emits parsed reasoning`() = runBlocking {
        val groqAPI = FakeGroqAPI(
            flowOf(
                GroqChatCompletionChunk(
                    choices = listOf(
                        GroqChoice(
                            index = 0,
                            delta = GroqDelta(
                                reasoning = "Plan",
                                content = "Answer"
                            )
                        )
                    )
                )
            )
        )
        val openAIAPI = RecordingOpenAIAPI()
        val repository = createRepository(
            groqAPI = groqAPI,
            openAIAPI = openAIAPI
        )

        val states = repository.completeChat(
            userMessages = listOf(MessageV2(content = "Hi", platformType = null)),
            assistantMessages = emptyList(),
            platform = groqPlatform(reasoning = true, model = "qwen/qwen3-32b")
        ).toList()

        assertEquals(
            listOf(
                ApiState.Loading,
                ApiState.Thinking("Plan"),
                ApiState.Success("Answer"),
                ApiState.Done
            ),
            states.withoutUsageUpdates()
        )
        assertTrue(states.any { it is ApiState.UsageUpdated })
        assertEquals(1, groqAPI.streamCalls)
        assertEquals(0, openAIAPI.streamChatCompletionCalls)
    }

    @Test
    fun `responses failure retains exact provider usage`() = runBlocking {
        val openAIAPI = RecordingOpenAIAPI(
            responsesResponses = mutableListOf(
                flowOf(
                    ResponseFailedEvent(
                        response = ResponseObject(
                            id = "resp_failed",
                            status = "failed",
                            error = ResponseError(message = "provider failure"),
                            usage = ProviderUsage(inputTokens = 13, outputTokens = 2, totalTokens = 15)
                        )
                    )
                )
            )
        )
        val repository = createRepository(openAIAPI = openAIAPI)

        val states = repository.completeChat(
            userMessages = listOf(MessageV2(content = "Hi", platformType = null)),
            assistantMessages = emptyList(),
            platform = openAIPlatform()
        ).toList()
        val usage = states.filterIsInstance<ApiState.UsageUpdated>().single().usage

        assertTrue(states.any { it == ApiState.Error("provider failure") })
        assertEquals(13, usage.inputTokens)
        assertEquals(2, usage.outputTokens)
        assertEquals(15, usage.totalTokens)
        assertFalse(usage.isEstimated)
    }

    @Test
    fun `groq raw think fallback populates thinking state`() = runBlocking {
        val groqAPI = FakeGroqAPI(
            flowOf(
                GroqChatCompletionChunk(
                    choices = listOf(
                        GroqChoice(
                            index = 0,
                            delta = GroqDelta(content = "<think>Secret</think>\nVisible")
                        )
                    )
                )
            )
        )
        val repository = createRepository(groqAPI = groqAPI)

        val states = repository.completeChat(
            userMessages = listOf(MessageV2(content = "Hi", platformType = null)),
            assistantMessages = emptyList(),
            platform = groqPlatform(reasoning = true, model = "qwen/qwen3-32b")
        ).toList()

        assertEquals(
            listOf(
                ApiState.Loading,
                ApiState.Thinking("Secret"),
                ApiState.Success("Visible"),
                ApiState.Done
            ),
            states.withoutUsageUpdates()
        )
    }

    @Test
    fun `compatible thinking streams once before content in plain and native tool modes`() = runBlocking {
        for (mode in listOf(ToolCallingMode.Off, ToolCallingMode.Auto)) {
            val api = RecordingOpenAIAPI(
                chatCompletionResponses = mutableListOf(
                    flowOf(
                        ChatCompletionChunk(choices = listOf(Choice(0, Delta(thinking = "Plan")))),
                        ChatCompletionChunk(choices = listOf(Choice(0, Delta(reasoning = " once", thinking = " once", content = "Answer"), "stop")))
                    )
                )
            )
            val states = createRepository(
                openAIAPI = api,
                settingRepository = settingRepository(WebSearchMode.Off, mode)
            ).completeChat(
                listOf(MessageV2(content = "Hi", platformType = null)),
                emptyList(),
                customPlatform().copy(toolCallStrategy = ToolCallStrategy.NATIVE)
            ).toList()
            assertEquals(
                listOf(ApiState.Thinking("Plan"), ApiState.Thinking(" once"), ApiState.Success("Answer")),
                states.filter { it is ApiState.Thinking || it is ApiState.Success }
            )
            assertFalse(states.any { it is ApiState.Error })
        }
    }

    @Test
    fun `custom chat completions expose deepseek reasoning content`() = runBlocking {
        val openAIAPI = RecordingOpenAIAPI(
            chatCompletionResponses = mutableListOf(
                flowOf(
                    ChatCompletionChunk(
                        choices = listOf(
                            Choice(
                                index = 0,
                                delta = Delta(reasoningContent = "", reasoning = "Plan ")
                            )
                        )
                    ),
                    ChatCompletionChunk(
                        choices = listOf(
                            Choice(
                                index = 0,
                                delta = Delta(reasoningContent = "carefully", content = "Answer")
                            )
                        )
                    )
                )
            )
        )
        val repository = createRepository(openAIAPI = openAIAPI)

        val states = repository.completeChat(
            userMessages = listOf(MessageV2(content = "Hi", platformType = null)),
            assistantMessages = emptyList(),
            platform = customPlatform().copy(
                apiUrl = "https://api.deepseek.com/v1",
                toolCallStrategy = ToolCallStrategy.AUTO,
                model = "deepseek-v4-pro"
            )
        ).toList()

        assertEquals(
            listOf(
                ApiState.Loading,
                ApiState.Thinking("Plan "),
                ApiState.Thinking("carefully"),
                ApiState.Success("Answer"),
                ApiState.Done
            ),
            states.withoutUsageUpdates()
        )
        val request = openAIAPI.chatCompletionRequests.single()
        assertNull(request.thinking)
        assertNull(request.temperature)
        assertNull(request.topP)
    }

    @Test
    fun `official deepseek uses native tools while preserving thinking for a direct answer`() = runBlocking {
        val openAIAPI = RecordingOpenAIAPI(
            chatCompletionResponses = mutableListOf(
                flowOf(
                    ChatCompletionChunk(
                        choices = listOf(
                            Choice(
                                index = 0,
                                delta = Delta(
                                    reasoningContent = "Plan directly",
                                    content = "Direct answer"
                                )
                            )
                        )
                    )
                )
            )
        )
        val repository = createRepository(
            openAIAPI = openAIAPI,
            settingRepository = settingRepository(
                webSearchMode = WebSearchMode.Off,
                toolCallingMode = ToolCallingMode.Auto
            )
        )

        val states = repository.completeChat(
            userMessages = listOf(MessageV2(content = "Answer without tools", platformType = null)),
            assistantMessages = emptyList(),
            platform = customPlatform().copy(
                apiUrl = "https://api.deepseek.com/v1",
                toolCallStrategy = ToolCallStrategy.AUTO,
                model = "deepseek-v4-pro"
            )
        ).toList()

        assertEquals(
            listOf(
                ApiState.Loading,
                ApiState.Thinking("Plan directly"),
                ApiState.Success("Direct answer"),
                ApiState.Done
            ),
            states.withoutUsageUpdates()
        )
        val request = openAIAPI.chatCompletionRequests.single()
        assertNull(request.thinking)
        assertNull(request.temperature)
        assertNull(request.topP)
        assertEquals(ChatCompletionToolChoice.Auto, request.toolChoice)
        assertFalse(request.systemText().contains("运行时上下文："))
        assertTrue(request.systemText().contains("<temporal_context>"))
        assertTrue(request.messages.last().content.toString().contains("<temporal_context>"))
        assertRichAnswerGuidanceOnce(request.systemText())
        assertTrue(request.systemText().contains("除非工具定义明确允许用于自主表达"))
        val discoveryTool = request.tools.orEmpty().single { tool ->
            tool.function.name == ToolDefinition.DiscoverTools.name
        }
        assertTrue(discoveryTool.function.description.contains("按需工具"))
        assertTrue(discoveryTool.function.parameters.toString().contains("\"query\""))
        assertTrue(discoveryTool.function.parameters.toString().contains("\"type\":\"string\""))
        assertFalse(discoveryTool.function.parameters.toString().contains("\"查询\""))
        assertFalse(request.systemText().contains("Enabled tool signatures:"))
    }

    @Test
    fun `final answer round keeps the used tool declared while forbidding another call`() = runBlocking {
        val usedTool = ToolDefinition.FetchUrl
        val openAIAPI = RecordingOpenAIAPI(
            chatCompletionResponses = mutableListOf(
                chatToolCallFlow("call_1", usedTool.name, "{\"url\":\"https://example.com\"}"),
                chatCompletionFlow("最终回答")
            )
        )
        val repository = createRepository(
            openAIAPI = openAIAPI,
            settingRepository = settingRepository(
                webSearchMode = WebSearchMode.Auto,
                toolCallingMode = ToolCallingMode.Auto
            ),
            toolLoopOrchestrator = ToolLoopOrchestrator(
                toolExecutor = ToolExecutor(
                    ToolRegistry(
                        listOf(
                            noOpToolProvider(
                                definition = usedTool,
                                discovery = ToolDiscoveryMetadata(exposure = ToolExposure.Resident)
                            )
                        )
                    )
                ),
                // One round, so the loop falls through to the final-answer request instead of ending on a
                // round that returned no calls.
                config = ToolLoopConfig(maxToolRounds = 1)
            )
        )

        repository.completeChat(
            userMessages = listOf(MessageV2(content = "读一下这个页面", platformType = null)),
            assistantMessages = emptyList(),
            platform = customPlatform().copy(
                apiUrl = "https://api.deepseek.com/v1",
                toolCallStrategy = ToolCallStrategy.AUTO,
                model = "deepseek-v4-pro"
            )
        ).toList()

        // Round 1 offers the tool; the final round keeps it declared but pins the choice to "none", so a
        // model that is not finished still has a coherent interface instead of a reason to improvise one.
        val toolRound = openAIAPI.chatCompletionRequests.first()
        assertEquals(ChatCompletionToolChoice.Auto, toolRound.toolChoice)

        val finalRound = openAIAPI.chatCompletionRequests.last()
        assertRichAnswerGuidanceOnce(toolRound.systemText())
        assertRichAnswerGuidanceOnce(finalRound.systemText())
        assertEquals(listOf(usedTool.name), finalRound.tools.orEmpty().map { tool -> tool.function.name })
        assertEquals(ChatCompletionToolChoice.None, finalRound.toolChoice)
        assertTrue(
            NetworkClient.openAIJson.encodeToString(finalRound).contains(""""tool_choice":"none"""")
        )
    }

    @Test
    fun `leaked tool call markup is diverted to thinking instead of the answer`() = runBlocking {
        val openAIAPI = RecordingOpenAIAPI(
            chatCompletionResponses = mutableListOf(
                flowOf(
                    ChatCompletionChunk(
                        choices = listOf(
                            Choice(
                                index = 0,
                                delta = Delta(
                                    reasoningContent = "Plan",
                                    content = "我再看看仓库结构。"
                                )
                            )
                        )
                    ),
                    // The model writes the call as prose rather than using the tool_calls field.
                    ChatCompletionChunk(
                        choices = listOf(
                            Choice(
                                index = 0,
                                delta = Delta(content = "<|DSML|invoke name=\"current_datetime\">")
                            )
                        )
                    )
                )
            )
        )
        val repository = createRepository(
            openAIAPI = openAIAPI,
            settingRepository = settingRepository(
                webSearchMode = WebSearchMode.Off,
                toolCallingMode = ToolCallingMode.Auto
            )
        )

        val states = repository.completeChat(
            userMessages = listOf(MessageV2(content = "翻一下仓库", platformType = null)),
            assistantMessages = emptyList(),
            platform = customPlatform().copy(
                apiUrl = "https://api.deepseek.com/v1",
                toolCallStrategy = ToolCallStrategy.AUTO,
                model = "deepseek-v4-pro"
            )
        ).toList()

        val visible = states.filterIsInstance<ApiState.Success>().joinToString(separator = "") { it.textChunk }
        val thinking = states.filterIsInstance<ApiState.Thinking>().joinToString(separator = "") { it.thinkingChunk }

        assertEquals("我再看看仓库结构。", visible)
        assertFalse(visible.contains("DSML"))
        assertTrue(thinking.contains("<|DSML|invoke name=\"current_datetime\">"))
    }

    @Test
    fun `a tool call written as prose is asked for again through the tool channel`() = runBlocking {
        // A tool that is not gated behind web search, so the scope is non-empty with search off.
        val usedTool = ToolDefinition.CurrentDateTime
        var toolExecuted = false
        val openAIAPI = RecordingOpenAIAPI(
            chatCompletionResponses = mutableListOf(
                // Round 1 writes the call as text, so nothing parses out of the tool_calls field. Read as a
                // finished answer, this used to end the turn here.
                proseToolCallFlow(visibleText = "我去翻一下仓库。"),
                // The retry uses the tool channel properly.
                chatToolCallFlow("call_1", usedTool.name, "{}"),
                chatCompletionFlow("最终回答")
            )
        )
        val repository = createRepository(
            openAIAPI = openAIAPI,
            settingRepository = settingRepository(
                webSearchMode = WebSearchMode.Off,
                toolCallingMode = ToolCallingMode.Auto
            ),
            toolLoopOrchestrator = ToolLoopOrchestrator(
                toolExecutor = ToolExecutor(
                    ToolRegistry(
                        listOf(
                            noOpToolProvider(
                                definition = usedTool,
                                discovery = ToolDiscoveryMetadata(exposure = ToolExposure.Resident),
                                onExecute = { toolExecuted = true }
                            )
                        )
                    )
                ),
                config = ToolLoopConfig(maxToolRounds = 1)
            )
        )

        val states = repository.completeChat(
            userMessages = listOf(MessageV2(content = "翻一下仓库", platformType = null)),
            assistantMessages = emptyList(),
            platform = customPlatform().copy(
                apiUrl = "https://api.deepseek.com/v1",
                toolCallStrategy = ToolCallStrategy.AUTO,
                model = "deepseek-v4-pro"
            )
        ).toList()

        // Three requests: the leaked round, the retry that recovered it, and the final answer. The retry does
        // not spend a round, so the tool round budget of one still covers the call that mattered.
        assertEquals(3, openAIAPI.streamChatCompletionCalls)
        assertTrue("the recovered call must actually run", toolExecuted)
        assertFalse(openAIAPI.chatCompletionRequests[0].allSystemText().contains("没有产生可执行的工具调用"))
        assertTrue(openAIAPI.chatCompletionRequests[1].allSystemText().contains("没有产生可执行的工具调用"))
        // Recovered, so nothing is reported to the user.
        assertTrue(states.filterIsInstance<ApiState.Error>().isEmpty())
        val visible = states.filterIsInstance<ApiState.Success>().joinToString(separator = "") { it.textChunk }
        assertTrue(visible.contains("最终回答"))
        assertFalse(visible.contains("DSML"))
    }

    @Test
    fun `a prose tool call the retry cannot recover is reported instead of ending the turn quietly`() = runBlocking {
        val openAIAPI = RecordingOpenAIAPI(
            chatCompletionResponses = mutableListOf(
                proseToolCallFlow(),
                proseToolCallFlow()
            )
        )
        val repository = createRepository(
            openAIAPI = openAIAPI,
            settingRepository = settingRepository(
                webSearchMode = WebSearchMode.Off,
                toolCallingMode = ToolCallingMode.Auto
            )
        )

        val states = repository.completeChat(
            userMessages = listOf(MessageV2(content = "翻一下仓库", platformType = null)),
            assistantMessages = emptyList(),
            platform = customPlatform().copy(
                apiUrl = "https://api.deepseek.com/v1",
                toolCallStrategy = ToolCallStrategy.AUTO,
                model = "deepseek-v4-pro"
            )
        ).toList()

        // One retry, then stop asking.
        assertEquals(2, openAIAPI.streamChatCompletionCalls)
        // Nothing reached the bubble, so a bare Done would have saved an empty message as a success — the
        // failure that reads as the app quitting mid-answer.
        assertEquals(
            listOf(TOOL_CALL_CHANNEL_LOST),
            states.filterIsInstance<ApiState.Error>().map { state -> state.message }
        )
        assertTrue(states.contains(ApiState.Done))
    }

    @Test
    fun `a leaked call alongside a real answer ends the turn on the answer`() = runBlocking {
        val openAIAPI = RecordingOpenAIAPI(
            chatCompletionResponses = mutableListOf(
                proseToolCallFlow(),
                proseToolCallFlow(visibleText = "配置文件我拿不到，先按现有信息说结论。")
            )
        )
        val repository = createRepository(
            openAIAPI = openAIAPI,
            settingRepository = settingRepository(
                webSearchMode = WebSearchMode.Off,
                toolCallingMode = ToolCallingMode.Auto
            )
        )

        val states = repository.completeChat(
            userMessages = listOf(MessageV2(content = "翻一下仓库", platformType = null)),
            assistantMessages = emptyList(),
            platform = customPlatform().copy(
                apiUrl = "https://api.deepseek.com/v1",
                toolCallStrategy = ToolCallStrategy.AUTO,
                model = "deepseek-v4-pro"
            )
        ).toList()

        assertEquals(2, openAIAPI.streamChatCompletionCalls)
        // The model did answer, so reporting a failure over the top of it would be the wrong call.
        assertTrue(states.filterIsInstance<ApiState.Error>().isEmpty())
        val visible = states.filterIsInstance<ApiState.Success>().joinToString(separator = "") { it.textChunk }
        assertTrue(visible.contains("配置文件我拿不到"))
        assertFalse(visible.contains("DSML"))
    }

    @Test
    fun `a finish reason of tool_calls without parsable calls is treated as a lost call`() = runBlocking {
        val openAIAPI = RecordingOpenAIAPI(
            chatCompletionResponses = mutableListOf(
                // No markup to catch: the provider simply claimed tool calls and sent none.
                flowOf(
                    ChatCompletionChunk(
                        choices = listOf(
                            Choice(index = 0, delta = Delta(content = ""), finishReason = "tool_calls")
                        )
                    )
                ),
                chatCompletionFlow("好，直接回答")
            )
        )
        val repository = createRepository(
            openAIAPI = openAIAPI,
            settingRepository = settingRepository(
                webSearchMode = WebSearchMode.Off,
                toolCallingMode = ToolCallingMode.Auto
            )
        )

        repository.completeChat(
            userMessages = listOf(MessageV2(content = "翻一下仓库", platformType = null)),
            assistantMessages = emptyList(),
            platform = customPlatform().copy(
                apiUrl = "https://api.deepseek.com/v1",
                toolCallStrategy = ToolCallStrategy.AUTO,
                model = "deepseek-v4-pro"
            )
        ).toList()

        assertEquals(2, openAIAPI.streamChatCompletionCalls)
        assertTrue(openAIAPI.chatCompletionRequests[1].allSystemText().contains("没有产生可执行的工具调用"))
    }

    @Test
    fun `a round that simply answered is not retried`() = runBlocking {
        val openAIAPI = RecordingOpenAIAPI(
            chatCompletionResponses = mutableListOf(chatCompletionFlow("不需要工具，直接回答"))
        )
        val repository = createRepository(
            openAIAPI = openAIAPI,
            settingRepository = settingRepository(
                webSearchMode = WebSearchMode.Off,
                toolCallingMode = ToolCallingMode.Auto
            )
        )

        val states = repository.completeChat(
            userMessages = listOf(MessageV2(content = "你好", platformType = null)),
            assistantMessages = emptyList(),
            platform = customPlatform().copy(
                apiUrl = "https://api.deepseek.com/v1",
                toolCallStrategy = ToolCallStrategy.AUTO,
                model = "deepseek-v4-pro"
            )
        ).toList()

        assertEquals(1, openAIAPI.streamChatCompletionCalls)
        assertTrue(states.filterIsInstance<ApiState.Error>().isEmpty())
    }

    @Test
    fun `tool calls past the round cap are truncated and reported back to the model`() = runBlocking {
        val callsPerRound = 2
        // A built-in tool, since the enablement overrides only ever enable built-ins, and one that takes a
        // parameter so the four calls stay distinct rather than collapsing into one under dedupe.
        val batchTool = ToolDefinition.FetchUrl
        val openAIAPI = RecordingOpenAIAPI(
            chatCompletionResponses = mutableListOf(
                // Four distinct calls against a cap of two.
                flowOf(
                    ChatCompletionChunk(
                        choices = listOf(
                            Choice(
                                index = 0,
                                delta = Delta(
                                    toolCalls = (0..3).map { index ->
                                        ChatCompletionToolCallDelta(
                                            index = index,
                                            id = "call_$index",
                                            type = "function",
                                            function = ChatCompletionFunctionCallDelta(
                                                name = batchTool.name,
                                                arguments = "{\"url\":\"https://example.com/$index\"}"
                                            )
                                        )
                                    }
                                ),
                                finishReason = "tool_calls"
                            )
                        )
                    )
                ),
                chatCompletionFlow("最终回答")
            )
        )
        val repository = createRepository(
            openAIAPI = openAIAPI,
            settingRepository = settingRepository(
                // fetch_url is gated on web search being available; web_search itself is absent from the
                // registry below, so the pre-flight search shortcut stays out of this round.
                webSearchMode = WebSearchMode.Auto,
                toolCallingMode = ToolCallingMode.Auto
            ),
            toolLoopOrchestrator = ToolLoopOrchestrator(
                toolExecutor = ToolExecutor(
                    ToolRegistry(
                        listOf(
                            noOpToolProvider(
                                definition = batchTool,
                                discovery = ToolDiscoveryMetadata(exposure = ToolExposure.Resident)
                            )
                        )
                    )
                ),
                config = ToolLoopConfig(maxToolCallsPerRound = callsPerRound)
            )
        )

        val states = repository.completeChat(
            userMessages = listOf(MessageV2(content = "批量查一下", platformType = null)),
            assistantMessages = emptyList(),
            platform = customPlatform().copy(
                apiUrl = "https://api.deepseek.com/v1",
                toolCallStrategy = ToolCallStrategy.AUTO,
                model = "deepseek-v4-pro"
            )
        ).toList()

        // The round completes on the calls that fit rather than failing the turn on the ones that did not.
        assertTrue(states.none { state -> state is ApiState.Error })
        assertEquals(callsPerRound, states.filterIsInstance<ApiState.ToolFinished>().size)
        assertTrue(states.any { state -> state is ApiState.Success && state.textChunk == "最终回答" })

        assertTrue(openAIAPI.chatCompletionRequests.first().systemText().contains("最多 $callsPerRound 个"))
        // The dropped calls are named in the round that follows, not silently swallowed. The per-round
        // instruction is appended as a second text part, which `systemText()` does not reach.
        val secondRoundSystemText = openAIAPI.chatCompletionRequests[1]
            .messages
            .first()
            .content
            .orEmpty()
            .filterIsInstance<OpenAITextContent>()
            .joinToString(separator = "\n") { part -> part.text }
        assertTrue(secondRoundSystemText.contains("其余 2 个未执行"))
        assertTrue(secondRoundSystemText.contains("仍然需要的请在本轮重新提交"))
    }

    @Test
    fun `opencode deepseek auto uses native tools and preserves reasoning on continuation`() = runBlocking {
        val api = RecordingOpenAIAPI(
            chatCompletionResponses = mutableListOf(
                chatToolCallFlow("call_1", ToolDefinition.CurrentDateTime.name, "{}", reasoningContent = "Plan"),
                chatCompletionFlow("Finished")
            )
        )
        val repository = createRepository(
            openAIAPI = api,
            settingRepository = settingRepository(webSearchMode = WebSearchMode.Off, toolCallingMode = ToolCallingMode.Auto)
        )
        val states = repository.completeChat(
            userMessages = listOf(MessageV2(content = "What time is it?", platformType = null)),
            assistantMessages = emptyList(),
            platform = customPlatform().copy(
                apiUrl = "https://opencode.ai/zen/go/v1",
                model = "deepseek-v4-pro",
                apiProtocol = ApiProtocol.OPENAI_CHAT_COMPLETIONS,
                toolCallStrategy = ToolCallStrategy.AUTO
            )
        ).toList()
        assertTrue(states.any { it == ApiState.Success("Finished") })
        assertEquals(2, api.chatCompletionRequests.size)
        assertTrue(api.chatCompletionRequests.first().tools.orEmpty().isNotEmpty())
        assertTrue(api.chatCompletionRequests[1].messages.any { it.reasoningContent == "Plan" })
        assertTrue(api.chatCompletionRequests.all { it.thinking == null })
    }

    @Test
    fun `responses strategy uses the configured transport on a custom provider`() = runBlocking {
        ToolCallStrategy.entries.forEach { strategy ->
            val api = RecordingOpenAIAPI(
                responsesResponses = mutableListOf<Flow<ResponsesStreamEvent>>().apply {
                    if (strategy != ToolCallStrategy.JSON) {
                        add(flowOf(cn.nabr.chatwithchat.data.dto.openai.response.ResponseErrorEvent(message = "Unsupported parameter: tools")))
                    }
                    add(flowOf(OutputTextDeltaEvent(itemId = "answer", outputIndex = 0, contentIndex = 0, delta = "{\"type\":\"final_answer\",\"content\":\"Finished\"}")))
                }
            )
            val repository = createRepository(
                openAIAPI = api,
                settingRepository = settingRepository(webSearchMode = WebSearchMode.Off, toolCallingMode = ToolCallingMode.Auto)
            )
            val states = repository.completeChat(
                userMessages = listOf(MessageV2(content = "Hello", platformType = null)),
                assistantMessages = emptyList(),
                platform = customPlatform().copy(apiProtocol = ApiProtocol.OPENAI_RESPONSES, toolCallStrategy = strategy)
            ).toList()
            assertEquals(if (strategy == ToolCallStrategy.AUTO) 2 else 1, api.streamResponsesCalls)
            assertEquals(0, api.streamChatCompletionCalls)
            if (strategy == ToolCallStrategy.NATIVE) {
                assertTrue(states.any { it is ApiState.Error })
            } else {
                assertTrue(states.any { it == ApiState.Success("Finished") })
                assertTrue(api.responsesRequests.last().tools.isNullOrEmpty())
            }
        }
    }

    @Test
    fun `anthropic strategy uses the configured transport on a custom provider`() = runBlocking {
        ToolCallStrategy.entries.forEach { strategy ->
            val api = RecordingAnthropicAPI(
                responses = mutableListOf<Flow<MessageResponseChunk>>().apply {
                    if (strategy != ToolCallStrategy.JSON) {
                        add(
                            flowOf(
                                cn.nabr.chatwithchat.data.dto.anthropic.response.ErrorResponseChunk(
                                    error = cn.nabr.chatwithchat.data.dto.anthropic.response.ErrorDetail(type = "invalid_request_error", message = "tools are not supported")
                                )
                            )
                        )
                    }
                    add(anthropicTextFlow("{\"type\":\"final_answer\",\"content\":\"Finished\"}", 0, 0, 0, 0, false))
                }
            )
            val repository = createRepository(
                anthropicAPI = api,
                settingRepository = settingRepository(webSearchMode = WebSearchMode.Off, toolCallingMode = ToolCallingMode.Auto)
            )
            val states = repository.completeChat(
                userMessages = listOf(MessageV2(content = "Hello", platformType = null)),
                assistantMessages = emptyList(),
                platform = customPlatform().copy(apiProtocol = ApiProtocol.ANTHROPIC_MESSAGES, toolCallStrategy = strategy)
            ).toList()
            assertEquals(if (strategy == ToolCallStrategy.AUTO) 2 else 1, api.streamCalls)
            if (strategy == ToolCallStrategy.NATIVE) {
                assertTrue(states.any { it is ApiState.Error })
            } else {
                assertTrue(states.any { it == ApiState.Success("Finished") })
                assertTrue(api.requests.last().tools.isNullOrEmpty())
            }
        }
    }

    @Test
    fun `native strategy and unrelated errors never downgrade to json`() = runBlocking {
        listOf(
            ToolCallStrategy.NATIVE to "Unsupported parameter: tools",
            ToolCallStrategy.AUTO to "Invalid value in tools function schema",
            ToolCallStrategy.AUTO to "Unsupported schema keyword in tools parameters",
            ToolCallStrategy.AUTO to "provider unavailable"
        ).forEach { (strategy, error) ->
            val api = RecordingOpenAIAPI(chatCompletionResponses = mutableListOf(flowOf(ChatCompletionChunk(error = ErrorDetail(message = error)))))
            val repository = createRepository(
                openAIAPI = api,
                settingRepository = settingRepository(webSearchMode = WebSearchMode.Off, toolCallingMode = ToolCallingMode.Auto)
            )
            val states = repository.completeChat(
                userMessages = listOf(MessageV2(content = "Hello", platformType = null)),
                assistantMessages = emptyList(),
                platform = customPlatform().copy(toolCallStrategy = strategy)
            ).toList()
            assertEquals(1, api.streamChatCompletionCalls)
            assertTrue(states.any { it == ApiState.Error(error) })
            assertTrue(api.chatCompletionRequests.single().tools.orEmpty().isNotEmpty())
        }
    }

    @Test
    fun `auto network error before tools never downgrades to json`() = runBlocking {
        val api = RecordingOpenAIAPI(chatCompletionResponses = MutableList(6) { flow { throw IOException("Unsupported parameter: tools") } })
        val repository = createRepository(
            openAIAPI = api,
            settingRepository = settingRepository(webSearchMode = WebSearchMode.Off, toolCallingMode = ToolCallingMode.Auto)
        )
        val states = repository.completeChat(
            userMessages = listOf(MessageV2(content = "Hello", platformType = null)),
            assistantMessages = emptyList(),
            platform = customPlatform().copy(toolCallStrategy = ToolCallStrategy.AUTO)
        ).toList()
        assertTrue(states.any { it is ApiState.Error })
        assertTrue(api.chatCompletionRequests.all { it.tools.orEmpty().isNotEmpty() })
        assertTrue(api.chatCompletionRequests.none { it.systemText().contains("Enabled tool signatures:") })
    }

    @Test
    fun `official deepseek falls back to json tools after a native tools rejection without losing reasoning`() = runBlocking {
        val openAIAPI = RecordingOpenAIAPI(
            chatCompletionResponses = mutableListOf(
                flowOf(
                    ChatCompletionChunk(
                        choices = listOf(
                            Choice(
                                index = 0,
                                delta = Delta(reasoningContent = "Native plan")
                            )
                        )
                    ),
                    ChatCompletionChunk(
                        error = ErrorDetail(message = "Unsupported parameter: tools")
                    )
                ),
                chatCompletionFlow(
                    content = """{"type":"final_answer","content":"Fallback answer"}""",
                    reasoningContent = "Fallback plan"
                )
            )
        )
        val stickerProviders = listOf(
            noOpToolProvider(
                definition = ToolDefinition.SearchStickers,
                discovery = ToolDiscoveryMetadata(
                    exposure = ToolExposure.Resident,
                    requiredCompanionToolNames = setOf(ToolDefinition.SendSticker.name)
                )
            ),
            noOpToolProvider(
                definition = ToolDefinition.SendSticker,
                discovery = ToolDiscoveryMetadata(
                    exposure = ToolExposure.Resident,
                    requiredCompanionToolNames = setOf(ToolDefinition.SearchStickers.name)
                )
            )
        )
        val repository = createRepository(
            openAIAPI = openAIAPI,
            settingRepository = settingRepository(
                webSearchMode = WebSearchMode.Off,
                toolCallingMode = ToolCallingMode.Auto
            ),
            toolLoopOrchestrator = ToolLoopOrchestrator(
                ToolExecutor(ToolRegistry(stickerProviders))
            )
        )

        val states = repository.completeChat(
            userMessages = listOf(MessageV2(content = "Answer with available tools", platformType = null)),
            assistantMessages = emptyList(),
            platform = customPlatform().copy(
                apiUrl = "https://api.deepseek.com/v1",
                toolCallStrategy = ToolCallStrategy.AUTO,
                model = "deepseek-v4-pro"
            )
        ).toList()

        assertEquals(
            listOf(
                ApiState.Loading,
                ApiState.Thinking("Native plan"),
                ApiState.Thinking("Fallback plan"),
                ApiState.Success("Fallback answer"),
                ApiState.Done
            ),
            states.withoutUsageUpdates()
        )
        assertEquals(2, openAIAPI.streamChatCompletionCalls)
        val nativeRequest = openAIAPI.chatCompletionRequests[0]
        val fallbackRequest = openAIAPI.chatCompletionRequests[1]
        assertEquals(ChatCompletionToolChoice.Auto, nativeRequest.toolChoice)
        assertEquals(
            listOf(ToolDefinition.SearchStickers.name, ToolDefinition.SendSticker.name),
            nativeRequest.tools.orEmpty().map { tool -> tool.function.name }
        )
        assertTrue(nativeRequest.systemText().contains("正常但可选的回复方式"))
        val nativeSearchTool = nativeRequest.tools.orEmpty().single { tool ->
            tool.function.name == ToolDefinition.SearchStickers.name
        }
        assertTrue(nativeSearchTool.function.description.contains("你此刻自然产生的反应"))
        assertTrue(nativeSearchTool.function.parameters.toString().contains("\"query\""))
        assertFalse(nativeRequest.systemText().contains("Enabled tool signatures:"))
        assertNull(fallbackRequest.toolChoice)
        assertNull(fallbackRequest.tools)
        assertTrue(fallbackRequest.systemText().contains("Enabled tool signatures:"))
        assertTrue(fallbackRequest.systemText().contains("回答前可以调用已启用的工具"))
        assertTrue(fallbackRequest.systemText().contains("\"type\":\"final_answer\""))
        assertTrue(fallbackRequest.systemText().contains("search_stickers(query:string!, limit:integer)"))
        assertTrue(fallbackRequest.systemText().contains("send_sticker(sticker_id:string!)"))
        assertRichAnswerGuidanceOnce(nativeRequest.systemText())
        assertRichAnswerGuidanceOnce(fallbackRequest.systemText())
        assertTrue(fallbackRequest.systemText().contains("ONLY to the decoded final_answer.content string"))
        assertTrue(fallbackRequest.systemText().contains("Return one valid JSON object"))
        assertFalse(fallbackRequest.systemText().contains("\"类型\""))
    }

    @Test
    fun `official deepseek ordinary service error does not switch to json tools`() = runBlocking {
        val openAIAPI = RecordingOpenAIAPI(
            chatCompletionResponses = mutableListOf(
                flowOf(ChatCompletionChunk(error = ErrorDetail(message = "provider unavailable"))),
                chatCompletionFlow(content = "Direct recovery")
            )
        )
        val repository = createRepository(
            openAIAPI = openAIAPI,
            settingRepository = settingRepository(
                webSearchMode = WebSearchMode.Off,
                toolCallingMode = ToolCallingMode.Auto
            )
        )

        val states = repository.completeChat(
            userMessages = listOf(MessageV2(content = "Answer normally", platformType = null)),
            assistantMessages = emptyList(),
            platform = customPlatform().copy(
                apiUrl = "https://api.deepseek.com/v1",
                toolCallStrategy = ToolCallStrategy.AUTO,
                model = "deepseek-v4-pro"
            )
        ).toList()

        assertEquals(
            listOf(
                ApiState.Loading,
                ApiState.Error("provider unavailable"),
                ApiState.Done
            ),
            states.withoutUsageUpdates()
        )
        assertEquals(1, openAIAPI.streamChatCompletionCalls)
        val nativeRequest = openAIAPI.chatCompletionRequests[0]
        assertTrue(nativeRequest.tools.orEmpty().isNotEmpty())
    }

    @Test
    fun `official deepseek native tool error after a tool call does not switch protocols`() = runBlocking {
        val openAIAPI = RecordingOpenAIAPI(
            chatCompletionResponses = mutableListOf(
                chatToolCallFlow(
                    callId = "call_1",
                    name = ToolDefinition.CurrentDateTime.name,
                    arguments = "{}"
                ),
                flowOf(ChatCompletionChunk(error = ErrorDetail(message = "Unsupported parameter: tools")))
            )
        )
        val repository = createRepository(
            openAIAPI = openAIAPI,
            settingRepository = settingRepository(
                webSearchMode = WebSearchMode.Off,
                toolCallingMode = ToolCallingMode.Auto
            )
        )

        val states = repository.completeChat(
            userMessages = listOf(MessageV2(content = "What time is it?", platformType = null)),
            assistantMessages = emptyList(),
            platform = customPlatform().copy(
                apiUrl = "https://api.deepseek.com/v1",
                toolCallStrategy = ToolCallStrategy.AUTO,
                model = "deepseek-v4-pro"
            )
        ).toList()

        assertEquals(
            listOf(
                ApiState.Loading,
                ApiState.ToolStarted("current_datetime", "current_datetime"),
                ApiState.ToolFinished("current_datetime", "current_datetime"),
                ApiState.Error("Unsupported parameter: tools"),
                ApiState.Done
            ),
            states.withoutUsageUpdates()
        )
        assertEquals(2, openAIAPI.streamChatCompletionCalls)
        assertTrue(openAIAPI.chatCompletionRequests.all { request -> request.tools.orEmpty().isNotEmpty() })
        assertTrue(
            openAIAPI.chatCompletionRequests.none { request ->
                request.systemText().contains("Enabled tool signatures:")
            }
        )
    }

    @Test
    fun `official deepseek native tool loop preserves thinking across tool rounds`() = runBlocking {
        val openAIAPI = RecordingOpenAIAPI(
            chatCompletionResponses = mutableListOf(
                chatToolCallFlow(
                    callId = "call_1",
                    name = "web_search",
                    arguments = """{"query":"current Android target SDK"}""",
                    reasoningContent = "Need current sources"
                ),
                chatCompletionFlow(
                    content = "Final searched answer",
                    reasoningContent = "Preparing final answer"
                )
            )
        )
        val webSearchRepository = RecordingWebSearchRepository(
            Result.success(listOf(webSearchResult()))
        )
        val repository = createRepository(
            openAIAPI = openAIAPI,
            settingRepository = settingRepository(
                webSearchMode = WebSearchMode.Auto,
                toolCallingMode = ToolCallingMode.Auto
            ),
            webSearchRepository = webSearchRepository
        )

        val states = repository.completeChat(
            userMessages = listOf(MessageV2(content = "What is the current Android target SDK?", platformType = null)),
            assistantMessages = emptyList(),
            platform = customPlatform().copy(
                apiUrl = "https://api.deepseek.com/v1",
                toolCallStrategy = ToolCallStrategy.AUTO,
                model = "deepseek-v4-pro"
            )
        ).toList()

        assertEquals(
            listOf(
                ApiState.Loading,
                ApiState.Thinking("Need current sources"),
                ApiState.ToolStarted("web_search", "current Android target SDK"),
                ApiState.ToolFinished("web_search", "current Android target SDK"),
                ApiState.SourcesUpdated(
                    listOf(
                        MessageSourceMetadata(
                            title = "Example Source",
                            url = "https://example.com/source",
                            snippet = "Example search snippet",
                            sourceToolName = "web_search"
                        )
                    )
                ),
                ApiState.Thinking("Preparing final answer"),
                ApiState.Success("Final searched answer"),
                ApiState.Done
            ),
            states.withoutUsageUpdates()
        )
        assertEquals(2, openAIAPI.chatCompletionRequests.size)
        openAIAPI.chatCompletionRequests.forEach { request -> assertRichAnswerGuidanceOnce(request.systemText()) }
        assertTrue(openAIAPI.chatCompletionRequests.all { request -> request.thinking == null })
        assertTrue(openAIAPI.chatCompletionRequests.all { request -> request.temperature == null && request.topP == null })
        assertTrue(
            openAIAPI.chatCompletionRequests[1].messages.any { message ->
                message.reasoningContent == "Need current sources"
            }
        )
    }

    @Test
    fun `custom chat completions extract thinking tags split across chunks`() = runBlocking {
        val openAIAPI = RecordingOpenAIAPI(
            chatCompletionResponses = mutableListOf(
                flowOf(
                    ChatCompletionChunk(
                        choices = listOf(
                            Choice(
                                index = 0,
                                delta = Delta(content = "<thinkin")
                            )
                        )
                    ),
                    ChatCompletionChunk(
                        choices = listOf(
                            Choice(
                                index = 0,
                                delta = Delta(content = "g>Plan")
                            )
                        )
                    ),
                    ChatCompletionChunk(
                        choices = listOf(
                            Choice(
                                index = 0,
                                delta = Delta(content = "</thinking>Answer")
                            )
                        )
                    )
                )
            )
        )
        val repository = createRepository(openAIAPI = openAIAPI)

        val states = repository.completeChat(
            userMessages = listOf(MessageV2(content = "Hi", platformType = null)),
            assistantMessages = emptyList(),
            platform = customPlatform().copy(model = "deepseek-reasoner")
        ).toList()

        assertEquals(
            listOf(
                ApiState.Loading,
                ApiState.Thinking("Plan"),
                ApiState.Success("Answer"),
                ApiState.Done
            ),
            states.withoutUsageUpdates()
        )
    }

    @Test
    fun `groq reasoning disabled hides qwen reasoning`() = runBlocking {
        val groqAPI = FakeGroqAPI(emptyFlow())
        val repository = createRepository(groqAPI = groqAPI)

        repository.completeChat(
            userMessages = listOf(MessageV2(content = "Hi", platformType = null)),
            assistantMessages = emptyList(),
            platform = groqPlatform(reasoning = false, model = "qwen/qwen3-32b"),
            reasoningMode = ReasoningMode.OFF
        ).toList()

        val request = groqAPI.lastRequest
        assertEquals("hidden", request?.reasoningFormat)
        assertNull(request?.includeReasoning)
        assertNull(request?.reasoningEffort)
    }

    @Test
    fun `groq reasoning disabled turns off gpt oss reasoning`() = runBlocking {
        val groqAPI = FakeGroqAPI(emptyFlow())
        val repository = createRepository(groqAPI = groqAPI)

        repository.completeChat(
            userMessages = listOf(MessageV2(content = "Hi", platformType = null)),
            assistantMessages = emptyList(),
            platform = groqPlatform(reasoning = false, model = "openai/gpt-oss-20b"),
            reasoningMode = ReasoningMode.OFF
        ).toList()

        val request = groqAPI.lastRequest
        assertNull(request?.reasoningFormat)
        assertEquals(false, request?.includeReasoning)
        assertNull(request?.reasoningEffort)
    }

    @Test
    fun `failed historical turn is excluded from subsequent inline budget checks`() = runBlocking {
        val openAIAPI = RecordingOpenAIAPI()
        val repository = createRepository(openAIAPI = openAIAPI)
        val tempDir = kotlin.io.path.createTempDirectory("context-inline-budget").toFile().apply {
            deleteOnExit()
        }
        val missingAttachmentFile = File(tempDir, "oversized-${UUID.randomUUID()}.png")
        if (missingAttachmentFile.exists()) {
            missingAttachmentFile.delete()
        }
        assertFalse(missingAttachmentFile.exists())
        val failedTurnAttachment = ChatAttachment(
            localFilePath = missingAttachmentFile.absolutePath,
            preparedFilePath = missingAttachmentFile.absolutePath,
            displayName = "oversized.png",
            mimeType = "image/png",
            sizeBytes = 13L * 1024 * 1024
        )
        val customPlatform = customPlatform()

        val states = repository.completeChat(
            userMessages = listOf(
                MessageV2(
                    id = 1,
                    content = "",
                    platformType = null,
                    attachments = listOf(failedTurnAttachment)
                ),
                MessageV2(
                    id = 2,
                    content = "Try again with text only",
                    platformType = null
                )
            ),
            assistantMessages = listOf(
                listOf(
                    MessageV2(
                        id = 11,
                        content = "Error: These images are too large to upload safely on this provider.",
                        platformType = customPlatform.uid
                    )
                ),
                listOf(
                    MessageV2(
                        id = 12,
                        content = "",
                        platformType = customPlatform.uid
                    )
                )
            ),
            platform = customPlatform
        ).toList()

        assertEquals(listOf(ApiState.Loading, ApiState.Done), states.withoutUsageUpdates())
        assertEquals(1, openAIAPI.streamChatCompletionCalls)
    }

    @Test
    fun `unknown compatible model retains a recent turn beyond the old 6k cap`() = runBlocking {
        val api = RecordingOpenAIAPI()
        val platform = customPlatform()
        val prior = "previous-note " + " hello".repeat(7_500)
        createRepository(openAIAPI = api).completeChat(
            userMessages = listOf(MessageV2(id = 1, content = prior, platformType = null),
                MessageV2(id = 2, content = "continue", platformType = null)),
            assistantMessages = listOf(listOf(MessageV2(id = 3, content = "saved", platformType = platform.uid))),
            platform = platform
        ).toList()
        val raw = checkNotNull(api.lastChatCompletionRequest).messages.drop(1).flatMap { message ->
            message.content.filterIsInstance<OpenAITextContent>().map { it.text }
        }
        assertEquals(3, raw.size)
        assertTrue(raw[0].endsWith("\n$prior"))
        assertEquals("saved", raw[1])
        assertTrue(raw[2].startsWith("<temporal_context>\n"))
        assertTrue(raw[2].endsWith("\n\ncontinue"))
    }

    @Test
    fun `older turns are omitted while exact bounded recent raw history remains`() = runBlocking {
        val openAIAPI = RecordingOpenAIAPI()
        val repository = createRepository(openAIAPI = openAIAPI)
        val customPlatform = customPlatform()

        repository.completeChat(
            userMessages = (1..8).map { index ->
                MessageV2(
                    id = index,
                    content = "topic-$index user detail",
                    platformType = null
                )
            },
            assistantMessages = (1..8).map { index ->
                listOf(
                    MessageV2(
                        id = 100 + index,
                        content = "topic-$index assistant detail",
                        platformType = customPlatform.uid
                    )
                )
            },
            platform = customPlatform.copy(systemPrompt = "Base system prompt")
        ).toList()

        val request = checkNotNull(openAIAPI.lastChatCompletionRequest)
        assertTrue(request.systemText().contains("Base system prompt"))
        assertFalse(request.allSystemText().contains("较早对话摘要"))
        val raw = request.messages.drop(1).flatMap { message ->
            message.content.filterIsInstance<OpenAITextContent>().map { textContent ->
                textContent.text
                    .replace(Regex("^<temporal_context>[\\s\\S]*?</temporal_context>\\n\\n"), "")
                    .replace(Regex("^\\[[^\\]]+\\]\\n"), "")
            }
        }
        // This replay fixture supplies both roles for turn 8; preserve its raw pair too.
        assertEquals((2..8).flatMap { index ->
            listOf("topic-$index user detail", "topic-$index assistant detail")
        }, raw)
    }

    @Test
    fun `web search off does not call web search repository`() = runBlocking {
        val openAIAPI = RecordingOpenAIAPI()
        val webSearchRepository = RecordingWebSearchRepository(
            Result.success(listOf(webSearchResult()))
        )
        val repository = createRepository(
            openAIAPI = openAIAPI,
            settingRepository = settingRepository(WebSearchMode.Off),
            webSearchRepository = webSearchRepository
        )

        repository.completeChat(
            userMessages = listOf(MessageV2(content = "latest question", platformType = null)),
            assistantMessages = emptyList(),
            platform = customPlatform(systemPrompt = "Base system prompt")
        ).toList()

        assertTrue(webSearchRepository.queries.isEmpty())
        assertFalse(systemText(openAIAPI).contains("Web search results"))
    }

    @Test
    fun `auto web search uses generic tool loop and injects tool results into final request`() = runBlocking {
        val openAIAPI = RecordingOpenAIAPI(
            chatCompletionResponses = mutableListOf(
                chatCompletionFlow(
                    """{"type":"tool_calls","tool_calls":[{"id":"call_1","name":"web_search","arguments":{"query":"current Android target SDK"}}]}"""
                ),
                chatCompletionFlow("""{"type":"final_answer","content":"Draft searched answer"}"""),
                chatCompletionFlow("<thinking>Checked sources</thinking>Final searched answer")
            )
        )
        val webSearchRepository = RecordingWebSearchRepository(
            Result.success(listOf(webSearchResult()))
        )
        val repository = createRepository(
            openAIAPI = openAIAPI,
            settingRepository = settingRepository(
                webSearchMode = WebSearchMode.Auto,
                toolCallingMode = ToolCallingMode.Auto
            ),
            webSearchRepository = webSearchRepository
        )

        val states = repository.completeChat(
            userMessages = listOf(MessageV2(content = "What is the current Android target SDK?", platformType = null)),
            assistantMessages = emptyList(),
            platform = customPlatform()
        ).toList()

        assertEquals(
            listOf(
                ApiState.Loading,
                ApiState.ToolStarted("web_search", "current Android target SDK"),
                ApiState.ToolFinished("web_search", "current Android target SDK"),
                ApiState.SourcesUpdated(
                    listOf(
                        MessageSourceMetadata(
                            title = "Example Source",
                            url = "https://example.com/source",
                            snippet = "Example search snippet",
                            sourceToolName = "web_search"
                        )
                    )
                ),
                ApiState.Thinking("Checked sources"),
                ApiState.Success("Final searched answer"),
                ApiState.Done
            ),
            states.withoutUsageUpdates()
        )
        assertEquals(listOf("current Android target SDK"), webSearchRepository.queries)
        assertEquals(3, openAIAPI.streamChatCompletionCalls)
        assertTrue(openAIAPI.chatCompletionRequests[0].systemText().contains("Enabled tool signatures:"))
        assertTrue(openAIAPI.chatCompletionRequests[1].systemText().contains("Tool scratchpad:"))
        assertTrue(openAIAPI.chatCompletionRequests[1].systemText().contains("Example Source"))
        assertTrue(openAIAPI.chatCompletionRequests[1].systemText().contains("https://example.com/source"))
        assertTrue(openAIAPI.chatCompletionRequests[2].systemText().contains("已有针对用户最新请求的工具结果"))
        assertTrue(openAIAPI.chatCompletionRequests[2].systemText().contains("Draft searched answer"))
        openAIAPI.chatCompletionRequests.forEach { request -> assertRichAnswerGuidanceOnce(request.systemText()) }
        assertTrue(openAIAPI.chatCompletionRequests[0].systemText().contains("ONLY to the decoded final_answer.content string"))
        assertFalse(openAIAPI.chatCompletionRequests[2].systemText().contains("Answer formatting within the tool JSON protocol"))
    }

    @Test
    fun `tool calling off skips tool loop even when web search mode is auto`() = runBlocking {
        val openAIAPI = RecordingOpenAIAPI(
            chatCompletionResponses = mutableListOf(
                chatCompletionFlow("Normal answer")
            )
        )
        val webSearchRepository = RecordingWebSearchRepository(
            Result.success(listOf(webSearchResult()))
        )
        val repository = createRepository(
            openAIAPI = openAIAPI,
            settingRepository = settingRepository(
                webSearchMode = WebSearchMode.Auto,
                toolCallingMode = ToolCallingMode.Off
            ),
            webSearchRepository = webSearchRepository
        )

        val states = repository.completeChat(
            userMessages = listOf(MessageV2(content = "What is the current Android target SDK?", platformType = null)),
            assistantMessages = emptyList(),
            platform = customPlatform()
        ).toList()

        assertEquals(
            listOf(
                ApiState.Loading,
                ApiState.Success("Normal answer"),
                ApiState.Done
            ),
            states.withoutUsageUpdates()
        )
        assertTrue(webSearchRepository.queries.isEmpty())
        assertEquals(1, openAIAPI.streamChatCompletionCalls)
        assertFalse(openAIAPI.chatCompletionRequests.single().systemText().contains("Enabled tool signatures:"))
        assertRichAnswerGuidanceOnce(openAIAPI.chatCompletionRequests.single().systemText())
    }

    @Test
    fun `json direct answer decodes rich content without changing the tool envelope or adding a request`() = runBlocking {
        val content = """
            <ui-card title="迁移计划">
            先保留现状，再验证新版本。
            <ui-steps>
            <ui-step title="备份">
            保存当前配置。
            </ui-step>
            <ui-step title="验证">
            用备份恢复后检查结果。
            </ui-step>
            </ui-steps>
            <ui-callout tone="info" title="验收">
            恢复验证通过后再迁移。
            </ui-callout>
            </ui-card>
        """.trimIndent()
        val envelope = buildJsonObject {
            put("type", JsonPrimitive("final_answer"))
            put("content", JsonPrimitive(content))
        }.toString()
        val openAIAPI = RecordingOpenAIAPI(
            chatCompletionResponses = mutableListOf(chatCompletionFlow(envelope))
        )
        val states = createRepository(
            openAIAPI = openAIAPI,
            settingRepository = settingRepository(WebSearchMode.Off, ToolCallingMode.Auto)
        ).completeChat(
            userMessages = listOf(MessageV2(content = "帮我制定迁移计划", platformType = null)),
            assistantMessages = emptyList(),
            platform = customPlatform()
        ).toList()

        assertEquals(content, states.filterIsInstance<ApiState.Success>().joinToString("") { it.textChunk })
        val request = openAIAPI.chatCompletionRequests.single()
        assertNull(request.tools)
        assertNull(request.toolChoice)
        assertTrue(request.systemText().contains("Enabled tool signatures:"))
        assertTrue(request.systemText().contains("ONLY to the decoded final_answer.content string"))
        assertRichAnswerGuidanceOnce(request.systemText())
        val document = RichContentParser().parse(content)
        assertTrue(document.diagnostics.toString(), document.diagnostics.isEmpty())
        assertEquals("ui-card", (document.nodes.single() as RichNode.Component).name)
    }

    @Test
    fun `opencode deepseek json answer streams decoded content before provider finishes`() = runBlocking {
        val firstBodyReceived = CompletableDeferred<Unit>()
        var providerFinished = false
        val openAIAPI = RecordingOpenAIAPI(
            chatCompletionResponses = mutableListOf(
                flow {
                    emit(ChatCompletionChunk(choices = listOf(Choice(index = 0, delta = Delta(reasoningContent = "Plan")))))
                    emit(ChatCompletionChunk(choices = listOf(Choice(index = 0, delta = Delta(content = """{"type":"final_answer","content":"First""")))))
                    firstBodyReceived.await()
                    emit(ChatCompletionChunk(choices = listOf(Choice(index = 0, delta = Delta(content = "\\nSecond")))))
                    emit(ChatCompletionChunk(choices = listOf(Choice(index = 0, delta = Delta(content = "\"}")))))
                    providerFinished = true
                }
            )
        )
        val states = mutableListOf<ApiState>()
        withTimeout(3_000) {
            createRepository(
                openAIAPI = openAIAPI,
                settingRepository = settingRepository(WebSearchMode.Off, ToolCallingMode.Auto)
            ).completeChat(
                userMessages = listOf(MessageV2(content = "Explain", platformType = null)),
                assistantMessages = emptyList(),
                platform = customPlatform().copy(apiUrl = "https://opencode.ai/zen/go/v1", model = "deepseek-v4-pro")
            ).collect { state ->
                states += state
                if (state is ApiState.Success && !firstBodyReceived.isCompleted) {
                    assertEquals("First", state.textChunk)
                    assertFalse(providerFinished)
                    firstBodyReceived.complete(Unit)
                }
            }
        }
        assertTrue(providerFinished)
        assertEquals("First\nSecond", states.filterIsInstance<ApiState.Success>().joinToString("") { it.textChunk })
        assertEquals(1, openAIAPI.streamChatCompletionCalls)
        assertEquals(ApiState.Done, states.last())
    }

    @Test
    fun `json preview rolls back malformed and duplicate key content before final display`() = runBlocking {
        listOf(
            """{"type":"final_answer","content":"Preview""" to listOf("Recovered"),
            """{"type":"final_answer","content":"Preview","content":"Correct"}""" to emptyList()
        ).forEach { (envelope, fallbackAnswers) ->
            val openAIAPI = RecordingOpenAIAPI(
                chatCompletionResponses = (listOf(chatCompletionFlow(envelope)) + fallbackAnswers.map { chatCompletionFlow(it) }).toMutableList()
            )
            val states = createRepository(
                openAIAPI = openAIAPI,
                settingRepository = settingRepository(WebSearchMode.Off, ToolCallingMode.Auto)
            ).completeChat(
                userMessages = listOf(MessageV2(content = "Explain", platformType = null)),
                assistantMessages = emptyList(),
                platform = customPlatform()
            ).toList()
            assertTrue(states.any { it is ApiState.Success && it.textChunk == "Preview" })
            val rollbackIndex = states.indexOfFirst { it is ApiState.StreamRollback }
            assertTrue(rollbackIndex >= 0)
            assertTrue(rollbackIndex < states.indexOfLast { it is ApiState.Success })
            assertEquals(fallbackAnswers.singleOrNull() ?: "Correct", states.visibleBodyAfterStreamControls())
            assertEquals(1 + fallbackAnswers.size, openAIAPI.streamChatCompletionCalls)
        }
    }

    @Test
    fun `json content before type stays buffered and is emitted once after validation`() = runBlocking {
        val openAIAPI = RecordingOpenAIAPI(
            chatCompletionResponses = mutableListOf(chatCompletionFlow("""{"content":"Final","type":"final_answer"}"""))
        )
        val states = createRepository(
            openAIAPI = openAIAPI,
            settingRepository = settingRepository(WebSearchMode.Off, ToolCallingMode.Auto)
        ).completeChat(
            userMessages = listOf(MessageV2(content = "Explain", platformType = null)),
            assistantMessages = emptyList(),
            platform = customPlatform()
        ).toList()
        assertEquals(listOf(ApiState.Success("Final")), states.filterIsInstance<ApiState.Success>())
        assertEquals(1, openAIAPI.streamChatCompletionCalls)
    }

    @Test
    fun `json preview is reverted before a validated tool call executes and drafts stay private`() = runBlocking {
        val openAIAPI = RecordingOpenAIAPI(
            chatCompletionResponses = mutableListOf(
                chatCompletionFlow("""{"type":"final_answer","content":"Discard preview","type":"tool_calls","tool_calls":[{"id":"call_1","name":"current_datetime","arguments":{}}]}"""),
                chatCompletionFlow("""{"type":"final_answer","content":"Private draft"}"""),
                chatCompletionFlow("Final answer")
            )
        )
        val states = createRepository(
            openAIAPI = openAIAPI,
            settingRepository = settingRepository(WebSearchMode.Off, ToolCallingMode.Auto)
        ).completeChat(
            userMessages = listOf(MessageV2(content = "What time is it?", platformType = null)),
            assistantMessages = emptyList(),
            platform = customPlatform()
        ).toList()
        val rollbackIndex = states.indexOfFirst { it is ApiState.StreamRollback }
        val toolIndex = states.indexOfFirst { it is ApiState.ToolStarted }
        assertTrue(rollbackIndex >= 0 && toolIndex > rollbackIndex)
        assertEquals("Final answer", states.visibleBodyAfterStreamControls())
        assertFalse(states.filterIsInstance<ApiState.Success>().any { it.textChunk.contains("Private draft") || it.textChunk.contains("arguments") })
        assertEquals(3, openAIAPI.streamChatCompletionCalls)
    }

    @Test
    fun `json final answer whitespace survives preview and final validation without duplication`() = runBlocking {
        val openAIAPI = RecordingOpenAIAPI(
            chatCompletionResponses = mutableListOf(chatCompletionFlow("""{"type":"final_answer","content":" \nAnswer\t "}"""))
        )
        val states = createRepository(
            openAIAPI = openAIAPI,
            settingRepository = settingRepository(WebSearchMode.Off, ToolCallingMode.Auto)
        ).completeChat(
            userMessages = listOf(MessageV2(content = "Explain", platformType = null)),
            assistantMessages = emptyList(),
            platform = customPlatform()
        ).toList()
        assertEquals(" \nAnswer\t ", states.filterIsInstance<ApiState.Success>().joinToString("") { it.textChunk })
        assertFalse(states.any { it is ApiState.StreamRollback })
    }

    @Test
    fun `json network retry rolls back preview and decodes the replacement without duplicates`() = runBlocking {
        val openAIAPI = RecordingOpenAIAPI(
            chatCompletionResponses = mutableListOf(
                flow {
                    emit(ChatCompletionChunk(choices = listOf(Choice(index = 0, delta = Delta(content = """{"type":"final_answer","content":"Discarded""")))))
                    throw IOException("disconnected")
                },
                chatCompletionFlow("""{"type":"final_answer","content":"Replacement"}""")
            )
        )
        val states = withTimeout(5_000) {
            createRepository(
                openAIAPI = openAIAPI,
                settingRepository = settingRepository(WebSearchMode.Off, ToolCallingMode.Auto)
            ).completeChat(
                userMessages = listOf(MessageV2(content = "Explain", platformType = null)),
                assistantMessages = emptyList(),
                platform = customPlatform()
            ).toList()
        }
        assertTrue(states.any { it is ApiState.Success && it.textChunk == "Discarded" })
        assertTrue(states.any { it is ApiState.StreamRollback })
        assertEquals("Replacement", states.visibleBodyAfterStreamControls())
        assertEquals(2, openAIAPI.streamChatCompletionCalls)
    }

    @Test
    fun `stopping a json answer retains its visible partial content`() = runBlocking {
        val openAIAPI = RecordingOpenAIAPI(
            chatCompletionResponses = mutableListOf(chatCompletionFlow("""{"type":"final_answer","content":"Partial"""))
        )
        val states = mutableListOf<ApiState>()
        try {
            createRepository(
                openAIAPI = openAIAPI,
                settingRepository = settingRepository(WebSearchMode.Off, ToolCallingMode.Auto)
            ).completeChat(
                userMessages = listOf(MessageV2(content = "Explain", platformType = null)),
                assistantMessages = emptyList(),
                platform = customPlatform()
            ).collect { state ->
                states += state
                if (state is ApiState.Success) throw CancellationException("User stopped")
            }
        } catch (_: CancellationException) {
            // Same cancellation signal used by the UI's stop action.
        }
        assertEquals("Partial", states.visibleBodyAfterStreamControls())
        assertFalse(states.any { it is ApiState.StreamRollback })
    }

    @Test
    fun `tool calling auto keeps only non search tools when web search mode is off`() = runBlocking {
        val openAIAPI = RecordingOpenAIAPI(
            chatCompletionResponses = mutableListOf(
                chatCompletionFlow("""{"type":"final_answer","content":"Normal answer"}""")
            )
        )
        val webSearchRepository = RecordingWebSearchRepository(
            Result.success(listOf(webSearchResult()))
        )
        val repository = createRepository(
            openAIAPI = openAIAPI,
            settingRepository = settingRepository(
                webSearchMode = WebSearchMode.Off,
                toolCallingMode = ToolCallingMode.Auto
            ),
            webSearchRepository = webSearchRepository
        )

        val states = repository.completeChat(
            userMessages = listOf(MessageV2(content = "What is the current Android target SDK?", platformType = null)),
            assistantMessages = emptyList(),
            platform = customPlatform()
        ).toList()

        assertEquals(
            listOf(
                ApiState.Loading,
                ApiState.Success("Normal answer"),
                ApiState.Done
            ),
            states.withoutUsageUpdates()
        )
        assertTrue(webSearchRepository.queries.isEmpty())
        assertEquals(1, openAIAPI.streamChatCompletionCalls)
        val toolPrompt = openAIAPI.chatCompletionRequests.single().systemText()
        assertTrue(toolPrompt.contains("Enabled tool signatures:"))
        assertTrue(toolPrompt.contains("discover_tools"))
        assertFalse(toolPrompt.contains("current_datetime"))
        assertFalse(toolPrompt.contains("device_location"))
        assertFalse(toolPrompt.contains("web_search"))
        assertFalse(toolPrompt.contains("fetch_url"))
    }

    @Test
    fun `tool calling auto hides individually disabled tools`() = runBlocking {
        val openAIAPI = RecordingOpenAIAPI(
            chatCompletionResponses = mutableListOf(
                chatCompletionFlow("""{"type":"final_answer","content":"Normal answer"}""")
            )
        )
        val repository = createRepository(
            openAIAPI = openAIAPI,
            settingRepository = settingRepository(
                webSearchMode = WebSearchMode.Off,
                toolCallingMode = ToolCallingMode.Auto,
                disabledToolNames = setOf(ToolDefinition.CurrentDateTime.name)
            )
        )

        repository.completeChat(
            userMessages = listOf(MessageV2(content = "What time is it?", platformType = null)),
            assistantMessages = emptyList(),
            platform = customPlatform()
        ).toList()

        val toolPrompt = openAIAPI.chatCompletionRequests.single().systemText()
        assertTrue(toolPrompt.contains("Enabled tool signatures:"))
        assertTrue(toolPrompt.contains(ToolDefinition.DiscoverTools.name))
        assertFalse(toolPrompt.contains(ToolDefinition.CurrentDateTime.name))
        assertFalse(toolPrompt.contains(ToolDefinition.DeviceLocation.name))
    }

    /**
     * Disabling every built-in cannot switch the tool protocol off. `propose_memory_change` is
     * `userOverrideAllowed = false`, so it stays active and keeps the catalog non-empty — the request
     * still carries the JSON envelope contract. It is also resident, so it is the one signature that
     * stays advertised; with no on-demand tool left there is nothing for `discover_tools` to add.
     */
    @Test
    fun `disabling every built-in keeps the tool protocol for the internal proposal tool`() = runBlocking {
        val openAIAPI = RecordingOpenAIAPI(
            chatCompletionResponses = mutableListOf(
                chatCompletionFlow("""{"type":"final_answer","content":"Normal answer"}""")
            )
        )
        val repository = createRepository(
            openAIAPI = openAIAPI,
            settingRepository = settingRepository(
                webSearchMode = WebSearchMode.Auto,
                toolCallingMode = ToolCallingMode.Auto,
                disabledToolNames = ToolDefinition.BuiltIns.map { definition -> definition.name }.toSet()
            )
        )

        val states = repository.completeChat(
            userMessages = listOf(MessageV2(content = "Hello", platformType = null)),
            assistantMessages = emptyList(),
            platform = customPlatform()
        ).toList()

        assertEquals(
            listOf(ApiState.Loading, ApiState.Success("Normal answer"), ApiState.Done),
            states.withoutUsageUpdates()
        )
        assertEquals(1, openAIAPI.streamChatCompletionCalls)
        val systemText = openAIAPI.chatCompletionRequests.single().allSystemText()
        assertTrue(systemText.contains("""{"type":"final_answer","content":"answer text"}"""))
        assertTrue(systemText.contains("Enabled tool signatures:"))
        assertTrue(systemText.contains(ToolDefinition.ProposeMemoryChange.name))
        assertFalse(systemText.contains("${ToolDefinition.DiscoverTools.name}("))
        ToolDefinition.BuiltIns
            .filterNot { definition -> definition.name == ToolDefinition.ProposeMemoryChange.name }
            .forEach { definition ->
                assertFalse(systemText.contains("${definition.name}("))
            }
    }

    @Test
    fun `tool preference read failure disables tools`() = runBlocking {
        val openAIAPI = RecordingOpenAIAPI(
            chatCompletionResponses = mutableListOf(chatCompletionFlow("Normal answer"))
        )
        val webSearchRepository = RecordingWebSearchRepository(
            Result.success(listOf(webSearchResult()))
        )
        val repository = createRepository(
            openAIAPI = openAIAPI,
            settingRepository = settingRepository(
                webSearchMode = WebSearchMode.Auto,
                toolCallingMode = ToolCallingMode.Auto,
                disabledToolNamesFailure = IllegalStateException("preferences unavailable")
            ),
            webSearchRepository = webSearchRepository
        )

        val states = repository.completeChat(
            userMessages = listOf(MessageV2(content = "latest question", platformType = null)),
            assistantMessages = emptyList(),
            platform = customPlatform()
        ).toList()

        assertEquals(
            listOf(ApiState.Loading, ApiState.Success("Normal answer"), ApiState.Done),
            states.withoutUsageUpdates()
        )
        assertTrue(webSearchRepository.queries.isEmpty())
        assertFalse(openAIAPI.chatCompletionRequests.single().systemText().contains("Enabled tool signatures:"))
    }

    @Test
    fun `tool calling auto hides web search tools when backend is not configured`() = runBlocking {
        val openAIAPI = RecordingOpenAIAPI(
            chatCompletionResponses = mutableListOf(
                chatCompletionFlow("""{"type":"final_answer","content":"Normal answer"}""")
            )
        )
        val webSearchRepository = RecordingWebSearchRepository(
            Result.success(listOf(webSearchResult()))
        )
        val repository = createRepository(
            openAIAPI = openAIAPI,
            settingRepository = settingRepository(
                webSearchMode = WebSearchMode.Auto,
                toolCallingMode = ToolCallingMode.Auto,
                webSearchBaseUrl = ""
            ),
            webSearchRepository = webSearchRepository
        )

        val states = repository.completeChat(
            userMessages = listOf(MessageV2(content = "What is the current Android target SDK?", platformType = null)),
            assistantMessages = emptyList(),
            platform = customPlatform()
        ).toList()

        assertEquals(
            listOf(
                ApiState.Loading,
                ApiState.Success("Normal answer"),
                ApiState.Done
            ),
            states.withoutUsageUpdates()
        )
        assertTrue(webSearchRepository.queries.isEmpty())
        assertEquals(1, openAIAPI.streamChatCompletionCalls)
        val toolPrompt = openAIAPI.chatCompletionRequests.single().systemText()
        assertTrue(toolPrompt.contains("Enabled tool signatures:"))
        assertTrue(toolPrompt.contains("discover_tools"))
        assertFalse(toolPrompt.contains("current_datetime"))
        assertFalse(toolPrompt.contains("device_location"))
        assertFalse(toolPrompt.contains("web_search"))
        assertFalse(toolPrompt.contains("fetch_url"))
    }

    @Test
    fun `tool calling auto keeps non search tool when web search mode is off`() = runBlocking {
        val openAIAPI = RecordingOpenAIAPI(
            chatCompletionResponses = mutableListOf(
                chatCompletionFlow(
                    """{"type":"tool_calls","tool_calls":[{"id":"call_1","name":"current_datetime","arguments":{}}]}"""
                ),
                chatCompletionFlow("""{"type":"final_answer","content":"Draft from datetime"}"""),
                chatCompletionFlow("Final answer with datetime")
            )
        )
        val webSearchRepository = RecordingWebSearchRepository(
            Result.success(listOf(webSearchResult()))
        )
        val repository = createRepository(
            openAIAPI = openAIAPI,
            settingRepository = settingRepository(
                webSearchMode = WebSearchMode.Off,
                toolCallingMode = ToolCallingMode.Auto
            ),
            webSearchRepository = webSearchRepository
        )

        val states = repository.completeChat(
            userMessages = listOf(MessageV2(content = "What time is it?", platformType = null)),
            assistantMessages = emptyList(),
            platform = customPlatform()
        ).toList()

        assertEquals(ApiState.Loading, states.first())
        assertTrue(states.contains(ApiState.ToolStarted("current_datetime", "current_datetime")))
        assertTrue(states.contains(ApiState.ToolFinished("current_datetime", "current_datetime")))
        assertTrue(states.contains(ApiState.Success("Final answer with datetime")))
        assertEquals(ApiState.Done, states.last())
        assertTrue(webSearchRepository.queries.isEmpty())
        assertEquals(3, openAIAPI.streamChatCompletionCalls)
        val firstToolPrompt = openAIAPI.chatCompletionRequests[0].systemText()
        assertTrue(firstToolPrompt.contains("Enabled tool signatures:"))
        assertTrue(firstToolPrompt.contains(ToolDefinition.DiscoverTools.name))
        assertTrue(firstToolPrompt.contains("current_datetime"))
        assertFalse(firstToolPrompt.contains("device_location"))
        assertFalse(firstToolPrompt.contains("web_search"))
        assertFalse(firstToolPrompt.contains("fetch_url"))
    }

    @Test
    fun `disabled web search tool call is rejected without execution`() = runBlocking {
        val openAIAPI = RecordingOpenAIAPI(
            chatCompletionResponses = mutableListOf(
                chatCompletionFlow(
                    """{"type":"tool_calls","tool_calls":[{"id":"call_1","name":"web_search","arguments":{"query":"current news"}}]}"""
                ),
                chatCompletionFlow("""{"type":"final_answer","content":"Draft without unavailable tool"}"""),
                chatCompletionFlow("Final answer after rejection")
            )
        )
        val webSearchRepository = RecordingWebSearchRepository(
            Result.success(listOf(webSearchResult()))
        )
        val repository = createRepository(
            openAIAPI = openAIAPI,
            settingRepository = settingRepository(
                webSearchMode = WebSearchMode.Off,
                toolCallingMode = ToolCallingMode.Auto
            ),
            webSearchRepository = webSearchRepository
        )

        val states = repository.completeChat(
            userMessages = listOf(MessageV2(content = "Search current news", platformType = null)),
            assistantMessages = emptyList(),
            platform = customPlatform()
        ).toList()

        assertEquals(ApiState.Loading, states.first())
        assertTrue(states.contains(ApiState.ToolFailed("web_search", "tool_unavailable:web_search")))
        assertTrue(states.contains(ApiState.Success("Final answer after rejection")))
        assertEquals(ApiState.Done, states.last())
        assertTrue(webSearchRepository.queries.isEmpty())
        assertEquals(3, openAIAPI.streamChatCompletionCalls)
        assertTrue(openAIAPI.chatCompletionRequests[1].systemText().contains("tool_unavailable:web_search"))
    }

    @Test
    fun `openai native tools use filtered non search tool list`() = runBlocking {
        val promptTraceStore = PromptTraceStore()
        val openAIAPI = RecordingOpenAIAPI(
            responsesResponses = mutableListOf(
                flowOf(
                    FunctionCallArgumentsDoneEvent(
                        itemId = "fc_1",
                        outputIndex = 0,
                        callId = "call_1",
                        name = "current_datetime",
                        arguments = "{}"
                    )
                ),
                flowOf(
                    OutputTextDeltaEvent(
                        itemId = "msg_1",
                        outputIndex = 0,
                        contentIndex = 0,
                        delta = "Final native datetime answer"
                    )
                )
            )
        )
        val webSearchRepository = RecordingWebSearchRepository(
            Result.success(listOf(webSearchResult()))
        )
        val repository = createRepository(
            openAIAPI = openAIAPI,
            settingRepository = settingRepository(
                webSearchMode = WebSearchMode.Off,
                toolCallingMode = ToolCallingMode.Auto
            ),
            webSearchRepository = webSearchRepository,
            toolLoopOrchestrator = toolLoopOrchestrator(
                webSearchRepository = webSearchRepository,
                config = ToolLoopConfig(maxToolRounds = 1)
            ),
            promptTraceStore = promptTraceStore
        )

        val states = repository.completeChat(
            userMessages = listOf(MessageV2(content = "What time is it?", platformType = null)),
            assistantMessages = emptyList(),
            platform = openAIPlatform()
        ).toList()

        assertEquals(ApiState.Loading, states.first())
        assertTrue(states.contains(ApiState.ToolStarted("current_datetime", "current_datetime")))
        assertTrue(states.contains(ApiState.ToolFinished("current_datetime", "current_datetime")))
        assertTrue(states.contains(ApiState.Success("Final native datetime answer")))
        assertEquals(ApiState.Done, states.last())
        assertTrue(webSearchRepository.queries.isEmpty())
        assertEquals(2, openAIAPI.streamResponsesCalls)
        assertEquals(
            listOf(
                ToolDefinition.DiscoverTools.name,
                ToolDefinition.ProposeMemoryChange.name,
                ToolDefinition.AskUserQuestion.name,
                ToolDefinition.CurrentDateTime.name
            ),
            openAIAPI.responsesRequests[0].tools.orEmpty().map { tool -> tool.name }
        )
        assertFalse(openAIAPI.responsesRequests[0].instructions.orEmpty().contains("web_search"))
        // The final round keeps the tool that ran declared, pinned to "none".
        assertEquals(
            listOf(ToolDefinition.CurrentDateTime.name),
            openAIAPI.responsesRequests[1].tools.orEmpty().map { tool -> tool.name }
        )
        assertEquals(ResponseToolChoice.None, openAIAPI.responsesRequests[1].toolChoice)
        assertTrue(openAIAPI.responsesRequests[1].instructions.orEmpty().contains("不要再调用工具"))
        assertTrue(openAIAPI.responsesRequests[1].instructions.orEmpty().contains("function_call_output"))
        val chronologicalTraces = promptTraceStore.entries.value.asReversed()
        assertEquals(
            listOf(PromptTraceStage.toolRequest(1), PromptTraceStage.TOOL_FINAL_ANSWER),
            chronologicalTraces.map { trace -> trace.stage }
        )
        assertEquals(
            openAIAPI.responsesRequests.map { request -> request.instructions.orEmpty() },
            chronologicalTraces.map { trace -> trace.systemPrompt }
        )
    }

    @Test
    fun `openai native sticker tools encourage proactive self expression and forbid text imitation`() = runBlocking {
        val openAIAPI = RecordingOpenAIAPI(
            responsesResponses = mutableListOf(responseTextFlow("That calls for a celebration.", null))
        )
        val stickerProviders = listOf(
            noOpToolProvider(
                definition = ToolDefinition.SearchStickers,
                discovery = ToolDiscoveryMetadata(
                    exposure = ToolExposure.Resident,
                    requiredCompanionToolNames = setOf(ToolDefinition.SendSticker.name)
                )
            ),
            noOpToolProvider(
                definition = ToolDefinition.SendSticker,
                discovery = ToolDiscoveryMetadata(
                    exposure = ToolExposure.Resident,
                    requiredCompanionToolNames = setOf(ToolDefinition.SearchStickers.name)
                )
            )
        )
        val repository = createRepository(
            openAIAPI = openAIAPI,
            settingRepository = settingRepository(
                webSearchMode = WebSearchMode.Off,
                toolCallingMode = ToolCallingMode.Auto
            ),
            toolLoopOrchestrator = ToolLoopOrchestrator(
                ToolExecutor(ToolRegistry(stickerProviders))
            )
        )

        repository.completeChat(
            userMessages = listOf(MessageV2(content = "I finally wrapped up that exhausting project.", platformType = null)),
            assistantMessages = emptyList(),
            platform = openAIPlatform()
        ).toList()

        val request = openAIAPI.responsesRequests.single()
        assertEquals(
            listOf(ToolDefinition.SearchStickers.name, ToolDefinition.SendSticker.name),
            request.tools.orEmpty().map { tool -> tool.name }
        )
        assertTrue(request.instructions.orEmpty().contains("正常但可选的回复方式"))
        assertTrue(request.instructions.orEmpty().contains("通常就用一张贴图表达"))
        assertTrue(request.instructions.orEmpty().contains("不要因为用户没提贴图就跳过"))
        assertTrue(request.instructions.orEmpty().contains("只取决于你自己想表达什么"))
        assertTrue(request.instructions.orEmpty().contains("不要每次回复都强行发送"))
        assertTrue(request.instructions.orEmpty().contains("用户明确要求时必须发送"))
        assertTrue(request.instructions.orEmpty().contains("除非工具定义明确允许用于自主表达"))
        assertFalse(request.instructions.orEmpty().contains("Use the available tools only when the latest user request needs them"))
        assertTrue(request.instructions.orEmpty().contains("只有成功调用 send_sticker 才算真正发送贴图"))
        assertTrue(request.instructions.orEmpty().contains("[assistant sent sticker: ...]"))
    }

    @Test
    fun `native web guidance does not gate proactive stickers on a web information need`() {
        val instruction = openAINativeToolInstruction(
            listOf(
                ToolDefinition.WebSearch,
                ToolDefinition.SearchStickers,
                ToolDefinition.SendSticker
            )
        )

        assertTrue(instruction.contains("只有需要当前网页信息或核查来源时才调用 web_search"))
        assertFalse(instruction.contains(ToolDefinition.FetchUrl.name))
        assertTrue(instruction.contains("除非工具定义明确允许用于自主表达"))
        assertTrue(instruction.contains("通常就用一张贴图表达"))
        assertTrue(instruction.contains("不要因为用户没提贴图就跳过"))
        assertFalse(instruction.contains("Use the available tools only when the latest user request needs current web information"))
        // The per-round cap the native paths used to enforce silently.
        assertTrue(instruction.contains("最多 ${ToolLoopConfig.Default.maxToolCallsPerRound} 个"))
        assertTrue(instruction.contains("超出的不会执行"))
        // The rule the JSON fallback prompt always had and the native paths did not, which is where a model
        // was seen writing its whole tool-call envelope into the answer.
        assertTrue(instruction.contains("不要把调用写进正文"))

        val noStickerInstruction = openAINativeToolInstruction(listOf(ToolDefinition.CurrentDateTime))
        assertFalse(noStickerInstruction.contains(ToolDefinition.SearchStickers.name))
        assertFalse(noStickerInstruction.contains(ToolDefinition.SendSticker.name))
        assertTrue(
            "every native path shares this instruction, so the rule must hold without stickers too",
            noStickerInstruction.contains("不要把调用写进正文")
        )
    }

    @Test
    fun `a sticker sent mid-turn does not close the tool channel on the work still pending`() = runBlocking {
        val pendingWorkTool = ToolDefinition.CurrentDateTime
        var pendingWorkExecuted = false
        val openAIAPI = RecordingOpenAIAPI(
            chatCompletionResponses = mutableListOf(
                chatToolCallFlow("s1", ToolDefinition.SearchStickers.name, "{\"query\":\"surprised\"}"),
                chatToolCallFlow(
                    "s2",
                    ToolDefinition.SendSticker.name,
                    "{\"sticker_id\":\"builtin.reactions.surprised_cat\"}"
                ),
                // The round that used to be impossible: the sticker is sent, but the request the user
                // actually made has not been served yet.
                chatToolCallFlow("d1", pendingWorkTool.name, "{}", content = "我去查一下。"),
                chatCompletionFlow("最终回答")
            )
        )
        val repository = createRepository(
            openAIAPI = openAIAPI,
            settingRepository = settingRepository(
                webSearchMode = WebSearchMode.Off,
                toolCallingMode = ToolCallingMode.Auto
            ),
            toolLoopOrchestrator = ToolLoopOrchestrator(
                ToolExecutor(
                    ToolRegistry(
                        listOf(
                            noOpToolProvider(
                                definition = ToolDefinition.SearchStickers,
                                content = "sticker_id=builtin.reactions.surprised_cat",
                                metadata = mapOf("candidate_count" to "1")
                            ),
                            noOpToolProvider(
                                definition = ToolDefinition.SendSticker,
                                content = "Sticker queued for local rendering."
                            ),
                            noOpToolProvider(
                                definition = pendingWorkTool,
                                discovery = ToolDiscoveryMetadata(exposure = ToolExposure.Resident),
                                onExecute = { pendingWorkExecuted = true }
                            )
                        )
                    )
                )
            )
        )

        val states = repository.completeChat(
            userMessages = listOf(MessageV2(content = "看看这个链接上有什么", platformType = null)),
            assistantMessages = emptyList(),
            platform = customPlatform().copy(
                apiUrl = "https://api.deepseek.com/v1",
                toolCallStrategy = ToolCallStrategy.AUTO,
                model = "deepseek-v4-pro"
            )
        ).toList()

        assertEquals(4, openAIAPI.streamChatCompletionCalls)
        assertTrue("the pending work must still be reachable after the sticker", pendingWorkExecuted)

        // The round after the send withholds the sticker tools and keeps everything else, so the model has a
        // channel for the call it still needs instead of a reason to write one out as prose.
        val roundAfterSend = openAIAPI.chatCompletionRequests[2]
        val offeredTools = roundAfterSend.tools.orEmpty().map { tool -> tool.function.name }
        assertTrue(offeredTools.contains(pendingWorkTool.name))
        assertFalse(offeredTools.contains(ToolDefinition.SearchStickers.name))
        assertFalse(offeredTools.contains(ToolDefinition.SendSticker.name))
        assertEquals(ChatCompletionToolChoice.Auto, roundAfterSend.toolChoice)

        assertTrue(states.filterIsInstance<ApiState.Error>().isEmpty())
        assertEquals("我去查一下。最终回答", states.visibleBodyAfterStreamControls())
    }

    @Test
    fun `a sticker-only turn keeps one reply and omits the search from the final request`() = runBlocking {
        val stickerRepository = BaselineStickerRepository()
        val openAIAPI = RecordingOpenAIAPI(
            chatCompletionResponses = mutableListOf(
                chatToolCallFlow(
                    "s1",
                    ToolDefinition.SearchStickers.name,
                    "{\"query\":\"cat\"}",
                    reasoningContent = "A playful reply could use a sticker.",
                    content = "哈哈，这个名字我收下了。"
                ),
                chatToolCallFlow(
                    "s2",
                    ToolDefinition.SendSticker.name,
                    "{\"sticker_id\":\"$BASELINE_STICKER_ID\"}",
                    content = "让我挑一张。"
                ),
                chatCompletionFlow("哈哈，那我就应下了。")
            )
        )
        val repository = createRepository(
            openAIAPI = openAIAPI,
            settingRepository = settingRepository(
                webSearchMode = WebSearchMode.Off,
                toolCallingMode = ToolCallingMode.Auto
            ),
            toolLoopOrchestrator = ToolLoopOrchestrator(
                ToolExecutor(
                    ToolRegistry(
                        listOf(
                            SearchStickersToolProvider(stickerRepository),
                            SendStickerToolProvider(stickerRepository)
                        )
                    )
                )
            )
        )

        val userMessages = listOf(MessageV2(content = "叫你啊", platformType = null))
        val messages = MutableStateFlow(
            ChatViewModel.GroupedMessages(
                userMessages = userMessages,
                assistantMessages = listOf(listOf(MessageV2(content = "", platformType = "DeepSeek")))
            )
        )
        repository.completeChat(
            userMessages = userMessages,
            assistantMessages = emptyList(),
            platform = customPlatform().copy(
                apiUrl = "https://api.deepseek.com/v1",
                toolCallStrategy = ToolCallStrategy.AUTO,
                model = "deepseek-v4-flash"
            )
        ).handleStates(messages, 0, 0, onLoadingComplete = {})

        val reply = messages.value.assistantMessages.single().single()
        assertEquals("哈哈，那我就应下了。", reply.content)
        assertEquals("A playful reply could use a sticker.", reply.thoughts)
        assertEquals(BASELINE_STICKER_ID, reply.stickerRefs.single().stickerId)

        // Nothing but stickers ran, so the loop still falls through to the final answer after the send and the
        // search exchange is still dropped from what that request carries.
        assertEquals(3, openAIAPI.streamChatCompletionCalls)
        val finalRequest = openAIAPI.chatCompletionRequests[2]
        val carriedToolCallNames = finalRequest.messages
            .flatMap { message -> message.toolCalls.orEmpty() }
            .map { call -> call.function.name }
        assertEquals(listOf(ToolDefinition.SendSticker.name), carriedToolCallNames)
    }

    @Test
    fun `openai native sticker flow directs search to send without an automatic retry`() = runBlocking {
        val openAIAPI = RecordingOpenAIAPI(
            responsesResponses = mutableListOf(
                flowOf(
                    FunctionCallArgumentsDoneEvent(
                        itemId = "sticker_search",
                        outputIndex = 0,
                        callId = "sticker_search_1",
                        name = ToolDefinition.SearchStickers.name,
                        arguments = "{\"query\":\"sticker\"}"
                    )
                ),
                flowOf(
                    FunctionCallArgumentsDoneEvent(
                        itemId = "sticker_send",
                        outputIndex = 0,
                        callId = "sticker_send_1",
                        name = ToolDefinition.SendSticker.name,
                        arguments = "{\"sticker_id\":\"builtin.reactions.crying_cat\"}"
                    )
                ),
                responseTextFlow("Final answer without a marker", null)
            )
        )
        val repository = createRepository(
            openAIAPI = openAIAPI,
            settingRepository = settingRepository(
                webSearchMode = WebSearchMode.Off,
                toolCallingMode = ToolCallingMode.Auto
            ),
            toolLoopOrchestrator = ToolLoopOrchestrator(
                ToolExecutor(
                    ToolRegistry(
                        listOf(
                            noOpToolProvider(
                                definition = ToolDefinition.SearchStickers,
                                content = "sticker_id=builtin.reactions.crying_cat",
                                metadata = mapOf("candidate_count" to "1")
                            ),
                            noOpToolProvider(
                                definition = ToolDefinition.SendSticker,
                                content = "Sticker queued for local rendering."
                            )
                        )
                    )
                )
            )
        )

        val states = repository.completeChat(
            userMessages = listOf(MessageV2(content = "Send a sticker", platformType = null)),
            assistantMessages = emptyList(),
            platform = openAIPlatform()
        ).toList()

        assertTrue(states.contains(ApiState.Success("Final answer without a marker")))
        assertEquals(3, openAIAPI.streamResponsesCalls)
        val sendRequest = openAIAPI.responsesRequests[1]
        assertEquals(
            listOf(ToolDefinition.SendSticker.name),
            sendRequest.tools.orEmpty().map { tool -> tool.name }
        )
        assertTrue(sendRequest.instructions.orEmpty().contains("你自身反应"))
        assertTrue(sendRequest.instructions.orEmpty().contains("立即调用 send_sticker"))
        assertTrue(sendRequest.instructions.orEmpty().contains("不要再次搜索"))
        assertFalse(sendRequest.instructions.orEmpty().contains("再调用一次 search_stickers"))
        val finalRequest = openAIAPI.responsesRequests[2]
        assertEquals(
            listOf(ToolDefinition.SearchStickers.name, ToolDefinition.SendSticker.name),
            finalRequest.tools.orEmpty().map { tool -> tool.name }.sorted()
        )
        assertEquals(ResponseToolChoice.None, finalRequest.toolChoice)
        assertEquals(
            listOf(ToolDefinition.SendSticker.name),
            finalRequest.input.filterIsInstance<ResponseFunctionCallInputItem>().map { item -> item.name }
        )
        assertEquals(
            listOf("sticker_send_1"),
            finalRequest.input.filterIsInstance<ResponseFunctionCallOutputItem>().map { item -> item.callId }
        )
        assertTrue(finalRequest.instructions.orEmpty().contains("贴图已进入本地渲染队列"))
        assertTrue(finalRequest.instructions.orEmpty().contains("不要再调用工具"))
    }

    @Test
    fun `current sticker request baseline report is deterministic across provider DTOs`() = runBlocking {
        val rows = listOf(
            jsonFallbackChatStickerBaseline("custom_json", customPlatform()),
            jsonFallbackChatStickerBaseline("ollama_json", ollamaPlatform()),
            groqJsonStickerBaseline(),
            openAIResponsesStickerBaseline(),
            openRouterStickerBaseline(),
            anthropicStickerBaseline(),
            googleStickerBaseline()
        )

        println(
            "sticker-request-baseline|provider|model_requests|tool_executions|" +
                "request_chars|estimated_input_tokens|system_chars|history_chars|memory_chars|" +
                "tool_schema_chars|tool_result_chars|advertised_tools|candidate_occurrences|" +
                "answer_usage|tool_usage|usage_details|sticker_presentations"
        )
        rows.forEach { row -> println(row.tableRow()) }
        assertEquals(EXPECTED_STICKER_BASELINE_ROWS, rows.map(ToolRequestBaselineRow::tableRow))

        rows.filter { row -> row.name.endsWith("_json") }.forEach { row ->
            assertEquals("${row.name} model request baseline", 3, row.modelRequests)
            assertEquals("${row.name} local execution baseline", 2, row.toolExecutions)
            assertTrue(row.advertisedToolCounts.all { count -> count == 0 })
            assertEquals("${row.name} candidate projection", 1, row.candidateOccurrences)
            assertTrue(
                "${row.name} should stay within the full answer-capable JSON request budget",
                row.estimatedInputTokens.sum() <= JSON_STICKER_TOKEN_CEILINGS.getValue(row.name)
            )
        }
        rows.filterNot { row -> row.name.endsWith("_json") }.forEach { row ->
            assertEquals("${row.name} model request baseline", 3, row.modelRequests)
            assertEquals("${row.name} local execution baseline", 2, row.toolExecutions)
            // Narrowing across the two tool rounds is the point: the whole pair, then send-only. The final
            // round names both again, but as the schema-less stubs `declaredForFinalAnswer` builds — the
            // tool_schema_chars column is what shows they are stubs (330 against 803 for real schemas).
            assertEquals("${row.name} narrows sticker schemas", listOf(2, 1, 2), row.advertisedToolCounts)
            assertEquals("${row.name} serializes candidates only before selection", 2, row.candidateOccurrences)
            assertTrue(
                "${row.name} should stay within the full answer-capable native request budget",
                row.estimatedInputTokens.sum() <= NATIVE_STICKER_TOKEN_CEILINGS.getValue(row.name)
            )
        }
        assertTrue(rows.all { row -> !row.usage.isEstimated })
        assertTrue(rows.all { row -> row.usage.details > 0 })
        assertTrue(rows.all { row -> row.stickerPresentations == 1 })
        assertTrue(rows.all { row -> row.serializedChars.all { chars -> chars > 0 } })
        assertTrue(rows.all { row -> row.estimatedInputTokens.all { tokens -> tokens > 0 } })
    }

    @Test
    fun `false auto search decision adds one traced request and aggregates its usage`() = runBlocking {
        val executions = intArrayOf(0)
        var decisionRequests = 0
        val promptTraceStore = PromptTraceStore()
        val decisionUsage = ProviderUsage(promptTokens = 11, completionTokens = 3, totalTokens = 14)
        val openAIAPI = RecordingOpenAIAPI(
            chatCompletionResponses = mutableListOf(
                chatCompletionFlow(
                    baselineJsonToolCall("search_1", ToolDefinition.SearchStickers.name, "{\"query\":\"crying cat\"}"),
                    baselineProviderUsage(1)
                ),
                chatCompletionFlow(
                    baselineJsonToolCall("send_1", ToolDefinition.SendSticker.name, "{\"sticker_id\":\"$BASELINE_STICKER_ID\"}"),
                    baselineProviderUsage(2)
                ),
                chatCompletionFlow(
                    "{\"type\":\"final_answer\",\"content\":\"Baseline draft\"}",
                    baselineProviderUsage(3)
                )
            )
        )
        val searchDecisionService = SearchDecisionService(
            SearchDecisionModelClient { _, _ ->
                decisionRequests += 1
                Result.success(
                    SearchDecisionModelResponse(
                        content = "{\"shouldSearch\":false,\"queries\":[],\"reason\":\"not needed\"}",
                        usage = decisionUsage
                    )
                )
            }
        )
        val states = createRepository(
            openAIAPI = openAIAPI,
            settingRepository = settingRepository(WebSearchMode.Auto, ToolCallingMode.Auto),
            toolLoopOrchestrator = baselineStickerToolLoop(executions, includeWebSearch = true),
            searchDecisionService = searchDecisionService,
            promptTraceStore = promptTraceStore
        ).completeChat(
            userMessages = listOf(MessageV2(content = "Send a sticker", platformType = null)),
            assistantMessages = emptyList(),
            platform = customPlatform(),
            memoryPrompt = BASELINE_MEMORY_PROMPT
        ).toList()

        val visibleUsage = states.filterIsInstance<ApiState.UsageUpdated>().single().usage
        println(
            "web-decision-baseline|decision=false|decision_requests=$decisionRequests|" +
                "answer_requests=${openAIAPI.chatCompletionRequests.size}|total_requests=${decisionRequests + openAIAPI.chatCompletionRequests.size}|" +
                "provider_usage=${decisionUsage.promptTokens}/${decisionUsage.completionTokens}/${decisionUsage.totalTokens}|" +
                "exposed_answer_usage=${visibleUsage.inputTokens}/${visibleUsage.outputTokens}/${visibleUsage.totalTokens}|" +
                "exposed_tool_usage=${visibleUsage.toolInputTokens}/${visibleUsage.toolOutputTokens}/${visibleUsage.toolTotalTokens}"
        )

        assertEquals(1, decisionRequests)
        assertEquals(3, openAIAPI.chatCompletionRequests.size)
        assertEquals(2, executions.single())
        assertEquals(1, states.filterIsInstance<ApiState.StickerAdded>().size)
        assertEquals(30, visibleUsage.inputTokens)
        assertEquals(3, visibleUsage.outputTokens)
        assertEquals(33, visibleUsage.totalTokens)
        assertEquals(71, visibleUsage.toolInputTokens)
        assertEquals(9, visibleUsage.toolOutputTokens)
        assertEquals(80, visibleUsage.toolTotalTokens)
        assertEquals(4, visibleUsage.details.size)
        assertTrue(visibleUsage.details.all { detail -> detail.isToolRelated })
        assertEquals(1, visibleUsage.details.count { detail -> detail.label == "\u641c\u7d22\u51b3\u7b56" })
        val decisionTrace = promptTraceStore.entries.value.single { trace ->
            trace.stage == PromptTraceStage.SEARCH_DECISION
        }
        assertTrue(decisionTrace.systemPrompt.contains("Send a sticker"))
    }

    @Test
    fun `sticker selection lowers reasoning only for the mechanical round`() = runBlocking {
        val userMessages = listOf(MessageV2(content = "Send a sticker", platformType = null))
        val settings = settingRepository(WebSearchMode.Off, ToolCallingMode.Auto)

        val responsesAPI = RecordingOpenAIAPI(
            responsesResponses = mutableListOf(
                responsesBaselineToolFlow(
                    "search",
                    "search_1",
                    ToolDefinition.SearchStickers.name,
                    "{\"query\":\"crying cat\"}",
                    baselineProviderUsage(1)
                ),
                responsesBaselineToolFlow(
                    "send",
                    "send_1",
                    ToolDefinition.SendSticker.name,
                    "{\"sticker_id\":\"$BASELINE_STICKER_ID\"}",
                    baselineProviderUsage(2)
                ),
                responseTextFlow("Final", baselineProviderUsage(3))
            )
        )
        createRepository(
            openAIAPI = responsesAPI,
            settingRepository = settings,
            toolLoopOrchestrator = baselineStickerToolLoop(intArrayOf(0))
        ).completeChat(
            userMessages,
            emptyList(),
            openAIPlatform(),
            reasoningMode = ReasoningMode.HIGH
        ).toList()
        assertEquals(
            listOf("high", "low", "high"),
            responsesAPI.responsesRequests.map { request -> request.reasoning?.effort }
        )

        val anthropicAPI = RecordingAnthropicAPI(
            responses = mutableListOf(
                anthropicBaselineToolFlow(
                    "search_1",
                    ToolDefinition.SearchStickers.name,
                    "{\"query\":\"crying cat\"}",
                    usageRound = 1
                ),
                anthropicBaselineToolFlow(
                    "send_1",
                    ToolDefinition.SendSticker.name,
                    "{\"sticker_id\":\"$BASELINE_STICKER_ID\"}",
                    usageRound = 2
                ),
                anthropicTextFlow("Final", 30, 0, 0, 3, includeProviderUsage = true)
            )
        )
        createRepository(
            anthropicAPI = anthropicAPI,
            settingRepository = settings,
            toolLoopOrchestrator = baselineStickerToolLoop(intArrayOf(0))
        ).completeChat(
            userMessages,
            emptyList(),
            anthropicPlatform().copy(model = "claude-3-7-sonnet"),
            reasoningMode = ReasoningMode.HIGH
        ).toList()
        assertEquals(
            listOf(16_000, 4_096, 16_000),
            anthropicAPI.requests.map { request -> request.thinking?.budgetTokens }
        )

        val googleAPI = RecordingGoogleAPI(
            responses = mutableListOf(
                googleBaselineToolFlow(
                    "search_1",
                    ToolDefinition.SearchStickers.name,
                    buildJsonObject { put("query", JsonPrimitive("crying cat")) },
                    baselineGoogleUsage(1)
                ),
                googleBaselineToolFlow(
                    "send_1",
                    ToolDefinition.SendSticker.name,
                    buildJsonObject { put("sticker_id", JsonPrimitive(BASELINE_STICKER_ID)) },
                    baselineGoogleUsage(2)
                ),
                googleTextFlow("Final", baselineGoogleUsage(3))
            )
        )
        createRepository(
            googleAPI = googleAPI,
            settingRepository = settings,
            toolLoopOrchestrator = baselineStickerToolLoop(intArrayOf(0))
        ).completeChat(
            userMessages,
            emptyList(),
            googlePlatform().copy(model = "gemini-2.5-pro"),
            reasoningMode = ReasoningMode.HIGH
        ).toList()
        assertEquals(
            listOf(8_192, 1_024, 8_192),
            googleAPI.requests.map { request -> request.generationConfig?.thinkingConfig?.thinkingBudget }
        )

        val groqAPI = FakeGroqAPI(
            responses = mutableListOf(
                groqCompletionFlow(
                    baselineJsonToolCall("search_1", ToolDefinition.SearchStickers.name, "{\"query\":\"crying cat\"}"),
                    baselineProviderUsage(1)
                ),
                groqCompletionFlow(
                    baselineJsonToolCall("send_1", ToolDefinition.SendSticker.name, "{\"sticker_id\":\"$BASELINE_STICKER_ID\"}"),
                    baselineProviderUsage(2)
                ),
                groqCompletionFlow("{\"type\":\"final_answer\",\"content\":\"Final\"}", baselineProviderUsage(3))
            )
        )
        createRepository(
            groqAPI = groqAPI,
            settingRepository = settings,
            toolLoopOrchestrator = baselineStickerToolLoop(intArrayOf(0))
        ).completeChat(
            userMessages,
            emptyList(),
            groqPlatform(reasoning = true, model = "openai/gpt-oss-20b"),
            reasoningMode = ReasoningMode.HIGH
        ).toList()
        assertEquals(listOf("high", "low", "high"), groqAPI.requests.map { request -> request.reasoningEffort })

        val unsupportedAPI = RecordingOpenAIAPI(
            chatCompletionResponses = mutableListOf(
                chatToolCallFlow("search_1", ToolDefinition.SearchStickers.name, "{\"query\":\"crying cat\"}"),
                chatToolCallFlow("send_1", ToolDefinition.SendSticker.name, "{\"sticker_id\":\"$BASELINE_STICKER_ID\"}"),
                chatCompletionFlow("Final")
            )
        )
        createRepository(
            openAIAPI = unsupportedAPI,
            settingRepository = settings,
            toolLoopOrchestrator = baselineStickerToolLoop(intArrayOf(0))
        ).completeChat(
            userMessages,
            emptyList(),
            openRouterPlatform().copy(model = "ordinary-openrouter-model"),
            reasoningMode = ReasoningMode.HIGH
        ).toList()
        assertTrue(unsupportedAPI.chatCompletionRequests.all { request -> request.reasoningEffort == null })
    }

    @Test
    fun `json tool rounds do not enqueue retired context compaction`() = runBlocking {
        var compactionChecks = 0
        var enqueuedWork = 0
        val executions = intArrayOf(0)
        val settings = settingRepository(
            webSearchMode = WebSearchMode.Off,
            toolCallingMode = ToolCallingMode.Auto,
            memoryEnabled = true
        )
        val jobDao: MemoryMaintenanceJobDao = proxy()
        val memoryScheduler = MemoryTurnBatchScheduler(
            turnBatchDao = recordingMemoryTurnBatchDao { compactionChecks += 1 },
            maintenanceJobDao = jobDao,
            maintenanceScheduler = MemoryMaintenanceScheduler(jobDao),
            workEnqueuer = object : MemoryMaintenanceWorkEnqueuer {
                override fun enqueueWork(family: String, delaySeconds: Long) { enqueuedWork += 1 }
            },
            settingRepository = settings
        )
        val openAIAPI = RecordingOpenAIAPI(
            chatCompletionResponses = mutableListOf(
                chatCompletionFlow(
                    baselineJsonToolCall("search_1", ToolDefinition.SearchStickers.name, "{\"query\":\"crying cat\"}")
                ),
                chatCompletionFlow(
                    baselineJsonToolCall("send_1", ToolDefinition.SendSticker.name, "{\"sticker_id\":\"$BASELINE_STICKER_ID\"}")
                ),
                chatCompletionFlow("{\"type\":\"final_answer\",\"content\":\"Final\"}")
            )
        )
        val userMessages = (1..8).map { index ->
            MessageV2(
                id = index,
                chatId = 91,
                content = if (index == 8) "Send a sticker" else "history user $index",
                platformType = null
            )
        }
        val assistantMessages = (1..8).map { index ->
            if (index == 8) {
                emptyList()
            } else {
                listOf(
                    MessageV2(
                        id = 100 + index,
                        chatId = 91,
                        content = "history assistant $index",
                        platformType = customPlatform().uid
                    )
                )
            }
        }

        val states = createRepository(
            openAIAPI = openAIAPI,
            settingRepository = settings,
            toolLoopOrchestrator = baselineStickerToolLoop(executions),
            memoryTurnBatchScheduler = memoryScheduler
        ).completeChat(
            userMessages = userMessages,
            assistantMessages = assistantMessages,
            platform = customPlatform()
        ).toList()

        assertEquals(3, openAIAPI.chatCompletionRequests.size)
        assertEquals(0, compactionChecks)
        assertEquals(0, enqueuedWork)
        assertEquals(2, executions.single())
        assertEquals(1, states.filterIsInstance<ApiState.StickerAdded>().size)
        assertTrue(states.none { it is ApiState.Error })
        openAIAPI.chatCompletionRequests.forEach { request ->
            val payload = request.messages.toString()
            assertFalse(payload.contains("history user 1"))
            assertFalse(payload.contains("较早对话摘要"))
            assertTrue(payload.contains("history user 7"))
            assertTrue(payload.contains("history assistant 7"))
            assertTrue(payload.contains("Send a sticker"))
        }
    }

    @Test
    fun `openrouter sticker search candidates inject send sticker continuation`() = runBlocking {
        val openAIAPI = RecordingOpenAIAPI(
            chatCompletionResponses = mutableListOf(
                chatToolCallFlow(
                    callId = "sticker_search_1",
                    name = ToolDefinition.SearchStickers.name,
                    arguments = """{"query":"crying cat"}"""
                ),
                chatCompletionFlow("Final sticker answer")
            )
        )
        val repository = createRepository(
            openAIAPI = openAIAPI,
            settingRepository = settingRepository(
                webSearchMode = WebSearchMode.Off,
                toolCallingMode = ToolCallingMode.Auto
            ),
            toolLoopOrchestrator = ToolLoopOrchestrator(
                ToolExecutor(
                    ToolRegistry(
                        listOf(
                            noOpToolProvider(
                                definition = ToolDefinition.SearchStickers,
                                content = "sticker_id=builtin.reactions.crying_cat",
                                metadata = mapOf("candidate_count" to "1")
                            ),
                            noOpToolProvider(ToolDefinition.SendSticker)
                        )
                    )
                )
            )
        )

        repository.completeChat(
            userMessages = listOf(MessageV2(content = "Send a sticker", platformType = null)),
            assistantMessages = emptyList(),
            platform = openRouterPlatform()
        ).toList()

        assertEquals(2, openAIAPI.chatCompletionRequests.size)
        assertEquals(
            listOf(ToolDefinition.SendSticker.name),
            openAIAPI.chatCompletionRequests[1].tools.orEmpty().map { tool -> tool.function.name }
        )
        val continuationPrompt = openAIAPI.chatCompletionRequests[1]
            .messages
            .filter { message -> message.role == OpenAIRole.SYSTEM }
            .flatMap { message -> message.content }
            .filterIsInstance<OpenAITextContent>()
            .joinToString("\n") { content -> content.text }
        assertTrue(continuationPrompt.contains("立即调用 send_sticker"))
        assertTrue(continuationPrompt.contains("你自身反应"))
    }

    @Test
    fun `anthropic sticker search candidates inject send sticker continuation`() = runBlocking {
        val anthropicAPI = RecordingAnthropicAPI(
            responses = mutableListOf(
                flowOf(
                    ContentStartResponseChunk(
                        index = 0,
                        contentBlock = ContentBlock(
                            type = ContentBlockType.TOOL_USE,
                            id = "sticker_search_1",
                            name = ToolDefinition.SearchStickers.name,
                            input = buildJsonObject {}
                        )
                    ),
                    ContentDeltaResponseChunk(
                        index = 0,
                        delta = ContentBlock(
                            type = ContentBlockType.INPUT_JSON_DELTA,
                            partialJson = """{"query":"crying cat"}"""
                        )
                    )
                ),
                flowOf(
                    ContentDeltaResponseChunk(
                        index = 0,
                        delta = ContentBlock(
                            type = ContentBlockType.DELTA,
                            text = "Final sticker answer"
                        )
                    )
                )
            )
        )
        val repository = createRepository(
            anthropicAPI = anthropicAPI,
            settingRepository = settingRepository(
                webSearchMode = WebSearchMode.Off,
                toolCallingMode = ToolCallingMode.Auto
            ),
            toolLoopOrchestrator = ToolLoopOrchestrator(
                ToolExecutor(
                    ToolRegistry(
                        listOf(
                            noOpToolProvider(
                                definition = ToolDefinition.SearchStickers,
                                content = "sticker_id=builtin.reactions.crying_cat",
                                metadata = mapOf("candidate_count" to "1")
                            ),
                            noOpToolProvider(ToolDefinition.SendSticker)
                        )
                    )
                )
            )
        )

        repository.completeChat(
            userMessages = listOf(MessageV2(content = "Send a sticker", platformType = null)),
            assistantMessages = emptyList(),
            platform = anthropicPlatform()
        ).toList()

        assertEquals(2, anthropicAPI.requests.size)
        assertEquals(
            listOf(ToolDefinition.SendSticker.name),
            anthropicAPI.requests[1].tools.orEmpty().map { tool -> tool.name }
        )
        val continuationPrompt = anthropicAPI.requests[1].systemPrompt.orEmpty()
        assertTrue(continuationPrompt.contains("立即调用 send_sticker"))
        assertTrue(continuationPrompt.contains("你自身反应"))
    }

    @Test
    fun `google sticker search candidates inject send sticker continuation`() = runBlocking {
        val googleAPI = RecordingGoogleAPI(
            responses = mutableListOf(
                flowOf(
                    GenerateContentResponse(
                        candidates = listOf(
                            Candidate(
                                content = Content(
                                    role = GoogleRole.MODEL,
                                    parts = listOf(
                                        Part.functionCall(
                                            id = "sticker_search_1",
                                            name = ToolDefinition.SearchStickers.name,
                                            args = buildJsonObject {
                                                put("query", JsonPrimitive("crying cat"))
                                            }
                                        )
                                    )
                                )
                            )
                        )
                    )
                ),
                flowOf(
                    GenerateContentResponse(
                        candidates = listOf(
                            Candidate(
                                content = Content(
                                    role = GoogleRole.MODEL,
                                    parts = listOf(Part.text("Final sticker answer"))
                                )
                            )
                        )
                    )
                )
            )
        )
        val repository = createRepository(
            googleAPI = googleAPI,
            settingRepository = settingRepository(
                webSearchMode = WebSearchMode.Off,
                toolCallingMode = ToolCallingMode.Auto
            ),
            toolLoopOrchestrator = ToolLoopOrchestrator(
                ToolExecutor(
                    ToolRegistry(
                        listOf(
                            noOpToolProvider(
                                definition = ToolDefinition.SearchStickers,
                                content = "sticker_id=builtin.reactions.crying_cat",
                                metadata = mapOf("candidate_count" to "1")
                            ),
                            noOpToolProvider(ToolDefinition.SendSticker)
                        )
                    )
                )
            )
        )

        repository.completeChat(
            userMessages = listOf(MessageV2(content = "Send a sticker", platformType = null)),
            assistantMessages = emptyList(),
            platform = googlePlatform()
        ).toList()

        assertEquals(2, googleAPI.requests.size)
        assertEquals(
            listOf(ToolDefinition.SendSticker.name),
            googleAPI.requests[1].tools.orEmpty().flatMap { tool -> tool.functionDeclarations }.map { function -> function.name }
        )
        val continuationPrompt = googleAPI.requests[1]
            .systemInstruction
            ?.parts
            .orEmpty()
            .mapNotNull { part -> part.text }
            .joinToString("\n")
        assertTrue(continuationPrompt.contains("立即调用 send_sticker"))
        assertTrue(continuationPrompt.contains("你自身反应"))
    }

    @Test
    fun `openai native tool loop with zero rounds falls back without a tool request`() = runBlocking {
        val openAIAPI = RecordingOpenAIAPI(
            responsesResponses = mutableListOf(
                flowOf(
                    OutputTextDeltaEvent(
                        itemId = "msg_1",
                        outputIndex = 0,
                        contentIndex = 0,
                        delta = "Normal answer"
                    )
                )
            )
        )
        val webSearchRepository = RecordingWebSearchRepository()
        val toolLoopOrchestrator = ToolLoopOrchestrator(
            toolExecutor = ToolExecutor(
                BuiltInTools(
                    webSearchRepository = webSearchRepository,
                    webPageExtractor = WebPageExtractor()
                ).registry()
            ),
            config = ToolLoopConfig(maxToolRounds = 0)
        )
        val repository = createRepository(
            openAIAPI = openAIAPI,
            settingRepository = settingRepository(
                webSearchMode = WebSearchMode.Off,
                toolCallingMode = ToolCallingMode.Auto
            ),
            webSearchRepository = webSearchRepository,
            toolLoopOrchestrator = toolLoopOrchestrator
        )

        val states = repository.completeChat(
            userMessages = listOf(MessageV2(content = "Hello", platformType = null)),
            assistantMessages = emptyList(),
            platform = openAIPlatform()
        ).toList()

        assertTrue(states.contains(ApiState.Success("Normal answer")))
        assertEquals(1, openAIAPI.streamResponsesCalls)
        assertTrue(openAIAPI.responsesRequests.single().tools.orEmpty().isEmpty())
    }

    @Test
    fun `openai native tool rounds retain sources from earlier rounds`() = runBlocking {
        val openAIAPI = RecordingOpenAIAPI(
            responsesResponses = mutableListOf(
                flowOf(
                    FunctionCallArgumentsDoneEvent(
                        itemId = "fc_1",
                        outputIndex = 0,
                        callId = "call_1",
                        name = "current_datetime",
                        arguments = "{}"
                    )
                ),
                flowOf(
                    FunctionCallArgumentsDoneEvent(
                        itemId = "fc_2",
                        outputIndex = 0,
                        callId = "call_2",
                        name = "device_location",
                        arguments = "{}"
                    )
                ),
                flowOf(
                    OutputTextDeltaEvent(
                        itemId = "msg_1",
                        outputIndex = 0,
                        contentIndex = 0,
                        delta = "Final answer with two sources"
                    )
                )
            )
        )
        val toolLoopOrchestrator = ToolLoopOrchestrator(
            ToolExecutor(
                ToolRegistry(
                    listOf(
                        sourceProvider(
                            definition = ToolDefinition.CurrentDateTime,
                            url = "https://example.com/first",
                            discovery = ToolDiscoveryMetadata(exposure = ToolExposure.Resident)
                        ),
                        sourceProvider(
                            definition = ToolDefinition.DeviceLocation,
                            url = "https://example.com/second",
                            discovery = ToolDiscoveryMetadata(exposure = ToolExposure.Resident)
                        )
                    )
                )
            )
        )
        val repository = createRepository(
            openAIAPI = openAIAPI,
            settingRepository = settingRepository(
                webSearchMode = WebSearchMode.Off,
                toolCallingMode = ToolCallingMode.Auto,
                enabledOptInToolNames = setOf(ToolDefinition.DeviceLocation.name)
            ),
            toolLoopOrchestrator = toolLoopOrchestrator
        )

        val states = repository.completeChat(
            userMessages = listOf(MessageV2(content = "Use both tools", platformType = null)),
            assistantMessages = emptyList(),
            platform = openAIPlatform()
        ).toList()

        val sourceUpdates = states.filterIsInstance<ApiState.SourcesUpdated>()
        assertEquals(2, sourceUpdates.size)
        assertEquals(listOf("https://example.com/first"), sourceUpdates[0].sources.map { source -> source.url })
        assertEquals(
            listOf("https://example.com/first", "https://example.com/second"),
            sourceUpdates[1].sources.map { source -> source.url }
        )
    }

    @Test
    fun `auto search decision executes web search before final provider request`() = runBlocking {
        val openAIAPI = RecordingOpenAIAPI(
            chatCompletionResponses = mutableListOf(
                chatCompletionFlow("Final answer with source")
            )
        )
        val webSearchRepository = RecordingWebSearchRepository(
            Result.success(listOf(webSearchResult()))
        )
        val searchDecisionService = SearchDecisionService(
            SearchDecisionModelClient { _, prompt ->
                assertTrue(prompt.contains("latest Kotlin release"))
                assertTrue(prompt.contains("运行时上下文"))
                assertTrue(prompt.contains("当前本地日期"))
                Result.success(
                    SearchDecisionModelResponse(
                        """{"shouldSearch":true,"queries":["latest Kotlin release"],"reason":"latest requested"}"""
                    )
                )
            }
        )
        val repository = createRepository(
            openAIAPI = openAIAPI,
            settingRepository = settingRepository(
                webSearchMode = WebSearchMode.Auto,
                toolCallingMode = ToolCallingMode.Auto
            ),
            webSearchRepository = webSearchRepository,
            searchDecisionService = searchDecisionService
        )

        val states = repository.completeChat(
            userMessages = listOf(MessageV2(content = "Search the latest Kotlin release", platformType = null)),
            assistantMessages = emptyList(),
            platform = customPlatform()
        ).toList()

        assertEquals(ApiState.Loading, states.first())
        assertTrue(states.contains(ApiState.ToolStarted("web_search", "latest Kotlin release")))
        assertTrue(states.contains(ApiState.ToolFinished("web_search", "latest Kotlin release")))
        assertTrue(states.contains(ApiState.Success("Final answer with source")))
        assertEquals(ApiState.Done, states.last())
        assertEquals(listOf("latest Kotlin release"), webSearchRepository.queries)
        assertEquals(1, openAIAPI.streamChatCompletionCalls)
        assertTrue(openAIAPI.chatCompletionRequests.single().systemText().contains("已有针对用户最新请求的工具结果"))
        assertTrue(openAIAPI.chatCompletionRequests.single().systemText().contains("https://example.com/source"))
    }

    @Test
    fun `an enabled location tool stands the search decision shortcut down`() = runBlocking {
        val openAIAPI = RecordingOpenAIAPI(
            responsesResponses = mutableListOf(
                flowOf(
                    FunctionCallArgumentsDoneEvent(
                        itemId = "fc_1",
                        outputIndex = 0,
                        callId = "call_1",
                        name = "device_location",
                        arguments = "{}"
                    )
                ),
                flowOf(
                    OutputTextDeltaEvent(
                        itemId = "msg_1",
                        outputIndex = 0,
                        contentIndex = 0,
                        delta = "Nearby answer"
                    )
                )
            )
        )
        val webSearchRepository = RecordingWebSearchRepository(
            Result.success(listOf(webSearchResult()))
        )
        var searchDecisionCalls = 0
        val searchDecisionService = SearchDecisionService(
            SearchDecisionModelClient { _, _ ->
                searchDecisionCalls += 1
                Result.success(
                    SearchDecisionModelResponse(
                        """{"shouldSearch":true,"queries":["附近好吃的店"],"reason":"nearby request"}"""
                    )
                )
            }
        )
        val repository = createRepository(
            openAIAPI = openAIAPI,
            settingRepository = settingRepository(
                webSearchMode = WebSearchMode.Auto,
                toolCallingMode = ToolCallingMode.Auto,
                enabledOptInToolNames = setOf(ToolDefinition.DeviceLocation.name)
            ),
            webSearchRepository = webSearchRepository,
            searchDecisionService = searchDecisionService
        )

        val states = repository.completeChat(
            userMessages = listOf(MessageV2(content = "附近有什么好吃的", platformType = null)),
            assistantMessages = emptyList(),
            platform = openAIPlatform()
        ).toList()

        // The shortcut used to decide this turn on its own: it would have searched for a place the model had
        // never looked up and returned a final-answer prompt, so the location tool never got a turn. Standing
        // it down is the whole fix for "开了位置工具也照样联网搜索".
        assertEquals(0, searchDecisionCalls)
        assertTrue(webSearchRepository.queries.isEmpty())
        assertTrue(states.contains(ApiState.Success("Nearby answer")))
        val advertised = openAIAPI.responsesRequests[0].tools.orEmpty().map { tool -> tool.name }
        assertTrue("location tool must be visible on the turn it is needed", advertised.contains(ToolDefinition.DeviceLocation.name))
        assertTrue("standing the shortcut down must not hide web_search", advertised.contains(ToolDefinition.WebSearch.name))
    }

    @Test
    fun `auto search decision and final answer aggregate once across all execution paths`() = runBlocking {
        searchDecisionUsageScenarios().forEach { scenario ->
            val usage = scenario.collectSingleUsage()

            assertEquals("${scenario.name} visible input", 20, usage.inputTokens)
            assertEquals("${scenario.name} visible output", 7, usage.outputTokens)
            assertEquals("${scenario.name} visible total", 27, usage.totalTokens)
            assertEquals("${scenario.name} aggregate input", 30, usage.toolInputTokens)
            assertEquals("${scenario.name} aggregate output", 12, usage.toolOutputTokens)
            assertEquals("${scenario.name} aggregate total", 42, usage.toolTotalTokens)
            assertEquals("${scenario.name} must not duplicate final usage", 42, usage.details.sumOf { it.totalTokens })
            assertTrue("${scenario.name} details should be tool related", usage.details.all { it.isToolRelated })
            assertFalse("${scenario.name} should prefer exact provider usage", usage.isEstimated)
        }
    }

    @Test
    fun `malformed nonempty fallback tool envelopes retain full loop usage`() = runBlocking {
        listOf(
            "malformed" to """{"type":"tool_calls","tool_calls":[{""",
            "missing discriminator" to """{"tool_calls":[{"name":"web_search"}]}"""
        ).forEach { (name, envelope) ->
            val openAIAPI = RecordingOpenAIAPI(
                chatCompletionResponses = mutableListOf(
                    chatCompletionFlow(envelope, ProviderUsage(promptTokens = 10, completionTokens = 5, totalTokens = 15)),
                    chatCompletionFlow("Final answer", ProviderUsage(promptTokens = 20, completionTokens = 7, totalTokens = 27))
                )
            )
            val repository = createRepository(
                openAIAPI = openAIAPI,
                settingRepository = settingRepository(
                    webSearchMode = WebSearchMode.Off,
                    toolCallingMode = ToolCallingMode.Auto
                )
            )

            val usage = UsageScenario(name, repository, customPlatform()).collectSingleUsage()

            assertEquals("$name visible answer", 27, usage.totalTokens)
            assertEquals("$name full loop", 42, usage.toolTotalTokens)
            assertEquals("$name no duplicate rounds", 42, usage.details.sumOf { it.totalTokens })
            assertTrue("$name tool classification", usage.details.all { it.isToolRelated })
        }
    }

    @Test
    fun `empty fallback tool envelope remains ordinary`() = runBlocking {
        val openAIAPI = RecordingOpenAIAPI(
            chatCompletionResponses = mutableListOf(
                chatCompletionFlow(
                    """{"type":"tool_calls","tool_calls":[]}""",
                    ProviderUsage(promptTokens = 10, completionTokens = 5, totalTokens = 15)
                ),
                chatCompletionFlow(
                    "Final answer",
                    ProviderUsage(promptTokens = 20, completionTokens = 7, totalTokens = 27)
                )
            )
        )
        val repository = createRepository(
            openAIAPI = openAIAPI,
            settingRepository = settingRepository(
                webSearchMode = WebSearchMode.Off,
                toolCallingMode = ToolCallingMode.Auto
            )
        )

        val usage = UsageScenario("empty fallback envelope", repository, customPlatform()).collectSingleUsage()

        assertEquals(27, usage.totalTokens)
        assertEquals(0, usage.toolTotalTokens)
        assertEquals(27, usage.details.sumOf { detail -> detail.totalTokens })
        assertTrue(usage.details.none { detail -> detail.isToolRelated })
    }

    @Test
    fun `oversized native tool calls retain aggregated usage across providers`() = runBlocking {
        val config = ToolLoopConfig(maxToolArgumentChars = 4)
        val settings = settingRepository(
            webSearchMode = WebSearchMode.Off,
            toolCallingMode = ToolCallingMode.Auto
        )

        fun repository(
            openAIAPI: OpenAIAPI = RecordingOpenAIAPI(),
            anthropicAPI: AnthropicAPI = RecordingAnthropicAPI(),
            googleAPI: GoogleAPI = RecordingGoogleAPI()
        ): ChatRepositoryImpl {
            val searchRepository = RecordingWebSearchRepository()
            return createRepository(
                openAIAPI = openAIAPI,
                anthropicAPI = anthropicAPI,
                googleAPI = googleAPI,
                settingRepository = settings,
                webSearchRepository = searchRepository,
                toolLoopOrchestrator = toolLoopOrchestrator(searchRepository, config)
            )
        }

        val openAIResponsesAPI = RecordingOpenAIAPI(
            responsesResponses = mutableListOf(
                flowOf(
                    FunctionCallArgumentsDoneEvent(
                        itemId = "function_1",
                        outputIndex = 0,
                        callId = "call_1",
                        name = ToolDefinition.CurrentDateTime.name,
                        arguments = "12345"
                    )
                )
            )
        )
        val openRouterAPI = RecordingOpenAIAPI(
            chatCompletionResponses = mutableListOf(
                chatToolCallFlow("call_1", ToolDefinition.CurrentDateTime.name, "12345")
            )
        )
        val anthropicAPI = RecordingAnthropicAPI(
            responses = mutableListOf(
                flowOf(
                    ContentStartResponseChunk(
                        index = 0,
                        contentBlock = ContentBlock(
                            type = ContentBlockType.TOOL_USE,
                            id = "toolu_1",
                            name = ToolDefinition.CurrentDateTime.name,
                            input = buildJsonObject { put("value", JsonPrimitive("12345")) }
                        )
                    )
                )
            )
        )
        val googleAPI = RecordingGoogleAPI(
            responses = mutableListOf(
                flowOf(
                    GenerateContentResponse(
                        candidates = listOf(
                            Candidate(
                                content = Content(
                                    role = GoogleRole.MODEL,
                                    parts = listOf(
                                        Part.functionCall(
                                            id = "function_1",
                                            name = ToolDefinition.CurrentDateTime.name,
                                            args = buildJsonObject { put("value", JsonPrimitive("12345")) }
                                        )
                                    )
                                )
                            )
                        ),
                        usageMetadata = UsageMetadata(
                            promptTokenCount = 10,
                            candidatesTokenCount = 2,
                            totalTokenCount = 12
                        )
                    )
                )
            )
        )
        val scenarios = listOf(
            UsageScenario("OpenAI Responses", repository(openAIAPI = openAIResponsesAPI), openAIPlatform()),
            UsageScenario("OpenRouter Chat Completions", repository(openAIAPI = openRouterAPI), openRouterPlatform()),
            UsageScenario("Anthropic native", repository(anthropicAPI = anthropicAPI), anthropicPlatform()),
            UsageScenario("Google native", repository(googleAPI = googleAPI), googlePlatform())
        )

        scenarios.forEach { scenario ->
            val states = scenario.repository.completeChat(
                userMessages = listOf(MessageV2(content = "What time is it?", platformType = null)),
                assistantMessages = emptyList(),
                platform = scenario.platform
            ).toList()
            val usage = states.filterIsInstance<ApiState.UsageUpdated>().single().usage

            assertTrue(
                "${scenario.name} should expose the tool limit error",
                states.filterIsInstance<ApiState.Error>().any { it.message == "tool_arguments_too_large" }
            )
            assertTrue("${scenario.name} should retain usage", usage.toolTotalTokens > 0)
            assertEquals("${scenario.name} has no visible answer", 0, usage.totalTokens)
            assertEquals(
                "${scenario.name} should not duplicate usage",
                usage.toolTotalTokens,
                usage.details.sumOf { it.totalTokens }
            )
            assertTrue("${scenario.name} details should be tool related", usage.details.all { it.isToolRelated })
        }
    }

    @Test
    fun `native transport failures retain prior and failed round usage without duplication`() = runBlocking {
        val settings = settingRepository(
            webSearchMode = WebSearchMode.Off,
            toolCallingMode = ToolCallingMode.Auto
        )
        val firstUsage = ProviderUsage(promptTokens = 10, completionTokens = 5, totalTokens = 15)
        val scenarios = listOf(
            UsageScenario(
                name = "OpenAI Responses",
                repository = createRepository(
                    openAIAPI = RecordingOpenAIAPI(
                        responsesResponses = mutableListOf(
                            responseToolCallFlow(firstUsage)
                        ).apply { repeat(6) { add(flow { throw IOException("native transport failure") }) } }
                    ),
                    settingRepository = settings
                ),
                platform = openAIPlatform()
            ),
            UsageScenario(
                name = "OpenRouter Chat Completions",
                repository = createRepository(
                    openAIAPI = RecordingOpenAIAPI(
                        chatCompletionResponses = mutableListOf(
                            chatToolCallFlow("call_1", ToolDefinition.CurrentDateTime.name, "{}", firstUsage)
                        ).apply { repeat(6) { add(flow { throw IOException("native transport failure") }) } }
                    ),
                    settingRepository = settings
                ),
                platform = openRouterPlatform()
            ),
            UsageScenario(
                name = "Anthropic native",
                repository = createRepository(
                    anthropicAPI = RecordingAnthropicAPI(
                        responses = mutableListOf(
                            anthropicToolCallFlow(
                                inputTokens = 8,
                                cacheCreationInputTokens = 2,
                                cacheReadInputTokens = 1,
                                outputTokens = 5,
                                includeProviderUsage = true
                            )
                        ).apply { repeat(6) { add(flow { throw IOException("native transport failure") }) } }
                    ),
                    settingRepository = settings
                ),
                platform = anthropicPlatform()
            ),
            UsageScenario(
                name = "Google native",
                repository = createRepository(
                    googleAPI = RecordingGoogleAPI(
                        responses = mutableListOf(
                            googleToolCallFlow(
                                UsageMetadata(
                                    promptTokenCount = 10,
                                    candidatesTokenCount = 2,
                                    totalTokenCount = 12
                                )
                            )
                        ).apply { repeat(6) { add(flow { throw IOException("native transport failure") }) } }
                    ),
                    settingRepository = settings
                ),
                platform = googlePlatform()
            )
        )

        scenarios.forEach { scenario ->
            val states = scenario.repository.completeChat(
                userMessages = listOf(MessageV2(content = "What time is it?", platformType = null)),
                assistantMessages = emptyList(),
                platform = scenario.platform
            ).toList()
            val usage = states.filterIsInstance<ApiState.UsageUpdated>().single().usage

            assertTrue(
                "${scenario.name} should surface the transport error",
                states.filterIsInstance<ApiState.Error>().any { state -> state.message == "native transport failure" }
            )
            assertEquals("${scenario.name} has no visible final answer", 0, usage.totalTokens)
            assertEquals("${scenario.name} should retain exactly two rounds", 2, usage.details.size)
            assertFalse("${scenario.name} first round should stay exact", usage.details.first().isEstimated)
            assertTrue("${scenario.name} failed round should be estimated", usage.details.last().isEstimated)
            assertEquals(
                "${scenario.name} must not duplicate a round",
                usage.toolTotalTokens,
                usage.details.sumOf { detail -> detail.totalTokens }
            )
            assertTrue(
                "${scenario.name} should include the failed request cost",
                usage.toolTotalTokens > usage.details.first().totalTokens
            )
        }
    }

    @Test
    fun `fallback transport exhaustion does not start another model request`() = runBlocking {
        val api = RecordingOpenAIAPI(
            chatCompletionResponses = MutableList(6) {
                flow { throw IOException("disconnected") }
            }
        )
        val repository = createRepository(
            openAIAPI = api,
            settingRepository = settingRepository(
                webSearchMode = WebSearchMode.Off,
                toolCallingMode = ToolCallingMode.Auto
            )
        )
        val states = repository.completeChat(
            userMessages = listOf(MessageV2(content = "What time is it?", platformType = null)),
            assistantMessages = emptyList(),
            platform = customPlatform()
        ).toList()
        assertEquals(6, api.streamChatCompletionCalls)
        assertTrue(states.filterIsInstance<ApiState.Error>().any { it.message == "disconnected" })
    }

    @Test
    fun `native reconnect replays only failed round after completed tool execution`() = runBlocking {
        val api = RecordingOpenAIAPI(
            responsesResponses = mutableListOf(
                responseToolCallFlow(ProviderUsage(promptTokens = 10, completionTokens = 5, totalTokens = 15)),
                flow { throw IOException("disconnected") },
                responseTextFlow("Recovered", ProviderUsage(promptTokens = 20, completionTokens = 5, totalTokens = 25))
            )
        )
        val repository = createRepository(
            openAIAPI = api,
            settingRepository = settingRepository(
                webSearchMode = WebSearchMode.Off,
                toolCallingMode = ToolCallingMode.Auto
            )
        )
        val states = repository.completeChat(
            userMessages = listOf(MessageV2(chatId = 73, content = "What time is it?", platformType = null)),
            assistantMessages = emptyList(),
            platform = openAIPlatform()
        ).toList()
        assertEquals(3, api.streamResponsesCalls)
        assertEquals(1, api.endpoints.map { it.sessionId }.toSet().size)
        assertTrue(api.endpoints.all { it.sessionId != null })
        assertEquals(api.responsesRequests[1], api.responsesRequests[2])
        assertEquals(1, states.filterIsInstance<ApiState.ToolFinished>().size)
        assertEquals("Recovered", states.filterIsInstance<ApiState.Success>().joinToString("") { it.textChunk })
        assertTrue(states.none { it is ApiState.Error })
    }

    @Test
    fun `native transport cancellation remains cooperative`() {
        val repository = createRepository(
            openAIAPI = RecordingOpenAIAPI(
                responsesResponses = mutableListOf(
                    flow<ResponsesStreamEvent> { throw CancellationException("cancel native round") }
                )
            ),
            settingRepository = settingRepository(
                webSearchMode = WebSearchMode.Off,
                toolCallingMode = ToolCallingMode.Auto
            )
        )

        assertThrows(CancellationException::class.java) {
            runBlocking {
                repository.completeChat(
                    userMessages = listOf(MessageV2(content = "Hello", platformType = null)),
                    assistantMessages = emptyList(),
                    platform = openAIPlatform()
                ).toList()
            }
        }
    }

    @Test
    fun `fallback final failure estimates the missing round inside the tool aggregate`() = runBlocking {
        val firstUsage = ProviderUsage(promptTokens = 10, completionTokens = 5, totalTokens = 15)
        val secondUsage = ProviderUsage(promptTokens = 20, completionTokens = 7, totalTokens = 27)
        val openAIAPI = RecordingOpenAIAPI(
            chatCompletionResponses = mutableListOf(
                chatCompletionFlow(toolCallProtocol(), firstUsage),
                chatCompletionFlow(directAnswerProtocol(), secondUsage),
                flowOf(ChatCompletionChunk(error = ErrorDetail(message = "final provider failure")))
            )
        )
        val repository = createRepository(
            openAIAPI = openAIAPI,
            settingRepository = settingRepository(
                webSearchMode = WebSearchMode.Off,
                toolCallingMode = ToolCallingMode.Auto
            )
        )

        val states = repository.completeChat(
            userMessages = listOf(MessageV2(content = "What time is it?", platformType = null)),
            assistantMessages = emptyList(),
            platform = customPlatform()
        ).toList()
        val usage = states.filterIsInstance<ApiState.UsageUpdated>().single().usage

        assertTrue(states.contains(ApiState.Error("final provider failure")))
        assertEquals(0, usage.totalTokens)
        assertEquals(3, usage.details.size)
        assertTrue(usage.details.last().isEstimated)
        assertTrue(usage.details.all { detail -> detail.isToolRelated })
        assertEquals(usage.toolTotalTokens, usage.details.sumOf { detail -> detail.totalTokens })
        assertTrue(usage.toolTotalTokens > firstUsage.totalTokens!! + secondUsage.totalTokens!!)
    }

    @Test
    fun `responses streams reasoning text separately from the answer`() = runBlocking {
        val reasoning = NetworkClient.openAIJson.decodeFromString<ResponsesStreamEvent>(
            """{"type":"response.reasoning_text.delta","sequence_number":5,"item_id":"rs_1","output_index":0,"content_index":0,"delta":"Plan"}"""
        )
        val openAIAPI = RecordingOpenAIAPI(
            responsesResponses = mutableListOf(
                flowOf(
                    reasoning,
                    OutputTextDeltaEvent(itemId = "msg_1", outputIndex = 1, contentIndex = 0, delta = "Answer")
                )
            )
        )
        val repository = createRepository(openAIAPI = openAIAPI)

        val states = repository.completeChat(
            userMessages = listOf(MessageV2(content = "Hi", platformType = null)),
            assistantMessages = emptyList(),
            platform = openAIPlatform().copy(
                apiUrl = "https://example.com",
                model = "deepseek-v4.1-flash"
            )
        ).toList()

        assertEquals(
            listOf(ApiState.Loading, ApiState.Thinking("Plan"), ApiState.Success("Answer"), ApiState.Done),
            states.withoutUsageUpdates()
        )
    }

    @Test
    fun `auto web search uses openai responses native tools for openai platform`() = runBlocking {
        val openAIAPI = RecordingOpenAIAPI(
            responsesResponses = mutableListOf(
                flowOf(
                    ReasoningTextDeltaEvent(
                        itemId = "rs_1",
                        outputIndex = 0,
                        contentIndex = 0,
                        delta = "Need current sources."
                    ),
                    FunctionCallArgumentsDoneEvent(
                        itemId = "fc_1",
                        outputIndex = 0,
                        callId = "call_1",
                        name = "web_search",
                        arguments = """{"query":"current Android target SDK"}"""
                    )
                ),
                flowOf(
                    ReasoningSummaryTextDeltaEvent(
                        itemId = "rs_2",
                        outputIndex = 0,
                        summaryIndex = 0,
                        delta = "Checked sources."
                    ),
                    OutputTextDeltaEvent(
                        itemId = "msg_1",
                        outputIndex = 0,
                        contentIndex = 0,
                        delta = "Final searched answer"
                    )
                )
            )
        )
        val webSearchRepository = RecordingWebSearchRepository(
            Result.success(listOf(webSearchResult()))
        )
        val repository = createRepository(
            openAIAPI = openAIAPI,
            settingRepository = settingRepository(
                webSearchMode = WebSearchMode.Auto,
                toolCallingMode = ToolCallingMode.Auto
            ),
            webSearchRepository = webSearchRepository
        )

        val states = repository.completeChat(
            userMessages = listOf(MessageV2(content = "What is the current Android target SDK?", platformType = null)),
            assistantMessages = emptyList(),
            platform = openAIPlatform()
        ).toList()

        assertEquals(
            listOf(
                ApiState.Loading,
                ApiState.Thinking("Need current sources."),
                ApiState.ToolStarted("web_search", "current Android target SDK"),
                ApiState.ToolFinished("web_search", "current Android target SDK"),
                ApiState.SourcesUpdated(
                    listOf(
                        MessageSourceMetadata(
                            title = "Example Source",
                            url = "https://example.com/source",
                            snippet = "Example search snippet",
                            sourceToolName = "web_search"
                        )
                    )
                ),
                ApiState.Thinking("Checked sources."),
                ApiState.Success("Final searched answer"),
                ApiState.Done
            ),
            states.withoutUsageUpdates()
        )
        assertEquals(listOf("current Android target SDK"), webSearchRepository.queries)
        assertEquals(0, openAIAPI.streamChatCompletionCalls)
        assertEquals(2, openAIAPI.streamResponsesCalls)
        assertEquals(ResponseToolChoice.Auto, openAIAPI.responsesRequests[0].toolChoice)
        assertTrue(openAIAPI.responsesRequests[0].tools.orEmpty().any { tool -> tool.name == "web_search" })
        assertTrue(openAIAPI.responsesRequests[1].input.any { item -> item is ResponseFunctionCallInputItem && item.callId == "call_1" })
        assertTrue(openAIAPI.responsesRequests[1].input.any { item -> item is ResponseFunctionCallOutputItem && item.callId == "call_1" })
    }

    @Test
    fun `auto web search uses openrouter native chat completion tools`() = runBlocking {
        val openAIAPI = RecordingOpenAIAPI(
            chatCompletionResponses = mutableListOf(
                chatToolCallFlow(
                    callId = "call_1",
                    name = "web_search",
                    arguments = """{"query":"current Android target SDK"}"""
                ),
                chatCompletionFlow("<thinking>Checked native sources</thinking>Final searched answer")
            )
        )
        val webSearchRepository = RecordingWebSearchRepository(
            Result.success(listOf(webSearchResult()))
        )
        val repository = createRepository(
            openAIAPI = openAIAPI,
            settingRepository = settingRepository(
                webSearchMode = WebSearchMode.Auto,
                toolCallingMode = ToolCallingMode.Auto
            ),
            webSearchRepository = webSearchRepository
        )

        val states = repository.completeChat(
            userMessages = listOf(MessageV2(content = "What is the current Android target SDK?", platformType = null)),
            assistantMessages = emptyList(),
            platform = openRouterPlatform()
        ).toList()

        assertEquals(
            listOf(
                ApiState.Loading,
                ApiState.ToolStarted("web_search", "current Android target SDK"),
                ApiState.ToolFinished("web_search", "current Android target SDK"),
                ApiState.SourcesUpdated(
                    listOf(
                        MessageSourceMetadata(
                            title = "Example Source",
                            url = "https://example.com/source",
                            snippet = "Example search snippet",
                            sourceToolName = "web_search"
                        )
                    )
                ),
                ApiState.Thinking("Checked native sources"),
                ApiState.Success("Final searched answer"),
                ApiState.Done
            ),
            states.withoutUsageUpdates()
        )
        assertEquals(listOf("current Android target SDK"), webSearchRepository.queries)
        assertEquals(2, openAIAPI.streamChatCompletionCalls)
        assertEquals(ChatCompletionToolChoice.Auto, openAIAPI.chatCompletionRequests[0].toolChoice)
        assertTrue(openAIAPI.chatCompletionRequests[0].tools.orEmpty().any { tool -> tool.function.name == "web_search" })
        assertFalse(openAIAPI.chatCompletionRequests[0].systemText().contains("Enabled tool signatures:"))
        assertEquals(ChatCompletionToolChoice.Auto, openAIAPI.chatCompletionRequests[1].toolChoice)
        assertTrue(
            openAIAPI.chatCompletionRequests[1].messages.any { message ->
                message.role == OpenAIRole.ASSISTANT &&
                    message.toolCalls.orEmpty().any { call -> call.id == "call_1" && call.function.name == "web_search" }
            }
        )
        assertTrue(
            openAIAPI.chatCompletionRequests[1].messages.any { message ->
                message.role == OpenAIRole.TOOL &&
                    message.toolCallId == "call_1" &&
                    message.contentText.orEmpty().contains("Example Source")
            }
        )
    }

    @Test
    fun `auto web search uses anthropic native tools`() = runBlocking {
        val anthropicAPI = RecordingAnthropicAPI(
            responses = mutableListOf(
                flowOf(
                    ContentStartResponseChunk(
                        index = 0,
                        contentBlock = ContentBlock(
                            type = ContentBlockType.TOOL_USE,
                            id = "toolu_1",
                            name = "web_search",
                            input = buildJsonObject {}
                        )
                    ),
                    ContentDeltaResponseChunk(
                        index = 0,
                        delta = ContentBlock(
                            type = ContentBlockType.INPUT_JSON_DELTA,
                            partialJson = """{"query":"current Android target SDK"}"""
                        )
                    )
                ),
                flowOf(
                    ContentDeltaResponseChunk(
                        index = 0,
                        delta = ContentBlock(
                            type = ContentBlockType.DELTA,
                            text = "Final searched answer"
                        )
                    )
                )
            )
        )
        val webSearchRepository = RecordingWebSearchRepository(
            Result.success(listOf(webSearchResult()))
        )
        val repository = createRepository(
            anthropicAPI = anthropicAPI,
            settingRepository = settingRepository(
                webSearchMode = WebSearchMode.Auto,
                toolCallingMode = ToolCallingMode.Auto
            ),
            webSearchRepository = webSearchRepository
        )

        val states = repository.completeChat(
            userMessages = listOf(MessageV2(content = "What is the current Android target SDK?", platformType = null)),
            assistantMessages = emptyList(),
            platform = anthropicPlatform()
        ).toList()

        assertEquals(
            listOf(
                ApiState.Loading,
                ApiState.ToolStarted("web_search", "current Android target SDK"),
                ApiState.ToolFinished("web_search", "current Android target SDK"),
                ApiState.SourcesUpdated(
                    listOf(
                        MessageSourceMetadata(
                            title = "Example Source",
                            url = "https://example.com/source",
                            snippet = "Example search snippet",
                            sourceToolName = "web_search"
                        )
                    )
                ),
                ApiState.Success("Final searched answer"),
                ApiState.Done
            ),
            states.withoutUsageUpdates()
        )
        assertEquals(listOf("current Android target SDK"), webSearchRepository.queries)
        assertEquals(2, anthropicAPI.streamCalls)
        assertEquals(AnthropicToolChoice.Auto, anthropicAPI.requests[0].toolChoice)
        assertTrue(anthropicAPI.requests[0].tools.orEmpty().any { tool -> tool.name == "web_search" })
        assertFalse(anthropicAPI.requests[0].systemPrompt.orEmpty().contains("Enabled tool signatures:"))
        assertEquals(AnthropicToolChoice.Auto, anthropicAPI.requests[1].toolChoice)
        assertTrue(
            anthropicAPI.requests[1].messages.any { message ->
                message.role.name == "ASSISTANT" &&
                    message.content.filterIsInstance<ToolUseContent>().any { call -> call.id == "toolu_1" && call.name == "web_search" }
            }
        )
        assertTrue(
            anthropicAPI.requests[1].messages.any { message ->
                message.role.name == "USER" &&
                    message.content.filterIsInstance<ToolResultContent>().any { result ->
                        result.toolUseId == "toolu_1" &&
                            result.content.toString().contains("Example Source")
                    }
            }
        )
    }

    @Test
    fun `auto web search uses google native function calling`() = runBlocking {
        val googleAPI = RecordingGoogleAPI(
            responses = mutableListOf(
                flowOf(
                    GenerateContentResponse(
                        candidates = listOf(
                            Candidate(
                                content = Content(
                                    role = GoogleRole.MODEL,
                                    parts = listOf(
                                        Part.functionCall(
                                            id = "func_1",
                                            name = "web_search",
                                            args = buildJsonObject {
                                                put("query", JsonPrimitive("current Android target SDK"))
                                            }
                                        )
                                    )
                                )
                            )
                        )
                    )
                ),
                flowOf(
                    GenerateContentResponse(
                        candidates = listOf(
                            Candidate(
                                content = Content(
                                    role = GoogleRole.MODEL,
                                    parts = listOf(Part.text("Final searched answer"))
                                )
                            )
                        )
                    )
                )
            )
        )
        val webSearchRepository = RecordingWebSearchRepository(
            Result.success(listOf(webSearchResult()))
        )
        val repository = createRepository(
            googleAPI = googleAPI,
            settingRepository = settingRepository(
                webSearchMode = WebSearchMode.Auto,
                toolCallingMode = ToolCallingMode.Auto
            ),
            webSearchRepository = webSearchRepository
        )

        val states = repository.completeChat(
            userMessages = listOf(MessageV2(content = "What is the current Android target SDK?", platformType = null)),
            assistantMessages = emptyList(),
            platform = googlePlatform()
        ).toList()

        assertEquals(
            listOf(
                ApiState.Loading,
                ApiState.ToolStarted("web_search", "current Android target SDK"),
                ApiState.ToolFinished("web_search", "current Android target SDK"),
                ApiState.SourcesUpdated(
                    listOf(
                        MessageSourceMetadata(
                            title = "Example Source",
                            url = "https://example.com/source",
                            snippet = "Example search snippet",
                            sourceToolName = "web_search"
                        )
                    )
                ),
                ApiState.Success("Final searched answer"),
                ApiState.Done
            ),
            states.withoutUsageUpdates()
        )
        assertEquals(listOf("current Android target SDK"), webSearchRepository.queries)
        assertEquals(2, googleAPI.streamCalls)
        assertEquals(GoogleToolConfig.Auto, googleAPI.requests[0].toolConfig)
        assertTrue(googleAPI.requests[0].tools.orEmpty().flatMap { tool -> tool.functionDeclarations }.any { declaration -> declaration.name == "web_search" })
        assertFalse(googleAPI.requests[0].systemInstruction?.parts.orEmpty().any { part -> part.text.orEmpty().contains("Enabled tool signatures:") })
        assertEquals(GoogleToolConfig.Auto, googleAPI.requests[1].toolConfig)
        assertTrue(
            googleAPI.requests[1].contents.any { content ->
                content.role == GoogleRole.MODEL &&
                    content.parts.any { part -> part.functionCall?.id == "func_1" && part.functionCall.name == "web_search" }
            }
        )
        assertTrue(
            googleAPI.requests[1].contents.any { content ->
                content.role == GoogleRole.USER &&
                    content.parts.any { part ->
                        part.functionResponse?.id == "func_1" &&
                            part.functionResponse.response.toString().contains("Example Source")
                    }
            }
        )
    }

    @Test
    fun `auto tool loop parse failure falls back to normal chat completion`() = runBlocking {
        val openAIAPI = RecordingOpenAIAPI(
            chatCompletionResponses = mutableListOf(
                chatCompletionFlow("not json"),
                chatCompletionFlow("Normal answer")
            )
        )
        val webSearchRepository = RecordingWebSearchRepository(
            Result.success(listOf(webSearchResult()))
        )
        val repository = createRepository(
            openAIAPI = openAIAPI,
            settingRepository = settingRepository(
                webSearchMode = WebSearchMode.Auto,
                toolCallingMode = ToolCallingMode.Auto
            ),
            webSearchRepository = webSearchRepository
        )

        val states = repository.completeChat(
            userMessages = listOf(MessageV2(content = "What happened today?", platformType = null)),
            assistantMessages = emptyList(),
            platform = customPlatform()
        ).toList()

        assertEquals(
            listOf(
                ApiState.Loading,
                ApiState.Success("Normal answer"),
                ApiState.Done
            ),
            states.withoutUsageUpdates()
        )
        assertTrue(webSearchRepository.queries.isEmpty())
        assertEquals(2, openAIAPI.streamChatCompletionCalls)
    }

    @Test
    fun `tool argument limit failure does not retry without tools`() = runBlocking {
        val openAIAPI = RecordingOpenAIAPI(
            chatCompletionResponses = mutableListOf(
                chatCompletionFlow(
                    """{"type":"tool_calls","tool_calls":[{"name":"web_search","arguments":{"query":"oversized"}}]}"""
                )
            )
        )
        val webSearchRepository = RecordingWebSearchRepository()
        val repository = createRepository(
            openAIAPI = openAIAPI,
            settingRepository = settingRepository(
                webSearchMode = WebSearchMode.Auto,
                toolCallingMode = ToolCallingMode.Auto
            ),
            webSearchRepository = webSearchRepository,
            toolLoopOrchestrator = toolLoopOrchestrator(
                webSearchRepository,
                ToolLoopConfig(maxToolArgumentChars = 8)
            )
        )

        val states = repository.completeChat(
            userMessages = listOf(MessageV2(content = "What happened today?", platformType = null)),
            assistantMessages = emptyList(),
            platform = customPlatform()
        ).toList()

        assertEquals(
            listOf(
                ApiState.Loading,
                ApiState.Error("tool_arguments_too_large"),
                ApiState.Done
            ),
            states.withoutUsageUpdates()
        )
        assertEquals(1, openAIAPI.streamChatCompletionCalls)
        assertTrue(webSearchRepository.queries.isEmpty())
    }

    @Test
    fun `auto tool failure emits progress and still completes final answer`() = runBlocking {
        val openAIAPI = RecordingOpenAIAPI(
            chatCompletionResponses = mutableListOf(
                chatCompletionFlow(
                    """{"type":"tool_calls","tool_calls":[{"id":"call_1","name":"web_search","arguments":{"query":"current news"}}]}"""
                ),
                chatCompletionFlow("""{"type":"final_answer","content":"Draft after failed tool"}"""),
                chatCompletionFlow("Final answer despite tool failure")
            )
        )
        val webSearchRepository = RecordingWebSearchRepository(
            Result.failure(IllegalStateException("search unavailable"))
        )
        val repository = createRepository(
            openAIAPI = openAIAPI,
            settingRepository = settingRepository(
                webSearchMode = WebSearchMode.Auto,
                toolCallingMode = ToolCallingMode.Auto
            ),
            webSearchRepository = webSearchRepository
        )

        val states = repository.completeChat(
            userMessages = listOf(MessageV2(content = "What happened today?", platformType = null)),
            assistantMessages = emptyList(),
            platform = customPlatform()
        ).toList()

        assertEquals(ApiState.Loading, states.first())
        assertTrue(states.contains(ApiState.ToolStarted("web_search", "current news")))
        assertTrue(
            states.any { state ->
                state is ApiState.ToolFailed &&
                    state.toolName == "web_search" &&
                    state.message.contains("web_search_failed")
            }
        )
        assertTrue(states.contains(ApiState.Success("Final answer despite tool failure")))
        assertEquals(ApiState.Done, states.last())
    }

    @Test
    fun `tools available direct answers remain ordinary across provider paths`() = runBlocking {
        directUsageScenarios(includeProviderUsage = true).forEach { scenario ->
            val usage = scenario.collectSingleUsage()

            assertEquals(
                "${scenario.name} input",
                if (scenario.name == "Anthropic native") 8 else 11,
                usage.inputTokens
            )
            assertEquals("${scenario.name} output", 7, usage.outputTokens)
            assertEquals(
                "${scenario.name} total",
                if (scenario.name == "Anthropic native") 15 else 18,
                usage.totalTokens
            )
            assertEquals("${scenario.name} tool input", 0, usage.toolInputTokens)
            assertEquals("${scenario.name} tool output", 0, usage.toolOutputTokens)
            assertEquals("${scenario.name} tool total", 0, usage.toolTotalTokens)
            assertFalse("${scenario.name} should use provider usage", usage.isEstimated)
            assertTrue("${scenario.name} details should remain ordinary", usage.details.all { detail -> !detail.isToolRelated })
        }
    }

    @Test
    fun `actual tool calls aggregate each provider round exactly once`() = runBlocking {
        toolUsageScenarios().forEach { scenario ->
            val usage = scenario.usageScenario.collectSingleUsage()

            assertEquals(
                "${scenario.usageScenario.name} answer input",
                if (scenario.usageScenario.name == "Anthropic native") 14 else scenario.answerInputTokens,
                usage.inputTokens
            )
            assertEquals("${scenario.usageScenario.name} answer output", scenario.answerOutputTokens, usage.outputTokens)
            assertEquals("${scenario.usageScenario.name} answer total", scenario.answerTotalTokens, usage.totalTokens)
            assertEquals("${scenario.usageScenario.name} tool input", scenario.toolInputTokens, usage.toolInputTokens)
            assertEquals("${scenario.usageScenario.name} tool output", scenario.toolOutputTokens, usage.toolOutputTokens)
            assertEquals("${scenario.usageScenario.name} tool total", scenario.toolTotalTokens, usage.toolTotalTokens)
            assertFalse("${scenario.usageScenario.name} should use provider usage", usage.isEstimated)
            assertTrue("${scenario.usageScenario.name} should classify the full loop", usage.details.all { detail -> detail.isToolRelated })
            assertEquals(
                "${scenario.usageScenario.name} detail totals must not duplicate rounds",
                scenario.toolTotalTokens,
                usage.details.sumOf { detail -> detail.totalTokens }
            )
        }
    }

    @Test
    fun `missing usage stays estimated and ordinary for direct answers across provider paths`() = runBlocking {
        directUsageScenarios(includeProviderUsage = false).forEach { scenario ->
            val usage = scenario.collectSingleUsage()

            assertTrue("${scenario.name} should estimate missing usage", usage.isEstimated)
            assertTrue("${scenario.name} should estimate input", usage.inputTokens > 0)
            assertTrue("${scenario.name} should estimate output", usage.outputTokens > 0)
            assertEquals("${scenario.name} tool input", 0, usage.toolInputTokens)
            assertEquals("${scenario.name} tool output", 0, usage.toolOutputTokens)
            assertEquals("${scenario.name} tool total", 0, usage.toolTotalTokens)
            assertTrue("${scenario.name} estimated detail should remain ordinary", usage.details.all { detail -> !detail.isToolRelated })
        }
    }

    @Test
    fun `missing usage estimates the complete loop only after an actual tool call`() = runBlocking {
        toolUsageScenarios(includeProviderUsage = false).forEach { scenario ->
            val usage = scenario.usageScenario.collectSingleUsage()

            assertTrue("${scenario.usageScenario.name} should estimate missing loop usage", usage.isEstimated)
            assertTrue("${scenario.usageScenario.name} should retain visible answer usage", usage.totalTokens > 0)
            assertTrue("${scenario.usageScenario.name} should aggregate the tool loop", usage.toolTotalTokens >= usage.totalTokens)
            assertEquals(
                "${scenario.usageScenario.name} estimated rounds must not duplicate",
                usage.toolTotalTokens,
                usage.details.sumOf { detail -> detail.totalTokens }
            )
            assertTrue("${scenario.usageScenario.name} estimated details should be tool related", usage.details.all { detail -> detail.isToolRelated })
        }
    }

    @Test
    fun `tool calling off emits ordinary provider usage`() = runBlocking {
        val openAIAPI = RecordingOpenAIAPI(
            chatCompletionResponses = mutableListOf(
                chatCompletionFlow(
                    content = "Normal answer",
                    usage = ProviderUsage(promptTokens = 11, completionTokens = 7, totalTokens = 18)
                )
            )
        )
        val repository = createRepository(
            openAIAPI = openAIAPI,
            settingRepository = settingRepository(
                webSearchMode = WebSearchMode.Off,
                toolCallingMode = ToolCallingMode.Off
            )
        )

        val states = repository.completeChat(
            userMessages = listOf(MessageV2(content = "Hello", platformType = null)),
            assistantMessages = emptyList(),
            platform = customPlatform()
        ).toList()
        val usage = states.filterIsInstance<ApiState.UsageUpdated>().single().usage

        assertEquals(18, usage.totalTokens)
        assertEquals(0, usage.toolTotalTokens)
        assertTrue(usage.details.all { detail -> !detail.isToolRelated })
        assertFalse(openAIAPI.chatCompletionRequests.single().systemText().contains("Enabled tool signatures:"))
    }

    @Test
    fun `mergeSystemPrompt keeps base prompt and memory prompt`() {
        val merged = mergeSystemPrompt(
            basePrompt = "Base system prompt.",
            memoryPrompt = "Relevant long-term user memories:\n- Memory"
        )

        assertEquals(
            "Base system prompt.\n\nRelevant long-term user memories:\n- Memory",
            merged
        )
        assertEquals("Base", mergeSystemPrompt("Base", null))
        assertEquals("Memory", mergeSystemPrompt(null, "Memory"))
        assertNull(mergeSystemPrompt(" ", " "))
    }

    @Test
    fun `prompt section merge preserves memory search tool and context summary sections`() {
        val merged = mergePromptSections(
            "System instructions",
            "Local memory context",
            "Web search evidence",
            "Tool protocol",
            "Context summary"
        )

        assertEquals(
            "System instructions\n\nLocal memory context\n\nWeb search evidence\n\nTool protocol\n\nContext summary",
            merged
        )
    }

    @Test
    fun `prompt section merge keeps selected Skill after system prompt and before memory`() {
        val envelope = "\u0000chatwithchat-text-skill-v1\u0000Skill instructions" +
            "\u0000chatwithchat-memory-v1\u0000Local memory context"

        assertEquals(
            "System instructions\n\nSkill instructions\n\nLocal memory context\n\nContext summary",
            mergePromptSections("System instructions", envelope, "Context summary")
        )
        assertEquals(
            "System instructions\n\nLocal memory context\n\nContext summary",
            mergePromptSections("System instructions", "Local memory context", "Context summary")
        )
    }

    @Test
    fun m35DirectEntryNeverSendsLegacyMemoryAcrossProviderFamilies() = runBlocking {
        val marker = "LEGACY_M35_NOT_ALLOWED"
        providerMemoryGuardScenarios().forEach { scenario ->
            scenario.repository.completeChat(
                userMessages = listOf(MessageV2(content = "normal current input", platformType = null)),
                assistantMessages = emptyList(),
                platform = scenario.platform,
                memoryPrompt = "Relevant legacy memories: $marker"
            ).toList()
            assertEquals(scenario.name, 1, scenario.requestCount())
            assertFalse(scenario.name, scenario.systemPrompt().contains(marker))
        }
    }

    @Test
    fun m35RetainsRecentRawContextButNeverSynthesizesOmittedHistory() = runBlocking {
        val platform = openRouterPlatform(systemPrompt = "keep platform instructions")
        val api = RecordingOpenAIAPI()
        val repository = createRepository(openAIAPI = api)
        val users = (1..48).map { index ->
            MessageV2(chatId = 1, id = index, platformType = null, content =
                when (index) {
                    1 -> "M35_OLD_FIRST_OMITTED"
                    47 -> "M35_RECENT_USER"
                    48 -> "M35_CURRENT_USER"
                    else -> "ordinary previous turn $index"
                })
        }
        val assistants = (1..48).map { index ->
            if (index == 48) emptyList() else listOf(
                MessageV2(chatId = 1, id = 100 + index, platformType = platform.uid,
                    content = if (index == 47) "M35_RECENT_ASSISTANT" else "ordinary answer $index")
            )
        }

        repeat(2) { // Initial and repeated/retry-shaped ordinary repository request.
            repository.completeChat(users, assistants, platform, memoryPrompt = "M35_LEGACY_RECALL").toList()
        }
        assertEquals(2, api.chatCompletionRequests.size)
        api.chatCompletionRequests.forEach { request ->
            val modelInput = request.messages.toString()
            assertTrue(modelInput.contains("M35_RECENT_USER"))
            assertTrue(modelInput.contains("M35_RECENT_ASSISTANT"))
            assertTrue(modelInput.contains("M35_CURRENT_USER"))
            assertFalse(modelInput.contains("M35_OLD_FIRST_OMITTED"))
            assertFalse(modelInput.contains("M35_LEGACY_RECALL"))
            assertTrue(request.systemText().contains("keep platform instructions"))
        }
    }

    @Test
    fun `retired unsafe memory metadata never enters normal provider requests`() {
        val unsafePrompts = listOf(
            "Relevant user memories:\n<!-- memory:type=profile\n- The user prefers concise answers.",
            "Relevant user memories:\nentryId: mem_internal_42\n- The user prefers concise answers.",
            "Relevant user memories:\nsourcePath: memory/2026-07-29.md\n- The user prefers concise answers.",
            "Relevant user memories:\ntype: communication_style, sensitivity: private, source: user_confirmed\n- The user prefers concise answers.",
            "Relevant user memories:\ncanonicalKey: identity.preferred_address, scope: general\n- Call the user Alex.",
            "Relevant user memories:\ncreatedAt: 1, updatedAt: 2, observed: 3\n- Call the user Alex.",
            "Relevant user memories:\nvalidity: current, recallState: core, status: active\n- Call the user Alex.",
            "Relevant user memories:\ndiagnostics: chat_projection_parse_failed, mode: lexical_fallback\n- Call the user Alex.",
            "Relevant user memories:\njobId: job_42, checkpointId: checkpoint_7\n- Call the user Alex.",
            "Relevant user memories:\nmemoryIds: [opaque_1], hitCount: 1, coreCount: 1\n- Call the user Alex.",
            "Relevant user memories:\nmaintenanceHash: abcdef123456, phase: model_call\n- Call the user Alex.",
            "Relevant user memories:\nembeddingContentHash: ${"a".repeat(64)}\n- The user prefers concise answers."
        )

        unsafePrompts.forEach { memoryPrompt ->
            // New clients per unsafe input: each API DTO must be an ordinary successful request.
            providerMemoryGuardScenarios().forEach { scenario ->
                val states = runBlocking {
                    scenario.repository.completeChat(
                        userMessages = listOf(MessageV2(content = "Hello", platformType = null)),
                        assistantMessages = emptyList(),
                        platform = scenario.platform,
                        memoryPrompt = memoryPrompt
                    ).toList()
                }
                assertEquals(scenario.name, 1, scenario.requestCount())
                assertTrue(scenario.name, states.none { it is ApiState.Error })
                val body = scenario.requestBody()
                assertTrue(scenario.name, body.contains("Hello"))
                memoryPrompt.lineSequence().filter { it.isNotBlank() }.forEach { marker ->
                    assertFalse("RETIRED memory marker in ${scenario.name}: $marker", body.contains(marker))
                }
                listOf("mem_internal_42", "memory/2026-07-29.md", "identity.preferred_address",
                    "chat_projection_parse_failed", "lexical_fallback", "job_42", "checkpoint_7",
                    "opaque_1", "abcdef123456", "a".repeat(64)).forEach { marker ->
                    assertFalse("RETIRED memory value in ${scenario.name}: $marker", body.contains(marker))
                }
            }
        }
    }

    @Test
    fun `retired natural language memory is absent from every provider DTO`() = runBlocking {
        val memoryPrompt =
            "Relevant user memories:\n" +
                "- The user prefers concise answers.\n" +
                "- The user discusses IDs, file paths, hash functions, and SHA-256 in natural language.\n" +
                "- The source: a user interview, stated naturally rather than as an internal provenance label."

        providerMemoryGuardScenarios().forEach { scenario ->
            scenario.repository.completeChat(
                userMessages = listOf(MessageV2(content = "Hello", platformType = null)),
                assistantMessages = emptyList(),
                platform = scenario.platform,
                memoryPrompt = memoryPrompt
            ).toList()

            assertEquals("${scenario.name} did not reach the network API", 1, scenario.requestCount())
            val body = scenario.requestBody()
            assertTrue(scenario.name, body.contains("Hello"))
            memoryPrompt.lineSequence().filter { it.isNotBlank() }.forEach { marker ->
                assertFalse(scenario.name + " injected retired recall: $marker", body.contains(marker))
            }
        }
    }

    @Test
    fun `openai responses final request preserves supported prompt sections without retired memory`() = runBlocking {
        val harness = providerPromptHarness()
        val platform = openAIPlatform(systemPrompt = PROVIDER_BASE_SYSTEM_MARKER)

        harness.execute(platform)

        harness.assertTracedProviderPrompt(
            provider = "OpenAI Responses",
            prompt = harness.openAIAPI.responsesRequests.single().instructions.orEmpty()
        )
    }

    @Test
    fun `prompt trace captures exact final instructions without retired memory`() = runBlocking {
        val harness = providerPromptHarness()
        val platform = openAIPlatform(systemPrompt = PROVIDER_BASE_SYSTEM_MARKER)

        harness.execute(platform)

        val sentPrompt = harness.openAIAPI.responsesRequests.single().instructions.orEmpty()
        val trace = harness.promptTraceStore.entries.value.single { entry ->
            entry.stage == PromptTraceStage.ANSWER_WITH_EXTRA_INSTRUCTIONS
        }
        assertEquals(sentPrompt, trace.systemPrompt)
        harness.assertTracedProviderPrompt(provider = "Prompt trace", prompt = trace.systemPrompt)
        assertEquals(PromptTraceStage.ANSWER_WITH_EXTRA_INSTRUCTIONS, trace.stage)
        assertEquals(PROVIDER_CHAT_ID, trace.chatId)
        assertEquals(12, trace.turnNumber)
        assertEquals(12, trace.userMessageId)
        assertEquals(platform.uid, trace.platformUid)
        assertEquals(platform.model, trace.model)
        val decisionTrace = harness.promptTraceStore.entries.value.single { entry ->
            entry.stage == PromptTraceStage.SEARCH_DECISION
        }
        assertTrue(decisionTrace.systemPrompt.contains("Find current provider prompt assembly evidence"))
    }

    @Test
    fun `baseline searchChatsV2 fixed fixture preserves title message union and ordering`() = runBlocking {
        val titleChat = ChatRoomV2(
            id = 1,
            title = "Release notes",
            enabledPlatform = emptyList(),
            updatedAt = 10
        )
        val messageChat = ChatRoomV2(
            id = 2,
            title = "Migration work",
            enabledPlatform = emptyList(),
            updatedAt = 20
        )
        val chatRoomDao = fixedDao<ChatRoomV2Dao> { methodName ->
            when (methodName) {
                "searchChatRoomsByTitle" -> listOf(titleChat)
                "getChatRooms" -> listOf(titleChat, messageChat)
                else -> null
            }
        }
        val messageDao = fixedDao<MessageV2Dao> { methodName ->
            when (methodName) {
                "searchMessagesByContent" -> listOf(messageChat.id)
                else -> null
            }
        }

        val repository = createRepository(
            chatRoomV2Dao = chatRoomDao,
            messageV2Dao = messageDao
        )

        assertEquals(listOf(messageChat.id, titleChat.id), repository.searchChatsV2("release").map { it.id })
        assertEquals(
            listOf(titleChat.id, messageChat.id),
            repository.searchChatsV2("").map { it.id }
        )
    }

    @Test
    fun `openrouter chat final request preserves supported prompt sections without retired memory`() = runBlocking {
        val harness = providerPromptHarness()
        val platform = openRouterPlatform(systemPrompt = PROVIDER_BASE_SYSTEM_MARKER)

        harness.execute(platform)

        harness.assertTracedProviderPrompt(
            provider = "OpenRouter chat completions",
            prompt = harness.openAIAPI.chatCompletionRequests.single().systemText()
        )
    }

    @Test
    fun `ollama chat final request preserves supported prompt sections without retired memory`() = runBlocking {
        val harness = providerPromptHarness()
        val platform = ollamaPlatform(systemPrompt = PROVIDER_BASE_SYSTEM_MARKER)

        harness.execute(platform)

        harness.assertTracedProviderPrompt(
            provider = "Ollama chat completions",
            prompt = harness.openAIAPI.chatCompletionRequests.single().systemText()
        )
    }

    @Test
    fun `groq final request preserves supported prompt sections without retired memory`() = runBlocking {
        val harness = providerPromptHarness()
        val platform = groqPlatform(reasoning = false, model = "llama-3.3-70b-versatile")
            .copy(systemPrompt = PROVIDER_BASE_SYSTEM_MARKER)

        harness.execute(platform)

        assertEquals(1, harness.groqAPI.streamCalls)
        harness.assertTracedProviderPrompt(
            provider = "Groq",
            prompt = checkNotNull(harness.groqAPI.lastRequest).messages.systemText()
        )
    }

    @Test
    fun `anthropic final request preserves supported prompt sections without retired memory`() = runBlocking {
        val harness = providerPromptHarness()
        val platform = anthropicPlatform(systemPrompt = PROVIDER_BASE_SYSTEM_MARKER)

        harness.execute(platform)

        harness.assertTracedProviderPrompt(
            provider = "Anthropic",
            prompt = harness.anthropicAPI.requests.single().systemPrompt.orEmpty()
        )
    }

    @Test
    fun `google final request preserves supported prompt sections without retired memory`() = runBlocking {
        val harness = providerPromptHarness()
        val platform = googlePlatform(systemPrompt = PROVIDER_BASE_SYSTEM_MARKER)

        harness.execute(platform)

        val prompt = harness.googleAPI.requests.single().systemInstruction
            ?.parts
            .orEmpty()
            .joinToString(separator = "\n") { part -> part.text.orEmpty() }
        harness.assertTracedProviderPrompt(provider = "Google", prompt = prompt)
    }

    private fun directUsageScenarios(includeProviderUsage: Boolean): List<UsageScenario> {
        val providerUsage = ProviderUsage(
            promptTokens = 11,
            completionTokens = 7,
            totalTokens = 18
        ).takeIf { includeProviderUsage }
        val openAIResponsesAPI = RecordingOpenAIAPI(
            responsesResponses = mutableListOf(responseTextFlow("Direct answer", providerUsage))
        )
        val openRouterAPI = RecordingOpenAIAPI(
            chatCompletionResponses = mutableListOf(chatCompletionFlow("Direct answer", providerUsage))
        )
        val anthropicAPI = RecordingAnthropicAPI(
            responses = mutableListOf(
                anthropicTextFlow(
                    content = "Direct answer",
                    inputTokens = 8,
                    cacheCreationInputTokens = 2,
                    cacheReadInputTokens = 1,
                    outputTokens = 7,
                    includeProviderUsage = includeProviderUsage
                )
            )
        )
        val googleAPI = RecordingGoogleAPI(
            responses = mutableListOf(
                googleTextFlow(
                    content = "Direct answer",
                    usage = UsageMetadata(
                        promptTokenCount = 11,
                        candidatesTokenCount = 5,
                        thoughtsTokenCount = 2,
                        totalTokenCount = 18
                    ).takeIf { includeProviderUsage }
                )
            )
        )
        val groqAPI = FakeGroqAPI(
            responses = mutableListOf(groqCompletionFlow(directAnswerProtocol(), providerUsage))
        )
        val customAPI = RecordingOpenAIAPI(
            chatCompletionResponses = mutableListOf(chatCompletionFlow(directAnswerProtocol(), providerUsage))
        )
        val ollamaAPI = RecordingOpenAIAPI(
            chatCompletionResponses = mutableListOf(chatCompletionFlow(directAnswerProtocol(), providerUsage))
        )
        val settings = settingRepository(
            webSearchMode = WebSearchMode.Off,
            toolCallingMode = ToolCallingMode.Auto
        )

        return listOf(
            UsageScenario("OpenAI Responses", createRepository(openAIAPI = openAIResponsesAPI, settingRepository = settings), openAIPlatform()),
            UsageScenario("OpenRouter Chat Completions", createRepository(openAIAPI = openRouterAPI, settingRepository = settings), openRouterPlatform()),
            UsageScenario("Anthropic native", createRepository(anthropicAPI = anthropicAPI, settingRepository = settings), anthropicPlatform()),
            UsageScenario("Google native", createRepository(googleAPI = googleAPI, settingRepository = settings), googlePlatform()),
            UsageScenario("Groq fallback", createRepository(groqAPI = groqAPI, settingRepository = settings), groqPlatform(reasoning = false, model = "llama-3.3-70b-versatile")),
            UsageScenario("Custom fallback", createRepository(openAIAPI = customAPI, settingRepository = settings), customPlatform()),
            UsageScenario("Ollama fallback", createRepository(openAIAPI = ollamaAPI, settingRepository = settings), ollamaPlatform())
        )
    }

    private fun searchDecisionUsageScenarios(): List<UsageScenario> {
        val decisionUsage = ProviderUsage(promptTokens = 10, completionTokens = 5, totalTokens = 15)
        val finalUsage = ProviderUsage(promptTokens = 20, completionTokens = 7, totalTokens = 27)
        val searchDecisionService = SearchDecisionService(
            SearchDecisionModelClient { _, _ ->
                Result.success(
                    SearchDecisionModelResponse(
                        content = """{"shouldSearch":true,"queries":["current facts"],"reason":"current"}""",
                        usage = decisionUsage
                    )
                )
            }
        )
        val settings = settingRepository(
            webSearchMode = WebSearchMode.Auto,
            toolCallingMode = ToolCallingMode.Auto
        )

        fun repository(
            openAIAPI: OpenAIAPI = RecordingOpenAIAPI(),
            anthropicAPI: AnthropicAPI = RecordingAnthropicAPI(),
            googleAPI: GoogleAPI = RecordingGoogleAPI()
        ): ChatRepositoryImpl {
            val searchRepository = RecordingWebSearchRepository(Result.success(listOf(webSearchResult())))
            return createRepository(
                openAIAPI = openAIAPI,
                anthropicAPI = anthropicAPI,
                googleAPI = googleAPI,
                settingRepository = settings,
                webSearchRepository = searchRepository,
                searchDecisionService = searchDecisionService
            )
        }

        val openAIResponsesAPI = RecordingOpenAIAPI(
            responsesResponses = mutableListOf(responseTextFlow("Final answer", finalUsage))
        )
        val openRouterAPI = RecordingOpenAIAPI(
            chatCompletionResponses = mutableListOf(chatCompletionFlow("Final answer", finalUsage))
        )
        val anthropicAPI = RecordingAnthropicAPI(
            responses = mutableListOf(
                anthropicTextFlow(
                    content = "Final answer",
                    inputTokens = 20,
                    cacheCreationInputTokens = 0,
                    cacheReadInputTokens = 0,
                    outputTokens = 7,
                    includeProviderUsage = true
                )
            )
        )
        val googleAPI = RecordingGoogleAPI(
            responses = mutableListOf(
                googleTextFlow(
                    content = "Final answer",
                    usage = UsageMetadata(
                        promptTokenCount = 20,
                        candidatesTokenCount = 7,
                        totalTokenCount = 27
                    )
                )
            )
        )
        val customAPI = RecordingOpenAIAPI(
            chatCompletionResponses = mutableListOf(chatCompletionFlow("Final answer", finalUsage))
        )

        return listOf(
            UsageScenario("OpenAI Responses", repository(openAIAPI = openAIResponsesAPI), openAIPlatform()),
            UsageScenario("OpenRouter Chat Completions", repository(openAIAPI = openRouterAPI), openRouterPlatform()),
            UsageScenario("Anthropic native", repository(anthropicAPI = anthropicAPI), anthropicPlatform()),
            UsageScenario("Google native", repository(googleAPI = googleAPI), googlePlatform()),
            UsageScenario("JSON fallback", repository(openAIAPI = customAPI), customPlatform())
        )
    }

    private fun toolUsageScenarios(includeProviderUsage: Boolean = true): List<ToolUsageScenario> {
        val firstUsage = ProviderUsage(promptTokens = 10, completionTokens = 5, totalTokens = 15)
            .takeIf { includeProviderUsage }
        val secondUsage = ProviderUsage(promptTokens = 20, completionTokens = 7, totalTokens = 27)
            .takeIf { includeProviderUsage }
        val finalUsage = ProviderUsage(promptTokens = 30, completionTokens = 10, totalTokens = 40)
            .takeIf { includeProviderUsage }
        val settings = settingRepository(
            webSearchMode = WebSearchMode.Off,
            toolCallingMode = ToolCallingMode.Auto
        )

        val openAIResponsesAPI = RecordingOpenAIAPI(
            responsesResponses = mutableListOf(
                responseToolCallFlow(firstUsage),
                responseTextFlow("Final answer", secondUsage)
            )
        )
        val openRouterAPI = RecordingOpenAIAPI(
            chatCompletionResponses = mutableListOf(
                chatToolCallFlow("call_1", ToolDefinition.CurrentDateTime.name, "{}", firstUsage),
                chatCompletionFlow("Final answer", secondUsage)
            )
        )
        val anthropicAPI = RecordingAnthropicAPI(
            responses = mutableListOf(
                anthropicToolCallFlow(
                    inputTokens = 8,
                    cacheCreationInputTokens = 2,
                    cacheReadInputTokens = 1,
                    outputTokens = 5,
                    includeProviderUsage = includeProviderUsage
                ),
                anthropicTextFlow(
                    content = "Final answer",
                    inputTokens = 14,
                    cacheCreationInputTokens = 4,
                    cacheReadInputTokens = 2,
                    outputTokens = 7,
                    includeProviderUsage = includeProviderUsage
                )
            )
        )
        val googleAPI = RecordingGoogleAPI(
            responses = mutableListOf(
                googleToolCallFlow(
                    UsageMetadata(
                        promptTokenCount = 10,
                        candidatesTokenCount = 0,
                        toolUsePromptTokenCount = 6,
                        thoughtsTokenCount = 2,
                        totalTokenCount = 12
                    ).takeIf { includeProviderUsage }
                ),
                googleTextFlow(
                    content = "Final answer",
                    usage = UsageMetadata(
                        promptTokenCount = 20,
                        candidatesTokenCount = 7,
                        toolUsePromptTokenCount = 9,
                        thoughtsTokenCount = 3,
                        totalTokenCount = 30
                    ).takeIf { includeProviderUsage }
                )
            )
        )
        val fallbackResponses = {
            mutableListOf(
                chatCompletionFlow(toolCallProtocol(), firstUsage),
                chatCompletionFlow(directAnswerProtocol(), secondUsage),
                chatCompletionFlow("Final answer", finalUsage)
            )
        }
        val groqAPI = FakeGroqAPI(
            responses = mutableListOf(
                groqCompletionFlow(toolCallProtocol(), firstUsage),
                groqCompletionFlow(directAnswerProtocol(), secondUsage),
                groqCompletionFlow("Final answer", finalUsage)
            )
        )
        val customAPI = RecordingOpenAIAPI(chatCompletionResponses = fallbackResponses())
        val ollamaAPI = RecordingOpenAIAPI(chatCompletionResponses = fallbackResponses())

        return listOf(
            ToolUsageScenario(
                usageScenario = UsageScenario("OpenAI Responses", createRepository(openAIAPI = openAIResponsesAPI, settingRepository = settings), openAIPlatform()),
                answerInputTokens = 20,
                answerOutputTokens = 7,
                answerTotalTokens = 27,
                toolInputTokens = 30,
                toolOutputTokens = 12,
                toolTotalTokens = 42
            ),
            ToolUsageScenario(
                usageScenario = UsageScenario("OpenRouter Chat Completions", createRepository(openAIAPI = openRouterAPI, settingRepository = settings), openRouterPlatform()),
                answerInputTokens = 20,
                answerOutputTokens = 7,
                answerTotalTokens = 27,
                toolInputTokens = 30,
                toolOutputTokens = 12,
                toolTotalTokens = 42
            ),
            ToolUsageScenario(
                usageScenario = UsageScenario("Anthropic native", createRepository(anthropicAPI = anthropicAPI, settingRepository = settings), anthropicPlatform()),
                answerInputTokens = 14,
                answerOutputTokens = 7,
                answerTotalTokens = 21,
                toolInputTokens = 22,
                toolOutputTokens = 12,
                toolTotalTokens = 34
            ),
            ToolUsageScenario(
                usageScenario = UsageScenario("Google native", createRepository(googleAPI = googleAPI, settingRepository = settings), googlePlatform()),
                answerInputTokens = 20,
                answerOutputTokens = 10,
                answerTotalTokens = 30,
                toolInputTokens = 30,
                toolOutputTokens = 12,
                toolTotalTokens = 42
            ),
            fallbackToolUsageScenario(
                name = "Groq fallback",
                repository = createRepository(groqAPI = groqAPI, settingRepository = settings),
                platform = groqPlatform(reasoning = false, model = "llama-3.3-70b-versatile")
            ),
            fallbackToolUsageScenario(
                name = "Custom fallback",
                repository = createRepository(openAIAPI = customAPI, settingRepository = settings),
                platform = customPlatform()
            ),
            fallbackToolUsageScenario(
                name = "Ollama fallback",
                repository = createRepository(openAIAPI = ollamaAPI, settingRepository = settings),
                platform = ollamaPlatform()
            )
        )
    }

    private fun fallbackToolUsageScenario(
        name: String,
        repository: ChatRepositoryImpl,
        platform: PlatformV2
    ): ToolUsageScenario = ToolUsageScenario(
        usageScenario = UsageScenario(name, repository, platform),
        answerInputTokens = 30,
        answerOutputTokens = 10,
        answerTotalTokens = 40,
        toolInputTokens = 60,
        toolOutputTokens = 22,
        toolTotalTokens = 82
    )

    private suspend fun UsageScenario.collectSingleUsage(): TokenUsageRecord {
        val states = repository.completeChat(
            userMessages = listOf(MessageV2(content = "What time is it?", platformType = null)),
            assistantMessages = emptyList(),
            platform = platform
        ).toList()
        val usageStates = states.filterIsInstance<ApiState.UsageUpdated>()
        assertEquals("$name should emit one final usage record", 1, usageStates.size)
        return usageStates.single().usage
    }

    private data class UsageScenario(
        val name: String,
        val repository: ChatRepositoryImpl,
        val platform: PlatformV2
    )

    private data class ToolUsageScenario(
        val usageScenario: UsageScenario,
        val answerInputTokens: Int,
        val answerOutputTokens: Int,
        val answerTotalTokens: Int,
        val toolInputTokens: Int,
        val toolOutputTokens: Int,
        val toolTotalTokens: Int
    )

    private data class ToolRequestBaselineRow(
        val name: String,
        val modelRequests: Int,
        val toolExecutions: Int,
        val serializedChars: List<Int>,
        val estimatedInputTokens: List<Int>,
        val breakdowns: List<ToolRequestBreakdown>,
        val advertisedToolCounts: List<Int>,
        val candidateOccurrences: Int,
        val usage: BaselineUsage,
        val stickerPresentations: Int
    ) {
        fun tableRow(): String = listOf(
            "sticker-request-baseline",
            name,
            modelRequests,
            toolExecutions,
            serializedChars.joinToString(","),
            estimatedInputTokens.joinToString(","),
            breakdowns.joinToString(",") { value -> value.systemChars.toString() },
            breakdowns.joinToString(",") { value -> value.historyChars.toString() },
            breakdowns.joinToString(",") { value -> value.memoryChars.toString() },
            breakdowns.joinToString(",") { value -> value.toolSchemaChars.toString() },
            breakdowns.joinToString(",") { value -> value.toolResultChars.toString() },
            advertisedToolCounts.joinToString(","),
            candidateOccurrences,
            "${usage.inputTokens}/${usage.outputTokens}/${usage.totalTokens}",
            "${usage.toolInputTokens}/${usage.toolOutputTokens}/${usage.toolTotalTokens}",
            usage.details,
            stickerPresentations
        ).joinToString("|")
    }

    private data class BaselineUsage(
        val inputTokens: Int,
        val outputTokens: Int,
        val totalTokens: Int,
        val toolInputTokens: Int,
        val toolOutputTokens: Int,
        val toolTotalTokens: Int,
        val isEstimated: Boolean,
        val details: Int
    )

    private data class ToolRequestBreakdown(
        val systemChars: Int,
        val historyChars: Int,
        val memoryChars: Int,
        val toolSchemaChars: Int,
        val toolResultChars: Int
    )

    @Suppress("UNCHECKED_CAST")
    private inline fun <reified T> fixedDao(crossinline resultFor: (String) -> Any?): T {
        val handler = InvocationHandler { _, method, _ ->
            resultFor(method.name) ?: defaultReturnValue(method.returnType)
        }
        return Proxy.newProxyInstance(
            T::class.java.classLoader,
            arrayOf(T::class.java),
            handler
        ) as T
    }

    @Test
    fun `direct providers keep system prompt cache-stable and inject sparse anchors plus temporal context`() = runBlocking {
        val shanghai = java.time.ZoneId.of("Asia/Shanghai")
        val t1User = MessageV2(
            id = 1,
            chatId = 99,
            content = "明天考数电，一点没学。",
            platformType = null,
            createdAt = java.time.Instant.parse("2026-12-25T14:00:00Z").epochSecond
        )
        val t2User = MessageV2(
            id = 2,
            chatId = 99,
            content = "我回来了",
            platformType = null,
            createdAt = java.time.Instant.parse("2026-12-26T08:00:00Z").epochSecond
        )
        val clockAfternoon = java.time.Clock.fixed(java.time.Instant.parse("2026-12-26T08:00:00Z"), shanghai)
        val clockWeekLater = java.time.Clock.fixed(java.time.Instant.parse("2027-01-01T08:00:00Z"), shanghai)

        // OpenAI Chat Completions (CUSTOM): compare two different simulated times to prove Prompt Cache invariance.
        val customPlatform = PlatformV2(
            uid = "custom-temporal",
            name = "Custom",
            compatibleType = ClientType.CUSTOM,
            apiUrl = "https://api.example.com/v1",
            model = "gpt-test",
            systemPrompt = "User Persona"
        )
        val t1Assistant = MessageV2(
            id = 10,
            chatId = 99,
            content = "先过重点题型。",
            platformType = customPlatform.uid,
            createdAt = java.time.Instant.parse("2026-12-25T14:01:00Z").epochSecond
        )
        val openAIAPI = RecordingOpenAIAPI(
            chatCompletionResponses = mutableListOf(
                chatCompletionFlow("下午好，考得怎么样？"),
                chatCompletionFlow("欢迎回来！")
            )
        )
        val repo1 = createRepository(openAIAPI = openAIAPI, clock = clockAfternoon)
        repo1.completeChat(listOf(t1User, t2User), listOf(listOf(t1Assistant), emptyList()), customPlatform).toList()
        val repo2 = createRepository(openAIAPI = openAIAPI, clock = clockWeekLater)
        repo2.completeChat(listOf(t1User, t2User), listOf(listOf(t1Assistant), emptyList()), customPlatform).toList()

        assertEquals(2, openAIAPI.chatCompletionRequests.size)
        val reqAfternoon = openAIAPI.chatCompletionRequests[0]
        val reqWeekLater = openAIAPI.chatCompletionRequests[1]
        // 1. System Prompt is byte-for-byte identical across different simulated dates/times!
        assertEquals(reqAfternoon.systemText(), reqWeekLater.systemText())
        assertFalse(reqAfternoon.systemText().contains("运行时上下文："))
        // 2. Historical user turn anchor is byte-for-byte identical across different simulated times!
        val histAfternoon = (reqAfternoon.messages[1].content.single() as cn.nabr.chatwithchat.data.dto.openai.common.TextContent).text
        val histWeekLater = (reqWeekLater.messages[1].content.single() as cn.nabr.chatwithchat.data.dto.openai.common.TextContent).text
        assertEquals("[2026-12-25 星期五 22:00]\n明天考数电，一点没学。", histAfternoon)
        assertEquals(histAfternoon, histWeekLater)
        // 3. Original MessageV2 in memory/DB is NEVER mutated!
        assertEquals("明天考数电，一点没学。", t1User.content)
        assertEquals("我回来了", t2User.content)
        // 4. Current user turn carries exact <temporal_context> for each simulated clock!
        val curAfternoon = (reqAfternoon.messages[3].content.single() as cn.nabr.chatwithchat.data.dto.openai.common.TextContent).text
        val curWeekLater = (reqWeekLater.messages[3].content.single() as cn.nabr.chatwithchat.data.dto.openai.common.TextContent).text
        assertTrue(curAfternoon.contains("2026-12-26 星期六 16:00 (下午, Asia/Shanghai, +08:00)"))
        assertTrue(curAfternoon.contains("上次交流: 2026-12-25 星期五 22:01 (昨晚) | 已间隔: 17小时59分钟 (跨1个自然日) | 状态: 间隔后重新开始交流"))
        assertTrue(curWeekLater.contains("2027-01-01 星期五 16:00 (下午, Asia/Shanghai, +08:00)"))
        assertTrue(curWeekLater.contains("跨7个自然日"))

        // Anthropic & Google direct providers also receive sparse historical anchor + current <temporal_context>.
        val anthropicPlatform = customPlatform.copy(uid = "anthropic-temporal", compatibleType = ClientType.ANTHROPIC, model = "claude-sonnet-4")
        val anthropicAPI = RecordingAnthropicAPI(mutableListOf(emptyFlow()))
        createRepository(anthropicAPI = anthropicAPI, clock = clockAfternoon)
            .completeChat(
                listOf(t1User, t2User),
                listOf(listOf(t1Assistant.copy(platformType = anthropicPlatform.uid)), emptyList()),
                anthropicPlatform
            ).toList()
        val anthropicReq = anthropicAPI.requests.single()
        assertFalse(anthropicReq.systemPrompt.orEmpty().contains("运行时上下文："))
        assertTrue(anthropicReq.messages[0].content.toString().contains("[2026-12-25 星期五 22:00]"))
        assertTrue(anthropicReq.messages[2].content.toString().contains("<temporal_context>"))

        val googlePlatform = customPlatform.copy(uid = "google-temporal", compatibleType = ClientType.GOOGLE, model = "gemini-2.5-pro")
        val googleAPI = RecordingGoogleAPI(mutableListOf(emptyFlow()))
        createRepository(googleAPI = googleAPI, clock = clockAfternoon)
            .completeChat(
                listOf(t1User, t2User),
                listOf(listOf(t1Assistant.copy(platformType = googlePlatform.uid)), emptyList()),
                googlePlatform
            ).toList()
        val googleReq = googleAPI.requests.single()
        val googleSystemText = googleReq.systemInstruction?.parts?.joinToString("\n") { it.text.orEmpty() }.orEmpty()
        assertFalse(googleSystemText.contains("运行时上下文："))
        assertTrue(googleReq.contents[0].parts.first().text.orEmpty().contains("[2026-12-25 星期五 22:00]"))
        assertTrue(googleReq.contents[2].parts.first().text.orEmpty().contains("<temporal_context>"))
    }

    private fun createRepository(
        groqAPI: GroqAPI = FakeGroqAPI(emptyFlow()),
        openAIAPI: OpenAIAPI = RecordingOpenAIAPI(),
        anthropicAPI: AnthropicAPI = RecordingAnthropicAPI(),
        googleAPI: GoogleAPI = RecordingGoogleAPI(),
        settingRepository: SettingRepository = settingRepository(WebSearchMode.Off),
        webSearchRepository: WebSearchRepository = RecordingWebSearchRepository(),
        toolLoopOrchestrator: ToolLoopOrchestrator = toolLoopOrchestrator(webSearchRepository),
        searchDecisionService: SearchDecisionService? = null,
        promptTraceStore: PromptTraceStore = PromptTraceStore(),
        memoryTurnBatchScheduler: MemoryTurnBatchScheduler? = null,
        chatRoomV2Dao: ChatRoomV2Dao = proxy(),
        messageV2Dao: MessageV2Dao = proxy(),
        clock: java.time.Clock = java.time.Clock.systemDefaultZone()
    ): ChatRepositoryImpl = ChatRepositoryImpl(
        context = ContextWrapper(null),
        chatRoomDao = proxy(),
        messageDao = proxy(),
        chatRoomV2Dao = chatRoomV2Dao,
        messageV2Dao = messageV2Dao,
        chatPlatformModelV2Dao = proxy(),
        settingRepository = settingRepository,
        openAIAPI = openAIAPI,
        groqAPI = groqAPI,
        anthropicAPI = anthropicAPI,
        googleAPI = googleAPI,
        attachmentUploadCoordinator = AttachmentUploadCoordinator(
            openAIAPI,
            anthropicAPI,
            googleAPI
        ),
        contextBuilder = ContextBuilder(),
        toolLoopOrchestrator = toolLoopOrchestrator,
        searchDecisionService = searchDecisionService,
        memoryTurnBatchScheduler = memoryTurnBatchScheduler,
        promptTraceStore = promptTraceStore,
        clock = clock
    )

    private fun providerPromptHarness(): ProviderPromptHarness {
        val openAIAPI = RecordingOpenAIAPI()
        val groqAPI = FakeGroqAPI(emptyFlow())
        val anthropicAPI = RecordingAnthropicAPI()
        val googleAPI = RecordingGoogleAPI()
        val promptTraceStore = PromptTraceStore()
        val webSearchRepository = RecordingWebSearchRepository(
            Result.success(listOf(webSearchResult()))
        )
        val searchDecisionService = SearchDecisionService(
            SearchDecisionModelClient { _, _ ->
                Result.success(
                    SearchDecisionModelResponse(
                        """{"shouldSearch":true,"queries":["provider prompt assembly evidence"],"reason":"test evidence"}"""
                    )
                )
            }
        )
        return ProviderPromptHarness(
            repository = createRepository(
                groqAPI = groqAPI,
                openAIAPI = openAIAPI,
                anthropicAPI = anthropicAPI,
                googleAPI = googleAPI,
                settingRepository = settingRepository(
                    webSearchMode = WebSearchMode.Auto,
                    toolCallingMode = ToolCallingMode.Auto
                ),
                webSearchRepository = webSearchRepository,
                searchDecisionService = searchDecisionService,
                promptTraceStore = promptTraceStore
            ),
            openAIAPI = openAIAPI,
            groqAPI = groqAPI,
            anthropicAPI = anthropicAPI,
            googleAPI = googleAPI,
            promptTraceStore = promptTraceStore
        )
    }

    private fun providerMemoryGuardScenarios(): List<ProviderMemoryGuardScenario> {
        val openAIResponsesAPI = RecordingOpenAIAPI()
        val openAIChatAPI = RecordingOpenAIAPI()
        val customAPI = RecordingOpenAIAPI()
        val ollamaAPI = RecordingOpenAIAPI()
        val groqAPI = FakeGroqAPI()
        val anthropicAPI = RecordingAnthropicAPI()
        val googleAPI = RecordingGoogleAPI()
        return listOf(
            ProviderMemoryGuardScenario(
                name = "OpenAI Responses",
                repository = createRepository(openAIAPI = openAIResponsesAPI),
                platform = openAIPlatform(),
                requestCount = { openAIResponsesAPI.streamResponsesCalls },
                requestBody = { NetworkClient.openAIJson.encodeToString(openAIResponsesAPI.responsesRequests.single()) },
                systemPrompt = { openAIResponsesAPI.responsesRequests.single().instructions.orEmpty() }
            ),
            ProviderMemoryGuardScenario(
                name = "OpenAI Chat Completions",
                repository = createRepository(openAIAPI = openAIChatAPI),
                platform = openRouterPlatform(),
                requestCount = { openAIChatAPI.streamChatCompletionCalls },
                requestBody = { NetworkClient.openAIJson.encodeToString(openAIChatAPI.chatCompletionRequests.single()) },
                systemPrompt = { openAIChatAPI.chatCompletionRequests.single().systemText() }
            ),
            ProviderMemoryGuardScenario(
                name = "Custom JSON fallback",
                repository = createRepository(openAIAPI = customAPI),
                platform = customPlatform(),
                requestCount = { customAPI.streamChatCompletionCalls },
                requestBody = { NetworkClient.openAIJson.encodeToString(customAPI.chatCompletionRequests.single()) },
                systemPrompt = { customAPI.chatCompletionRequests.single().systemText() }
            ),
            ProviderMemoryGuardScenario(
                name = "Ollama Chat Completions",
                repository = createRepository(openAIAPI = ollamaAPI),
                platform = ollamaPlatform(),
                requestCount = { ollamaAPI.streamChatCompletionCalls },
                requestBody = { NetworkClient.openAIJson.encodeToString(ollamaAPI.chatCompletionRequests.single()) },
                systemPrompt = { ollamaAPI.chatCompletionRequests.single().systemText() }
            ),
            ProviderMemoryGuardScenario(
                name = "Groq",
                repository = createRepository(groqAPI = groqAPI),
                platform = groqPlatform(reasoning = false, model = "llama-3.3-70b-versatile"),
                requestCount = { groqAPI.streamCalls },
                requestBody = { NetworkClient.openAIJson.encodeToString(checkNotNull(groqAPI.lastRequest)) },
                systemPrompt = { checkNotNull(groqAPI.lastRequest).messages.systemText() }
            ),
            ProviderMemoryGuardScenario(
                name = "Anthropic",
                repository = createRepository(anthropicAPI = anthropicAPI),
                platform = anthropicPlatform(),
                requestCount = { anthropicAPI.streamCalls },
                requestBody = { NetworkClient.openAIJson.encodeToString(anthropicAPI.requests.single()) },
                systemPrompt = { anthropicAPI.requests.single().systemPrompt.orEmpty() }
            ),
            ProviderMemoryGuardScenario(
                name = "Google",
                repository = createRepository(googleAPI = googleAPI),
                platform = googlePlatform(),
                requestCount = { googleAPI.streamCalls },
                requestBody = { NetworkClient.openAIJson.encodeToString(googleAPI.requests.single()) },
                systemPrompt = {
                    googleAPI.requests.single().systemInstruction
                        ?.parts
                        .orEmpty()
                        .joinToString(separator = "\n") { part -> part.text.orEmpty() }
                }
            )
        )
    }

    private suspend fun ProviderPromptHarness.execute(platform: PlatformV2) {
        val (userMessages, assistantMessages) = promptAssemblyConversation(platform.uid)
        repository.completeChat(
            userMessages = userMessages,
            assistantMessages = assistantMessages,
            platform = platform,
            requestContext = ChatRequestContext(
                memoryPrompt = "Relevant long-term user memories:\n- $PROVIDER_MEMORY_MARKER",
                textSkillInvocation = TextSkillInvocationSnapshot(
                    skills = emptyList(),
                    prompt = PROVIDER_SKILL_MARKER,
                    promptHash = "synthetic-prompt-hash",
                    estimatedTokens = 8
                )
            )
        ).toList()
    }

    private fun promptAssemblyConversation(
        platformUid: String
    ): Pair<List<MessageV2>, List<List<MessageV2>>> {
        val userMessages = (1..12).map { index ->
            MessageV2(
                id = index,
                chatId = PROVIDER_CHAT_ID,
                content = if (index == 12) {
                    "Find current provider prompt assembly evidence"
                } else {
                    "provider-topic-$index user detail"
                },
                platformType = null
            )
        }
        val assistantMessages = (1..12).map { index ->
            if (index == 12) {
                emptyList()
            } else {
                listOf(
                    MessageV2(
                        id = 100 + index,
                        chatId = PROVIDER_CHAT_ID,
                        content = "provider-topic-$index assistant detail",
                        platformType = platformUid
                    )
                )
            }
        }
        return userMessages to assistantMessages
    }

    private fun assertProviderPromptSections(provider: String, prompt: String) {
        assertEquals(
            "$provider retired memory marker count",
            0,
            Regex(Regex.escape(PROVIDER_MEMORY_MARKER)).findAll(prompt).count()
        )
        assertTrue("$provider lost core system prompt", prompt.startsWith(CoreSystemPrompt.TEXT))
        val baseSystemIndex = prompt.indexOf(PROVIDER_BASE_SYSTEM_MARKER)
        assertTrue("$provider lost base system prompt", baseSystemIndex >= 0)
        assertTrue(
            "$provider injected the base system prompt before the core prompt",
            baseSystemIndex >= CoreSystemPrompt.TEXT.length
        )
        val richCatalogIndex = prompt.indexOf(RichContentPromptBuilder().build().trim())
        if (richCatalogIndex >= 0) {
            assertTrue(
                "$provider placed the static rich catalog after per-turn sections, outside the cache prefix",
                richCatalogIndex < baseSystemIndex
            )
        }
        val skillIndex = prompt.indexOf(PROVIDER_SKILL_MARKER)
        val resultIndex = prompt.indexOf("已有针对用户最新请求的工具结果")
        val evidenceIndex = prompt.indexOf("https://example.com/source")
        assertTrue("$provider lost or reordered explicit Skill", skillIndex > baseSystemIndex)
        assertEquals("$provider explicit Skill count", 1, prompt.split(PROVIDER_SKILL_MARKER).size - 1)
        assertFalse("$provider leaked minute-varying runtime clock into cached system prompt", prompt.contains("运行时上下文："))
        assertTrue("$provider lost or reordered tool result prompt", resultIndex > skillIndex)
        assertTrue("$provider lost or reordered search evidence", evidenceIndex > resultIndex)
        assertFalse("$provider injected retired memory header", prompt.contains("Relevant long-term user memories:"))
        assertFalse("$provider generated a retired context summary", prompt.contains("较早对话摘要："))
        assertFalse("$provider injected omitted history into system instructions", prompt.contains("provider-topic-1 user detail"))
    }

    private fun ProviderPromptHarness.assertTracedProviderPrompt(provider: String, prompt: String) {
        assertProviderPromptSections(provider = provider, prompt = prompt)
        val answerTrace = promptTraceStore.entries.value.single { entry ->
            entry.stage == PromptTraceStage.ANSWER_WITH_EXTRA_INSTRUCTIONS
        }
        assertEquals("$provider trace differs from the sent prompt", prompt, answerTrace.systemPrompt)
        assertEquals(
            "$provider search decision trace count",
            1,
            promptTraceStore.entries.value.count { entry -> entry.stage == PromptTraceStage.SEARCH_DECISION }
        )
    }

    private data class ProviderPromptHarness(
        val repository: ChatRepositoryImpl,
        val openAIAPI: RecordingOpenAIAPI,
        val groqAPI: FakeGroqAPI,
        val anthropicAPI: RecordingAnthropicAPI,
        val googleAPI: RecordingGoogleAPI,
        val promptTraceStore: PromptTraceStore
    )

    private data class ProviderMemoryGuardScenario(
        val name: String,
        val repository: ChatRepositoryImpl,
        val platform: PlatformV2,
        val requestCount: () -> Int,
        val requestBody: () -> String,
        val systemPrompt: () -> String
    )

    private companion object {
        const val PROVIDER_BASE_SYSTEM_MARKER = "__PROVIDER_BASE_SYSTEM_5CFA__"
        const val PROVIDER_MEMORY_MARKER = "__RETIRED_PROVIDER_MEMORY_7E31__"
        const val PROVIDER_SKILL_MARKER = "__PROVIDER_EXPLICIT_SKILL_AF72__"
        const val PROVIDER_CHAT_ID = 73
        const val BASELINE_STICKER_ID = "builtin.reactions.crying_cat"
        const val BASELINE_MEMORY_PROMPT = "Relevant memory: user prefers concise Chinese replies."
        const val FALLBACK_TOOL_SCHEMA_MARKER = "Enabled tool signatures:"
        const val FALLBACK_TOOL_SCRATCHPAD_MARKER = "Tool scratchpad:"

        /**
         * Built-ins a real user has to switch on, kept out of the default fixture so it matches production.
         *
         * `device_location` ships `defaultEnabled = false` and `isSensitive = true`, but this fixture used to
         * enable every built-in name unconditionally. That made an opt-in tool implicitly active in every
         * test, so changing how it is advertised — or letting it stand the web-search shortcut down — failed
         * fifteen tests that were never about location at all. Tests that want it opt in explicitly through
         * `enabledOptInToolNames`.
         */
        val OPT_IN_BUILT_IN_TOOL_NAMES = setOf(ToolDefinition.DeviceLocation.name)
        val BASELINE_RUNTIME_DATE_TIME_REGEX = Regex("\\d{4}-\\d{2}-\\d{2} 星期.（[^）]*）")
        val BASELINE_CLOCK: java.time.Clock = java.time.Clock.fixed(
            java.time.Instant.parse("2026-12-25T09:00:00Z"),
            java.time.ZoneId.of("Asia/Shanghai")
        )

        val EXPECTED_STICKER_BASELINE_ROWS = listOf(
            // Raw serialized requests include the static core prompt (with temporal behavior rules)
            // and the rich catalog in every round that can answer the user, while the dynamic
            // <temporal_context> rides on the user turn so the ~13k system prefix stays cacheable.
            "sticker-request-baseline|custom_json|3|2|43008,43068,42321|14958,14869,14544|41384,41432,40718|166,166,166|0,0,0|159,73,0|0,248,0|0,0,0|1|30/3/33|60/6/66|3|1",
            "sticker-request-baseline|ollama_json|3|2|43044,43104,42357|14969,14880,14555|41384,41432,40718|166,166,166|0,0,0|159,73,0|0,248,0|0,0,0|1|30/3/33|60/6/66|3|1",
            "sticker-request-baseline|groq_json|3|2|43059,43119,42372|14975,14886,14561|41384,41432,40718|166,166,166|0,0,0|159,73,0|0,248,0|0,0,0|1|30/3/33|60/6/66|3|1",
            "sticker-request-baseline|openai_responses|3|2|42756,42903,42774|13774,13776,13768|40424,40484,40575|141,141,141|0,0,0|803,361,330|0,479,334|2,1,2|2|30/3/33|60/6/66|3|1",
            "sticker-request-baseline|openrouter_native|3|2|42899,43039,42971|15134,15112,15136|40424,40483,40574|166,166,166|0,0,0|829,374,356|0,509,366|2,1,2|2|30/3/33|60/6/66|3|1",
            "sticker-request-baseline|anthropic_native|3|2|42752,42907,42796|15107,15087,15103|40424,40484,40575|166,166,166|0,0,0|742,331,270|0,502,359|2,1,2|2|30/3/33|60/6/66|3|1",
            "sticker-request-baseline|google_native|3|2|42724,42876,42751|15096,15074,15089|40424,40483,40574|150,150,150|0,0,0|707,327,235|0,460,334|2,1,2|2|30/3/33|60/6/66|3|1"
        )

        /**
         * Measured full requests, including rich formatting in all answer-capable rounds. The earlier
         * JSON 30% savings ceiling and native final-only protocol ceiling describe different prompts and
         * cannot serve as comparisons for this feature. Request counts, narrowed schemas, and candidate
         * duplication remain checked above; these raw token budgets allow only 48-59 tokens of margin
         * over the measured totals so unrelated prompt growth still fails.
         */
        val JSON_STICKER_TOKEN_CEILINGS = mapOf(
            "custom_json" to 44_430,
            "ollama_json" to 44_460,
            "groq_json" to 44_480
        )

        val NATIVE_STICKER_TOKEN_CEILINGS = mapOf(
            "openai_responses" to 41_370,
            "openrouter_native" to 45_440,
            "anthropic_native" to 45_350,
            "google_native" to 45_315
        )
    }

    private fun List<ApiState>.withoutUsageUpdates(): List<ApiState> =
        filterNot {
            it is ApiState.UsageUpdated ||
                it is ApiState.StreamCheckpoint ||
                it is ApiState.StreamRollback ||
                it is ApiState.StreamCheckpointReleased
        }

    private fun List<ApiState>.visibleBodyAfterStreamControls(): String {
        val content = StringBuilder()
        val checkpoints = mutableMapOf<String, Int>()
        forEach { state ->
            when (state) {
                is ApiState.Success -> content.append(state.textChunk)
                is ApiState.StreamCheckpoint -> checkpoints[state.requestId] = content.length
                is ApiState.StreamRollback -> checkpoints[state.requestId]?.let { content.setLength(it) }
                is ApiState.StreamCheckpointReleased -> checkpoints.remove(state.requestId)
                else -> Unit
            }
        }
        return content.toString()
    }

    private fun groqPlatform(reasoning: Boolean, model: String) = PlatformV2(
        uid = "groq-platform",
        name = "Groq",
        compatibleType = ClientType.GROQ,
        toolCallStrategy = ToolCallStrategy.JSON,
        apiUrl = "https://api.groq.com/openai/",
        model = model,
        reasoning = reasoning
    )

    private fun customPlatform(systemPrompt: String? = null) = PlatformV2(
        uid = "custom-platform",
        name = "Custom",
        compatibleType = ClientType.CUSTOM,
        toolCallStrategy = ToolCallStrategy.JSON,
        apiUrl = "https://example.com",
        model = "custom-model",
        systemPrompt = systemPrompt,
        stream = true
    )

    private fun openAIPlatform(systemPrompt: String? = null) = PlatformV2(
        uid = "openai-platform",
        name = "OpenAI",
        compatibleType = ClientType.OPENAI,
        apiUrl = "https://api.openai.com/",
        token = "token",
        model = "gpt-5",
        systemPrompt = systemPrompt,
        stream = true
    )

    private fun googlePlatform(systemPrompt: String? = null) = PlatformV2(
        uid = "google-platform",
        name = "Google",
        compatibleType = ClientType.GOOGLE,
        apiUrl = "https://generativelanguage.googleapis.com",
        token = "token",
        model = "gemini-pro",
        systemPrompt = systemPrompt,
        stream = true
    )

    private fun anthropicPlatform(systemPrompt: String? = null) = PlatformV2(
        uid = "anthropic-platform",
        name = "Anthropic",
        compatibleType = ClientType.ANTHROPIC,
        apiUrl = "https://api.anthropic.com/",
        token = "token",
        model = "claude-sonnet",
        systemPrompt = systemPrompt,
        stream = true
    )

    private fun openRouterPlatform(systemPrompt: String? = null) = PlatformV2(
        uid = "openrouter-platform",
        name = "OpenRouter",
        compatibleType = ClientType.OPENROUTER,
        apiUrl = "https://openrouter.ai/api/",
        token = "token",
        model = "openrouter-model",
        systemPrompt = systemPrompt,
        stream = true
    )

    private fun ollamaPlatform(systemPrompt: String? = null) = PlatformV2(
        uid = "ollama-platform",
        name = "Ollama",
        compatibleType = ClientType.OLLAMA,
        toolCallStrategy = ToolCallStrategy.JSON,
        apiUrl = "http://localhost:11434/",
        model = "llama3.2",
        systemPrompt = systemPrompt,
        stream = true
    )

    private suspend fun jsonFallbackChatStickerBaseline(
        name: String,
        platform: PlatformV2
    ): ToolRequestBaselineRow {
        val executions = intArrayOf(0)
        val openAIAPI = RecordingOpenAIAPI(
            chatCompletionResponses = mutableListOf(
                chatCompletionFlow(
                    baselineJsonToolCall("search_1", ToolDefinition.SearchStickers.name, "{\"query\":\"crying cat\"}"),
                    baselineProviderUsage(1)
                ),
                chatCompletionFlow(
                    baselineJsonToolCall("send_1", ToolDefinition.SendSticker.name, "{\"sticker_id\":\"$BASELINE_STICKER_ID\"}"),
                    baselineProviderUsage(2)
                ),
                chatCompletionFlow(
                    "{\"type\":\"final_answer\",\"content\":\"Baseline draft\"}",
                    baselineProviderUsage(3)
                ),
                chatCompletionFlow("Baseline formal final", baselineProviderUsage(4))
            )
        )
        val states = createRepository(
            openAIAPI = openAIAPI,
            settingRepository = settingRepository(WebSearchMode.Off, ToolCallingMode.Auto),
            toolLoopOrchestrator = baselineStickerToolLoop(executions),
            clock = BASELINE_CLOCK
        ).completeChat(
            userMessages = listOf(MessageV2(content = "Send a sticker", platformType = null)),
            assistantMessages = emptyList(),
            platform = platform,
            memoryPrompt = BASELINE_MEMORY_PROMPT
        ).toList()

        assertEquals("Baseline draft", states.filterIsInstance<ApiState.Success>().joinToString("") { it.textChunk })
        openAIAPI.chatCompletionRequests.forEach { request ->
            assertRichAnswerGuidanceOnce(request.systemText())
            assertTrue(request.systemText().contains("ONLY to the decoded final_answer.content string"))
        }

        return toolRequestBaselineRow(
            name = name,
            platform = platform,
            payloads = openAIAPI.chatCompletionRequests.map { request ->
                NetworkClient.openAIJson.encodeToString(request)
            },
            breakdowns = openAIAPI.chatCompletionRequests.map(::chatToolRequestBreakdown),
            advertisedToolCounts = openAIAPI.chatCompletionRequests.map { request -> request.tools.orEmpty().size },
            toolExecutions = executions.single(),
            states = states
        )
    }

    private suspend fun groqJsonStickerBaseline(): ToolRequestBaselineRow {
        val executions = intArrayOf(0)
        val groqAPI = FakeGroqAPI(
            responses = mutableListOf(
                groqCompletionFlow(
                    baselineJsonToolCall("search_1", ToolDefinition.SearchStickers.name, "{\"query\":\"crying cat\"}"),
                    baselineProviderUsage(1)
                ),
                groqCompletionFlow(
                    baselineJsonToolCall("send_1", ToolDefinition.SendSticker.name, "{\"sticker_id\":\"$BASELINE_STICKER_ID\"}"),
                    baselineProviderUsage(2)
                ),
                groqCompletionFlow(
                    "{\"type\":\"final_answer\",\"content\":\"Baseline draft\"}",
                    baselineProviderUsage(3)
                )
            )
        )
        val platform = groqPlatform(reasoning = false, model = "llama-3.3-70b-versatile")
        val states = createRepository(
            groqAPI = groqAPI,
            settingRepository = settingRepository(WebSearchMode.Off, ToolCallingMode.Auto),
            toolLoopOrchestrator = baselineStickerToolLoop(executions),
            clock = BASELINE_CLOCK
        ).completeChat(
            userMessages = listOf(MessageV2(content = "Send a sticker", platformType = null)),
            assistantMessages = emptyList(),
            platform = platform,
            memoryPrompt = BASELINE_MEMORY_PROMPT
        ).toList()

        assertEquals("Baseline draft", states.filterIsInstance<ApiState.Success>().joinToString("") { it.textChunk })

        return toolRequestBaselineRow(
            name = "groq_json",
            platform = platform,
            payloads = groqAPI.requests.map { request -> NetworkClient.json.encodeToString(request) },
            breakdowns = groqAPI.requests.map { request -> chatToolRequestBreakdown(request.messages) },
            advertisedToolCounts = List(groqAPI.requests.size) { 0 },
            toolExecutions = executions.single(),
            states = states
        )
    }

    private suspend fun openAIResponsesStickerBaseline(): ToolRequestBaselineRow {
        val executions = intArrayOf(0)
        val openAIAPI = RecordingOpenAIAPI(
            responsesResponses = mutableListOf(
                responsesBaselineToolFlow(
                    itemId = "search",
                    callId = "search_1",
                    name = ToolDefinition.SearchStickers.name,
                    arguments = "{\"query\":\"crying cat\"}",
                    usage = baselineProviderUsage(1)
                ),
                responsesBaselineToolFlow(
                    itemId = "send",
                    callId = "send_1",
                    name = ToolDefinition.SendSticker.name,
                    arguments = "{\"sticker_id\":\"$BASELINE_STICKER_ID\"}",
                    usage = baselineProviderUsage(2)
                ),
                responseTextFlow("Baseline formal final", baselineProviderUsage(3))
            )
        )
        val platform = openAIPlatform()
        val states = createRepository(
            openAIAPI = openAIAPI,
            settingRepository = settingRepository(WebSearchMode.Off, ToolCallingMode.Auto),
            toolLoopOrchestrator = baselineStickerToolLoop(executions),
            clock = BASELINE_CLOCK
        ).completeChat(
            userMessages = listOf(MessageV2(content = "Send a sticker", platformType = null)),
            assistantMessages = emptyList(),
            platform = platform,
            memoryPrompt = BASELINE_MEMORY_PROMPT
        ).toList()

        assertEquals(
            listOf(ToolDefinition.SearchStickers.name, ToolDefinition.SendSticker.name),
            openAIAPI.responsesRequests[0].tools.orEmpty().map { tool -> tool.name }
        )
        assertEquals(
            listOf(ToolDefinition.SendSticker.name),
            openAIAPI.responsesRequests[1].tools.orEmpty().map { tool -> tool.name }
        )
        val finalRequest = openAIAPI.responsesRequests[2]
        assertEquals(
            listOf(ToolDefinition.SearchStickers.name, ToolDefinition.SendSticker.name),
            finalRequest.tools.orEmpty().map { tool -> tool.name }.sorted()
        )
        assertEquals(ResponseToolChoice.None, finalRequest.toolChoice)
        assertEquals(
            listOf(ToolDefinition.SendSticker.name),
            finalRequest.input.filterIsInstance<ResponseFunctionCallInputItem>().map { item -> item.name }
        )
        assertEquals(
            listOf("send_1"),
            finalRequest.input.filterIsInstance<ResponseFunctionCallOutputItem>().map { item -> item.callId }
        )
        assertEquals(
            listOf(null, "low", null),
            openAIAPI.responsesRequests.map { request -> request.reasoning?.effort }
        )

        return toolRequestBaselineRow(
            name = "openai_responses",
            platform = platform,
            payloads = openAIAPI.responsesRequests.map { request ->
                NetworkClient.openAIJson.encodeToString(request)
            },
            breakdowns = openAIAPI.responsesRequests.map(::responsesToolRequestBreakdown),
            advertisedToolCounts = openAIAPI.responsesRequests.map { request -> request.tools.orEmpty().size },
            toolExecutions = executions.single(),
            states = states
        )
    }

    private suspend fun openRouterStickerBaseline(): ToolRequestBaselineRow {
        val executions = intArrayOf(0)
        val openAIAPI = RecordingOpenAIAPI(
            chatCompletionResponses = mutableListOf(
                chatToolCallFlow(
                    "search_1",
                    ToolDefinition.SearchStickers.name,
                    "{\"query\":\"crying cat\"}",
                    baselineProviderUsage(1)
                ),
                chatToolCallFlow(
                    "send_1",
                    ToolDefinition.SendSticker.name,
                    "{\"sticker_id\":\"$BASELINE_STICKER_ID\"}",
                    baselineProviderUsage(2)
                ),
                chatCompletionFlow("Baseline formal final", baselineProviderUsage(3))
            )
        )
        val platform = openRouterPlatform()
        val states = createRepository(
            openAIAPI = openAIAPI,
            settingRepository = settingRepository(WebSearchMode.Off, ToolCallingMode.Auto),
            toolLoopOrchestrator = baselineStickerToolLoop(executions),
            clock = BASELINE_CLOCK
        ).completeChat(
            userMessages = listOf(MessageV2(content = "Send a sticker", platformType = null)),
            assistantMessages = emptyList(),
            platform = platform,
            memoryPrompt = BASELINE_MEMORY_PROMPT
        ).toList()

        assertEquals(
            listOf(ToolDefinition.SearchStickers.name, ToolDefinition.SendSticker.name),
            openAIAPI.chatCompletionRequests[0].tools.orEmpty().map { tool -> tool.function.name }
        )
        assertEquals(
            listOf(ToolDefinition.SendSticker.name),
            openAIAPI.chatCompletionRequests[1].tools.orEmpty().map { tool -> tool.function.name }
        )
        val finalRequest = openAIAPI.chatCompletionRequests[2]
        assertEquals(
            listOf(ToolDefinition.SearchStickers.name, ToolDefinition.SendSticker.name),
            finalRequest.tools.orEmpty().map { tool -> tool.function.name }.sorted()
        )
        assertEquals(ChatCompletionToolChoice.None, finalRequest.toolChoice)
        assertEquals(
            listOf(ToolDefinition.SendSticker.name),
            finalRequest.messages.flatMap { message -> message.toolCalls.orEmpty() }.map { call -> call.function.name }
        )
        assertEquals(
            listOf("send_1"),
            finalRequest.messages.filter { message -> message.role == OpenAIRole.TOOL }.mapNotNull { message -> message.toolCallId }
        )

        return toolRequestBaselineRow(
            name = "openrouter_native",
            platform = platform,
            payloads = openAIAPI.chatCompletionRequests.map { request ->
                NetworkClient.openAIJson.encodeToString(request)
            },
            breakdowns = openAIAPI.chatCompletionRequests.map(::chatToolRequestBreakdown),
            advertisedToolCounts = openAIAPI.chatCompletionRequests.map { request -> request.tools.orEmpty().size },
            toolExecutions = executions.single(),
            states = states
        )
    }

    private suspend fun anthropicStickerBaseline(): ToolRequestBaselineRow {
        val executions = intArrayOf(0)
        val anthropicAPI = RecordingAnthropicAPI(
            responses = mutableListOf(
                anthropicBaselineToolFlow(
                    "search_1",
                    ToolDefinition.SearchStickers.name,
                    "{\"query\":\"crying cat\"}",
                    usageRound = 1
                ),
                anthropicBaselineToolFlow(
                    "send_1",
                    ToolDefinition.SendSticker.name,
                    "{\"sticker_id\":\"$BASELINE_STICKER_ID\"}",
                    usageRound = 2
                ),
                anthropicTextFlow(
                    content = "Baseline formal final",
                    inputTokens = 30,
                    cacheCreationInputTokens = 0,
                    cacheReadInputTokens = 0,
                    outputTokens = 3,
                    includeProviderUsage = true
                )
            )
        )
        val platform = anthropicPlatform()
        val states = createRepository(
            anthropicAPI = anthropicAPI,
            settingRepository = settingRepository(WebSearchMode.Off, ToolCallingMode.Auto),
            toolLoopOrchestrator = baselineStickerToolLoop(executions),
            clock = BASELINE_CLOCK
        ).completeChat(
            userMessages = listOf(MessageV2(content = "Send a sticker", platformType = null)),
            assistantMessages = emptyList(),
            platform = platform,
            memoryPrompt = BASELINE_MEMORY_PROMPT
        ).toList()

        assertEquals(
            listOf(ToolDefinition.SearchStickers.name, ToolDefinition.SendSticker.name),
            anthropicAPI.requests[0].tools.orEmpty().map { tool -> tool.name }
        )
        assertEquals(
            listOf(ToolDefinition.SendSticker.name),
            anthropicAPI.requests[1].tools.orEmpty().map { tool -> tool.name }
        )
        val finalRequest = anthropicAPI.requests[2]
        assertEquals(
            listOf(ToolDefinition.SearchStickers.name, ToolDefinition.SendSticker.name),
            finalRequest.tools.orEmpty().map { tool -> tool.name }.sorted()
        )
        assertEquals(AnthropicToolChoice.None, finalRequest.toolChoice)
        assertEquals(
            listOf(ToolDefinition.SendSticker.name),
            finalRequest.messages.flatMap { message -> message.content.filterIsInstance<ToolUseContent>() }.map { call -> call.name }
        )
        assertEquals(
            listOf("send_1"),
            finalRequest.messages.flatMap { message -> message.content.filterIsInstance<ToolResultContent>() }.map { result -> result.toolUseId }
        )

        return toolRequestBaselineRow(
            name = "anthropic_native",
            platform = platform,
            payloads = anthropicAPI.requests.map { request -> NetworkClient.json.encodeToString(request) },
            breakdowns = anthropicAPI.requests.map(::anthropicToolRequestBreakdown),
            advertisedToolCounts = anthropicAPI.requests.map { request -> request.tools.orEmpty().size },
            toolExecutions = executions.single(),
            states = states
        )
    }

    private suspend fun googleStickerBaseline(): ToolRequestBaselineRow {
        val executions = intArrayOf(0)
        val googleAPI = RecordingGoogleAPI(
            responses = mutableListOf(
                googleBaselineToolFlow(
                    "search_1",
                    ToolDefinition.SearchStickers.name,
                    buildJsonObject {
                        put("query", JsonPrimitive("crying cat"))
                    },
                    baselineGoogleUsage(1)
                ),
                googleBaselineToolFlow(
                    "send_1",
                    ToolDefinition.SendSticker.name,
                    buildJsonObject {
                        put("sticker_id", JsonPrimitive(BASELINE_STICKER_ID))
                    },
                    baselineGoogleUsage(2)
                ),
                googleTextFlow("Baseline formal final", baselineGoogleUsage(3))
            )
        )
        val platform = googlePlatform()
        val states = createRepository(
            googleAPI = googleAPI,
            settingRepository = settingRepository(WebSearchMode.Off, ToolCallingMode.Auto),
            toolLoopOrchestrator = baselineStickerToolLoop(executions),
            clock = BASELINE_CLOCK
        ).completeChat(
            userMessages = listOf(MessageV2(content = "Send a sticker", platformType = null)),
            assistantMessages = emptyList(),
            platform = platform,
            memoryPrompt = BASELINE_MEMORY_PROMPT
        ).toList()

        assertEquals(
            listOf(ToolDefinition.SearchStickers.name, ToolDefinition.SendSticker.name),
            googleAPI.requests[0].tools.orEmpty().flatMap { tool -> tool.functionDeclarations }.map { function -> function.name }
        )
        assertEquals(
            listOf(ToolDefinition.SendSticker.name),
            googleAPI.requests[1].tools.orEmpty().flatMap { tool -> tool.functionDeclarations }.map { function -> function.name }
        )
        val finalRequest = googleAPI.requests[2]
        assertEquals(
            listOf(ToolDefinition.SearchStickers.name, ToolDefinition.SendSticker.name),
            finalRequest.tools.orEmpty().flatMap { tool -> tool.functionDeclarations }.map { function -> function.name }.sorted()
        )
        assertEquals(GoogleToolConfig.None, finalRequest.toolConfig)
        assertEquals(
            listOf(ToolDefinition.SendSticker.name),
            finalRequest.contents.flatMap { content -> content.parts }.mapNotNull { part -> part.functionCall?.name }
        )
        assertEquals(
            listOf("send_1"),
            finalRequest.contents.flatMap { content -> content.parts }.mapNotNull { part -> part.functionResponse?.id }
        )

        return toolRequestBaselineRow(
            name = "google_native",
            platform = platform,
            payloads = googleAPI.requests.map { request -> NetworkClient.json.encodeToString(request) },
            breakdowns = googleAPI.requests.map(::googleToolRequestBreakdown),
            advertisedToolCounts = googleAPI.requests.map { request ->
                request.tools.orEmpty().sumOf { tool -> tool.functionDeclarations.size }
            },
            toolExecutions = executions.single(),
            states = states
        )
    }

    private fun baselineStickerToolLoop(
        executions: IntArray,
        includeWebSearch: Boolean = false
    ): ToolLoopOrchestrator {
        val stickerRepository = BaselineStickerRepository()
        val providers = buildList {
            add(
                countingToolProvider(
                    delegate = SearchStickersToolProvider(stickerRepository),
                    executions = executions
                )
            )
            add(
                countingToolProvider(
                    delegate = SendStickerToolProvider(stickerRepository),
                    executions = executions
                )
            )
            if (includeWebSearch) {
                add(noOpToolProvider(definition = ToolDefinition.WebSearch))
            }
        }
        return ToolLoopOrchestrator(
            ToolExecutor(
                ToolRegistry(providers)
            )
        )
    }

    private fun baselineJsonToolCall(callId: String, name: String, arguments: String): String =
        "{\"type\":\"tool_calls\",\"tool_calls\":[{\"id\":\"$callId\",\"name\":\"$name\",\"arguments\":$arguments}]}"

    private fun responsesBaselineToolFlow(
        itemId: String,
        callId: String,
        name: String,
        arguments: String,
        usage: ProviderUsage
    ): Flow<ResponsesStreamEvent> = flowOf(
        FunctionCallArgumentsDoneEvent(
            itemId = itemId,
            outputIndex = 0,
            callId = callId,
            name = name,
            arguments = arguments
        ),
        ResponseCompletedEvent(
            ResponseObject(
                id = "response_$itemId",
                status = "completed",
                usage = usage
            )
        )
    )

    private fun anthropicBaselineToolFlow(
        callId: String,
        name: String,
        arguments: String,
        usageRound: Int
    ): Flow<MessageResponseChunk> = flowOf(
        anthropicMessageStart(
            inputTokens = usageRound * 10,
            cacheCreationInputTokens = 0,
            cacheReadInputTokens = 0
        ),
        ContentStartResponseChunk(
            index = 0,
            contentBlock = ContentBlock(
                type = ContentBlockType.TOOL_USE,
                id = callId,
                name = name,
                input = buildJsonObject {}
            )
        ),
        ContentDeltaResponseChunk(
            index = 0,
            delta = ContentBlock(type = ContentBlockType.INPUT_JSON_DELTA, partialJson = arguments)
        ),
        anthropicMessageDelta(usageRound, StopReason.TOOL_USE)
    )

    private fun googleBaselineToolFlow(
        callId: String,
        name: String,
        arguments: JsonObject,
        usage: UsageMetadata
    ): Flow<GenerateContentResponse> = flowOf(
        GenerateContentResponse(
            candidates = listOf(
                Candidate(
                    content = Content(
                        role = GoogleRole.MODEL,
                        parts = listOf(Part.functionCall(id = callId, name = name, args = arguments))
                    )
                )
            ),
            usageMetadata = usage
        )
    )

    private fun baselineProviderUsage(round: Int): ProviderUsage = ProviderUsage(
        promptTokens = round * 10,
        completionTokens = round,
        totalTokens = round * 11
    )

    private fun baselineGoogleUsage(round: Int): UsageMetadata = UsageMetadata(
        promptTokenCount = round * 10,
        candidatesTokenCount = round,
        totalTokenCount = round * 11
    )

    private fun countingToolProvider(
        delegate: ToolProvider,
        executions: IntArray
    ): ToolProvider = object : ToolProvider by delegate {
        override suspend fun execute(call: ToolCall, config: ToolLoopConfig): ToolResult {
            executions[0] += 1
            return delegate.execute(call, config)
        }

        override suspend fun execute(
            call: ToolCall,
            config: ToolLoopConfig,
            executionContext: cn.nabr.chatwithchat.data.tool.ToolExecutionContext
        ): ToolResult {
            executions[0] += 1
            return delegate.execute(call, config, executionContext)
        }
    }

    private fun chatToolRequestBreakdown(request: ChatCompletionRequest): ToolRequestBreakdown =
        chatToolRequestBreakdown(
            messages = request.messages,
            nativeToolSchemaChars = request.tools
                ?.let { tools -> NetworkClient.openAIJson.encodeToString(tools).length }
                ?: 0
        )

    private fun chatToolRequestBreakdown(
        messages: List<ChatMessage>,
        nativeToolSchemaChars: Int = 0
    ): ToolRequestBreakdown {
        val systemMessages = messages.filter { message -> message.role == OpenAIRole.SYSTEM }
        val toolMessages = messages.filter { message ->
            message.toolCalls != null || message.toolCallId != null || message.role == OpenAIRole.TOOL
        }
        val historyMessages = messages - systemMessages.toSet() - toolMessages.toSet()
        val systemText = normalizeBaselinePayload(
            systemMessages.joinToString("\n") { message ->
                message.contentText ?: message.content.filterIsInstance<OpenAITextContent>().joinToString("\n") { content -> content.text }
            }
        )
        val fallbackProtocol = systemText.substringBefore("Answer formatting within the tool JSON protocol:")
        val fallbackSchemaChars = fallbackProtocol
            .substringAfter(FALLBACK_TOOL_SCHEMA_MARKER, missingDelimiterValue = "")
            .substringBefore(FALLBACK_TOOL_SCRATCHPAD_MARKER)
            .trim()
            .length
        val fallbackToolResultChars = fallbackProtocol
            .substringAfter(FALLBACK_TOOL_SCRATCHPAD_MARKER, missingDelimiterValue = "")
            .trim()
            .length
        return ToolRequestBreakdown(
            systemChars = systemText.length,
            historyChars = historyMessages.sumOf { message ->
                NetworkClient.openAIJson.encodeToString(message).length
            },
            memoryChars = BASELINE_MEMORY_PROMPT.length.takeIf { systemText.contains(BASELINE_MEMORY_PROMPT) } ?: 0,
            toolSchemaChars = nativeToolSchemaChars.takeIf { value -> value > 0 } ?: fallbackSchemaChars,
            toolResultChars = toolMessages.sumOf { message ->
                NetworkClient.openAIJson.encodeToString(message).length
            } + fallbackToolResultChars
        )
    }

    private fun responsesToolRequestBreakdown(request: ResponsesRequest): ToolRequestBreakdown {
        val historyItems = request.input.filterIsInstance<ResponseInputMessage>()
        val toolItems = request.input.filterNot { item -> item is ResponseInputMessage }
        val systemText = normalizeBaselinePayload(request.instructions.orEmpty())
        return ToolRequestBreakdown(
            systemChars = systemText.length,
            historyChars = historyItems.sumOf { item -> NetworkClient.openAIJson.encodeToString(item).length },
            memoryChars = BASELINE_MEMORY_PROMPT.length.takeIf { systemText.contains(BASELINE_MEMORY_PROMPT) } ?: 0,
            toolSchemaChars = request.tools
                ?.let { tools -> NetworkClient.openAIJson.encodeToString(tools).length }
                ?: 0,
            toolResultChars = toolItems.sumOf { item -> NetworkClient.openAIJson.encodeToString(item).length }
        )
    }

    private fun anthropicToolRequestBreakdown(request: MessageRequest): ToolRequestBreakdown {
        val toolMessages = request.messages.filter { message ->
            message.content.any { content -> content is ToolUseContent || content is ToolResultContent }
        }
        val historyMessages = request.messages - toolMessages.toSet()
        val systemText = normalizeBaselinePayload(request.systemPrompt.orEmpty())
        return ToolRequestBreakdown(
            systemChars = systemText.length,
            historyChars = historyMessages.sumOf { message -> NetworkClient.json.encodeToString(message).length },
            memoryChars = BASELINE_MEMORY_PROMPT.length.takeIf { systemText.contains(BASELINE_MEMORY_PROMPT) } ?: 0,
            toolSchemaChars = request.tools?.let { tools -> NetworkClient.json.encodeToString(tools).length } ?: 0,
            toolResultChars = toolMessages.sumOf { message -> NetworkClient.json.encodeToString(message).length }
        )
    }

    private fun googleToolRequestBreakdown(request: GenerateContentRequest): ToolRequestBreakdown {
        val toolContents = request.contents.filter { content ->
            content.parts.any { part -> part.functionCall != null || part.functionResponse != null }
        }
        val historyContents = request.contents - toolContents.toSet()
        val systemText = normalizeBaselinePayload(
            request.systemInstruction
                ?.parts
                .orEmpty()
                .mapNotNull { part -> part.text }
                .joinToString("\n")
        )
        return ToolRequestBreakdown(
            systemChars = systemText.length,
            historyChars = historyContents.sumOf { content -> NetworkClient.json.encodeToString(content).length },
            memoryChars = BASELINE_MEMORY_PROMPT.length.takeIf { systemText.contains(BASELINE_MEMORY_PROMPT) } ?: 0,
            toolSchemaChars = request.tools?.let { tools -> NetworkClient.json.encodeToString(tools).length } ?: 0,
            toolResultChars = toolContents.sumOf { content -> NetworkClient.json.encodeToString(content).length }
        )
    }

    private fun toolRequestBaselineRow(
        name: String,
        platform: PlatformV2,
        payloads: List<String>,
        breakdowns: List<ToolRequestBreakdown>,
        advertisedToolCounts: List<Int>,
        toolExecutions: Int,
        states: List<ApiState>
    ): ToolRequestBaselineRow {
        val normalizedPayloads = payloads.map(::normalizeBaselinePayload)
        val usage = states.filterIsInstance<ApiState.UsageUpdated>().single().usage
        return ToolRequestBaselineRow(
            name = name,
            modelRequests = normalizedPayloads.size,
            toolExecutions = toolExecutions,
            serializedChars = normalizedPayloads.map(String::length),
            estimatedInputTokens = normalizedPayloads.map { payload ->
                TokenUsageEstimator.estimateText(payload, platform.model, platform.compatibleType)
            },
            breakdowns = breakdowns,
            advertisedToolCounts = advertisedToolCounts,
            candidateOccurrences = normalizedPayloads.sumOf { payload ->
                payload.windowed(BASELINE_STICKER_ID.length).count { value -> value == BASELINE_STICKER_ID }
            },
            usage = BaselineUsage(
                inputTokens = usage.inputTokens,
                outputTokens = usage.outputTokens,
                totalTokens = usage.totalTokens,
                toolInputTokens = usage.toolInputTokens,
                toolOutputTokens = usage.toolOutputTokens,
                toolTotalTokens = usage.toolTotalTokens,
                isEstimated = usage.isEstimated,
                details = usage.details.size
            ),
            stickerPresentations = states.filterIsInstance<ApiState.StickerAdded>().size
        )
    }

    // Normalize the per-turn date, device clock and zone; compare the remaining request verbatim.
    private fun normalizeBaselinePayload(value: String): String = BASELINE_RUNTIME_DATE_TIME_REGEX.replace(
        value,
        "2000-01-01 星期六（Asia/Shanghai）"
    )

    private fun systemText(openAIAPI: RecordingOpenAIAPI): String = openAIAPI.lastChatCompletionRequest
        ?.systemText()
        .orEmpty()

    private fun assertRichAnswerGuidanceOnce(systemPrompt: String) {
        assertEquals("each user-answer-capable request needs one rich catalog", 1, systemPrompt.split(RichContentPromptBuilder().build().trim()).size - 1)
        assertFalse("interactive components must not be advertised", systemPrompt.contains("<ui-button"))
        assertFalse("interactive components must not be advertised", systemPrompt.contains("<ui-slider"))
    }

    private fun ChatCompletionRequest.systemText(): String = messages
        .firstOrNull()
        ?.content
        ?.filterIsInstance<OpenAITextContent>()
        ?.firstOrNull()
        ?.text
        .orEmpty()

    /** Every text part of the system message, since per-round instructions arrive as extra parts. */
    private fun ChatCompletionRequest.allSystemText(): String = messages
        .firstOrNull()
        ?.content
        ?.filterIsInstance<OpenAITextContent>()
        ?.joinToString(separator = "\n") { part -> part.text }
        .orEmpty()

    private fun List<ChatMessage>.systemText(): String =
        firstOrNull()
            ?.content
            ?.filterIsInstance<OpenAITextContent>()
            ?.firstOrNull()
            ?.text
            .orEmpty()

    private fun webSearchResult() = WebSearchResult(
        title = "Example Source",
        url = "https://example.com/source",
        snippet = "Example search snippet",
        source = "searxng"
    )

    private fun sourceProvider(
        definition: ToolDefinition,
        url: String,
        discovery: ToolDiscoveryMetadata = ToolDiscoveryMetadata()
    ): ToolProvider = object : ToolProvider {
        override val definition: ToolDefinition = definition
        override val discoveryMetadata: ToolDiscoveryMetadata = discovery
        override val securityPolicy: ToolSecurityPolicy = ToolSecurityPolicy.ReadOnlyPublic

        override suspend fun execute(call: ToolCall, config: ToolLoopConfig): ToolResult = ToolResult(
            callId = call.id,
            name = call.name,
            content = "Source result",
            sources = listOf(ToolSource.PublicUrl(title = call.name, url = url))
        )
    }

    private fun noOpToolProvider(
        definition: ToolDefinition,
        content: String = "ok",
        metadata: Map<String, String> = emptyMap(),
        discovery: ToolDiscoveryMetadata = ToolDiscoveryMetadata(),
        structuredContent: JsonObject? = null,
        onExecute: () -> Unit = {}
    ): ToolProvider = object : ToolProvider {
        override val definition: ToolDefinition = definition
        override val discoveryMetadata: ToolDiscoveryMetadata = discovery
        override val securityPolicy: ToolSecurityPolicy = ToolSecurityPolicy.ReadOnlyPrivate

        override suspend fun execute(call: ToolCall, config: ToolLoopConfig): ToolResult {
            onExecute()
            return ToolResult(
                callId = call.id,
                name = call.name,
                content = content,
                metadata = metadata,
                structuredContent = structuredContent
            )
        }
    }

    private class BaselineStickerRepository : StickerRepository {
        override fun observeCatalog(): Flow<List<StickerCatalogItem>> = flowOf(emptyList())

        override suspend fun ensureInitialized() = Unit

        override suspend fun importStaticImages(uris: List<Uri>): StickerImportBatchResult =
            StickerImportBatchResult(imported = emptyList(), rejected = emptyList())

        override suspend fun updateCustomItem(stickerId: String, metadata: StickerItemMetadata): Boolean = false

        override suspend fun setCustomItemEnabled(stickerId: String, enabled: Boolean): Boolean = false

        override suspend fun deleteCustomItem(stickerId: String): Boolean = false

        override suspend fun searchEnabledStatic(query: String, limit: Int): List<StickerSearchCandidate> = listOf(
            StickerSearchCandidate(
                stickerId = BASELINE_STICKER_ID,
                title = "Crying cat",
                altText = "A crying cat reaction",
                tags = listOf("sad")
            )
        ).take(limit)

        override suspend fun resolveEnabledStatic(stickerId: String, instanceId: String): StickerResolution =
            if (stickerId == BASELINE_STICKER_ID) {
                StickerResolution.Success(
                    StickerPresentationArtifact(
                        instanceId = instanceId,
                        stickerId = stickerId,
                        assetKey = "baseline-sticker-asset",
                        altText = "A crying cat reaction"
                    )
                )
            } else {
                StickerResolution.Unavailable("sticker_not_found")
            }

        override suspend fun openAsset(assetKey: String): InputStream? = null
    }

    private fun settingRepository(
        webSearchMode: WebSearchMode,
        toolCallingMode: ToolCallingMode = ToolCallingMode.Off,
        webSearchBaseUrl: String = if (webSearchMode == WebSearchMode.Off) "" else "https://search.example",
        disabledToolNames: Set<String> = emptySet(),
        enabledOptInToolNames: Set<String> = emptySet(),
        disabledToolNamesFailure: Throwable? = null,
        memoryEnabled: Boolean = false
    ): SettingRepository {
        val handler = InvocationHandler { _, method, _ ->
            when (method.name) {
                "fetchToolCallingMode" -> toolCallingMode
                "updateToolCallingMode" -> Unit
                "fetchDisabledToolNames" -> disabledToolNamesFailure?.let { throwable -> throw throwable } ?: disabledToolNames
                "fetchToolEnablementOverrides" -> {
                    disabledToolNamesFailure?.let { throwable -> throw throwable }
                    ToolEnablementOverrides(
                        enabledToolNames = ToolDefinition.BuiltIns
                            .map { definition -> definition.name }
                            .toSet()
                            .minus(OPT_IN_BUILT_IN_TOOL_NAMES)
                            .plus(enabledOptInToolNames)
                            .minus(disabledToolNames),
                        disabledToolNames = disabledToolNames
                    )
                }
                "updateToolEnabled" -> Unit
                "fetchWebSearchMode" -> webSearchMode
                "updateWebSearchMode" -> Unit
                "fetchWebSearchSearxngBaseUrl" -> webSearchBaseUrl
                "updateWebSearchSearxngBaseUrl" -> Unit
                "fetchWebSearchBackend" -> WebSearchBackend.Searxng
                "updateWebSearchBackend" -> Unit
                "fetchWebSearchAnySearchApiKey" -> ""
                "updateWebSearchAnySearchApiKey" -> Unit
                // 接口里带默认体的方法在 Proxy 下也会走到这里，而 defaultReturnValue 对 Boolean 之外的
                // 派生结论帮不上忙，所以按 SearXNG 那一支自己算一遍。
                "isWebSearchBackendConfigured" -> webSearchBaseUrl.isNotBlank()
                "fetchMemoryEnabled" -> memoryEnabled
                else -> defaultReturnValue(method.returnType)
            }
        }

        return Proxy.newProxyInstance(
            SettingRepository::class.java.classLoader,
            arrayOf(SettingRepository::class.java),
            handler
        ) as SettingRepository
    }

    private fun toolLoopOrchestrator(
        webSearchRepository: WebSearchRepository,
        config: ToolLoopConfig = ToolLoopConfig.Default
    ): ToolLoopOrchestrator =
        ToolLoopOrchestrator(
            ToolExecutor(
                BuiltInTools(
                    webSearchRepository = webSearchRepository,
                    webPageExtractor = WebPageExtractor()
                ).registry()
            ),
            config = config
        )

    private fun chatCompletionFlow(
        content: String,
        usage: ProviderUsage? = null,
        reasoningContent: String? = null
    ): Flow<ChatCompletionChunk> = flowOf(
        ChatCompletionChunk(
            choices = listOf(
                Choice(
                    index = 0,
                    delta = Delta(content = content, reasoningContent = reasoningContent)
                )
            )
        ),
        *usage?.let { providerUsage -> arrayOf(ChatCompletionChunk(usage = providerUsage)) }.orEmpty()
    )

    /**
     * A round that writes its tool call into the text channel instead of the tool_calls field — what a relay
     * produces when it cannot parse its model's native call tokens back into structured calls.
     */
    private fun proseToolCallFlow(
        visibleText: String? = null,
        finishReason: String? = null
    ): Flow<ChatCompletionChunk> = flowOf(
        *visibleText
            ?.let { text ->
                arrayOf(ChatCompletionChunk(choices = listOf(Choice(index = 0, delta = Delta(content = text)))))
            }
            .orEmpty(),
        ChatCompletionChunk(
            choices = listOf(
                Choice(
                    index = 0,
                    delta = Delta(
                        content = "<||DSML||tool_calls> <||DSML||invoke name=\"mcp_github_get_file_contents\">"
                    ),
                    finishReason = finishReason
                )
            )
        )
    )

    private fun chatToolCallFlow(
        callId: String,
        name: String,
        arguments: String,
        usage: ProviderUsage? = null,
        reasoningContent: String? = null,
        content: String? = null
    ): Flow<ChatCompletionChunk> = flowOf(
        ChatCompletionChunk(
            choices = listOf(
                Choice(
                    index = 0,
                    delta = Delta(
                        content = content,
                        reasoningContent = reasoningContent,
                        toolCalls = listOf(
                            ChatCompletionToolCallDelta(
                                index = 0,
                                id = callId,
                                type = "function",
                                function = ChatCompletionFunctionCallDelta(
                                    name = name,
                                    arguments = arguments
                                )
                            )
                        )
                    ),
                    finishReason = "tool_calls"
                )
            )
        ),
        *usage?.let { providerUsage -> arrayOf(ChatCompletionChunk(usage = providerUsage)) }.orEmpty()
    )

    private fun responseTextFlow(
        content: String,
        usage: ProviderUsage?
    ): Flow<ResponsesStreamEvent> = flowOf(
        OutputTextDeltaEvent(
            itemId = "message_1",
            outputIndex = 0,
            contentIndex = 0,
            delta = content
        ),
        *usage?.let { providerUsage ->
            arrayOf(
                ResponseCompletedEvent(
                    ResponseObject(
                        id = "response_1",
                        status = "completed",
                        usage = providerUsage
                    )
                )
            )
        }.orEmpty()
    )

    private fun responseToolCallFlow(usage: ProviderUsage?): Flow<ResponsesStreamEvent> = flowOf(
        FunctionCallArgumentsDoneEvent(
            itemId = "function_1",
            outputIndex = 0,
            callId = "call_1",
            name = ToolDefinition.CurrentDateTime.name,
            arguments = "{}"
        ),
        *usage?.let { providerUsage ->
            arrayOf(
                ResponseCompletedEvent(
                    ResponseObject(
                        id = "response_1",
                        status = "completed",
                        usage = providerUsage
                    )
                )
            )
        }.orEmpty()
    )

    private fun anthropicTextFlow(
        content: String,
        inputTokens: Int,
        cacheCreationInputTokens: Int,
        cacheReadInputTokens: Int,
        outputTokens: Int,
        includeProviderUsage: Boolean
    ): Flow<MessageResponseChunk> {
        val chunks = mutableListOf<MessageResponseChunk>()
        if (includeProviderUsage) {
            chunks += anthropicMessageStart(
                inputTokens = inputTokens,
                cacheCreationInputTokens = cacheCreationInputTokens,
                cacheReadInputTokens = cacheReadInputTokens
            )
        }
        chunks += ContentDeltaResponseChunk(
            index = 0,
            delta = ContentBlock(
                type = ContentBlockType.DELTA,
                text = content
            )
        )
        if (includeProviderUsage) {
            chunks += anthropicMessageDelta(outputTokens, StopReason.END_TURN)
        }
        return flowOf(*chunks.toTypedArray())
    }

    private fun anthropicToolCallFlow(
        inputTokens: Int,
        cacheCreationInputTokens: Int,
        cacheReadInputTokens: Int,
        outputTokens: Int,
        includeProviderUsage: Boolean
    ): Flow<MessageResponseChunk> {
        val chunks = mutableListOf<MessageResponseChunk>()
        if (includeProviderUsage) {
            chunks += anthropicMessageStart(
                inputTokens = inputTokens,
                cacheCreationInputTokens = cacheCreationInputTokens,
                cacheReadInputTokens = cacheReadInputTokens
            )
        }
        chunks += ContentStartResponseChunk(
            index = 0,
            contentBlock = ContentBlock(
                type = ContentBlockType.TOOL_USE,
                id = "toolu_1",
                name = ToolDefinition.CurrentDateTime.name,
                input = buildJsonObject {}
            )
        )
        if (includeProviderUsage) {
            chunks += anthropicMessageDelta(outputTokens, StopReason.TOOL_USE)
        }
        return flowOf(*chunks.toTypedArray())
    }

    private fun anthropicMessageStart(
        inputTokens: Int,
        cacheCreationInputTokens: Int,
        cacheReadInputTokens: Int
    ): MessageStartResponseChunk = MessageStartResponseChunk(
        message = MessageResponse(
            id = "message_1",
            content = emptyList(),
            model = "claude-sonnet",
            usage = Usage(
                inputTokens = inputTokens,
                cacheCreationInputTokens = cacheCreationInputTokens,
                cacheReadInputTokens = cacheReadInputTokens,
                outputTokens = 0
            )
        )
    )

    private fun anthropicMessageDelta(
        outputTokens: Int,
        stopReason: StopReason
    ): MessageDeltaResponseChunk = MessageDeltaResponseChunk(
        delta = StopReasonDelta(stopReason = stopReason),
        usage = UsageDelta(outputTokens = outputTokens)
    )

    private fun googleTextFlow(
        content: String,
        usage: UsageMetadata?
    ): Flow<GenerateContentResponse> = flowOf(
        GenerateContentResponse(
            candidates = listOf(
                Candidate(
                    content = Content(
                        role = GoogleRole.MODEL,
                        parts = listOf(Part.text(content))
                    )
                )
            ),
            usageMetadata = usage
        )
    )

    private fun googleToolCallFlow(usage: UsageMetadata?): Flow<GenerateContentResponse> = flowOf(
        GenerateContentResponse(
            candidates = listOf(
                Candidate(
                    content = Content(
                        role = GoogleRole.MODEL,
                        parts = listOf(
                            Part.functionCall(
                                id = "function_1",
                                name = ToolDefinition.CurrentDateTime.name,
                                args = buildJsonObject {}
                            )
                        )
                    )
                )
            ),
            usageMetadata = usage
        )
    )

    private fun groqCompletionFlow(
        content: String,
        usage: ProviderUsage?
    ): Flow<GroqChatCompletionChunk> = flowOf(
        GroqChatCompletionChunk(
            choices = listOf(
                GroqChoice(
                    index = 0,
                    delta = GroqDelta(content = content)
                )
            )
        ),
        *usage?.let { providerUsage -> arrayOf(GroqChatCompletionChunk(usage = providerUsage)) }.orEmpty()
    )

    private fun directAnswerProtocol(): String = """{"type":"final_answer","content":"Direct answer"}"""

    private fun toolCallProtocol(): String =
        """{"type":"tool_calls","tool_calls":[{"id":"call_1","name":"current_datetime","arguments":{}}]}"""

    @Suppress("UNCHECKED_CAST")
    private inline fun <reified T> proxy(): T {
        val handler = InvocationHandler { _, method, _ ->
            defaultReturnValue(method.returnType)
        }

        return Proxy.newProxyInstance(
            T::class.java.classLoader,
            arrayOf(T::class.java),
            handler
        ) as T
    }

    @Suppress("UNCHECKED_CAST")
    private fun recordingMemoryTurnBatchDao(onCompactionCheck: () -> Unit): MemoryTurnBatchDao {
        val handler = InvocationHandler { _, method, _ ->
            when (method.name) {
                "getUnclaimedTurnsThrough" -> {
                    onCompactionCheck()
                    emptyList<Any>()
                }
                else -> defaultReturnValue(method.returnType)
            }
        }
        return Proxy.newProxyInstance(
            MemoryTurnBatchDao::class.java.classLoader,
            arrayOf(MemoryTurnBatchDao::class.java),
            handler
        ) as MemoryTurnBatchDao
    }

    private fun defaultReturnValue(returnType: Class<*>): Any? = when (returnType) {
        Boolean::class.javaPrimitiveType -> false
        Int::class.javaPrimitiveType -> 0
        Long::class.javaPrimitiveType -> 0L
        Float::class.javaPrimitiveType -> 0f
        Double::class.javaPrimitiveType -> 0.0
        Unit::class.java -> Unit
        Void.TYPE -> null
        else -> null
    }

    private class RecordingWebSearchRepository(
        private val result: Result<List<WebSearchResult>> = Result.success(emptyList())
    ) : WebSearchRepository {
        val queries = mutableListOf<String>()
        val limits = mutableListOf<Int>()

        override suspend fun search(query: String, limit: Int): Result<List<WebSearchResult>> {
            queries += query
            limits += limit
            return result
        }
    }

    private class FakeGroqAPI(
        private val chunks: Flow<GroqChatCompletionChunk> = emptyFlow(),
        private val responses: MutableList<Flow<GroqChatCompletionChunk>> = mutableListOf()
    ) : GroqAPI {
        var streamCalls = 0
        var lastRequest: GroqChatCompletionRequest? = null
        val requests = mutableListOf<GroqChatCompletionRequest>()

        override fun streamChatCompletion(
            request: GroqChatCompletionRequest,
            timeoutSeconds: Int,
            endpoint: ProviderEndpoint
        ): Flow<GroqChatCompletionChunk> {
            streamCalls += 1
            lastRequest = request
            requests += request
            return if (responses.isNotEmpty()) {
                responses.removeAt(0)
            } else {
                chunks
            }
        }
    }

    private class RecordingOpenAIAPI(
        private val chatCompletionResponses: MutableList<Flow<ChatCompletionChunk>> = mutableListOf(emptyFlow()),
        private val responsesResponses: MutableList<Flow<ResponsesStreamEvent>> = mutableListOf(emptyFlow())
    ) : OpenAIAPI {
        var streamChatCompletionCalls = 0
        var streamResponsesCalls = 0
        var uploadFileCalls = 0
        var lastChatCompletionRequest: ChatCompletionRequest? = null
        var lastResponsesRequest: ResponsesRequest? = null
        val chatCompletionRequests = mutableListOf<ChatCompletionRequest>()
        val responsesRequests = mutableListOf<ResponsesRequest>()
        val endpoints = mutableListOf<ProviderEndpoint>()

        override fun streamChatCompletion(request: ChatCompletionRequest, timeoutSeconds: Int, endpoint: ProviderEndpoint): Flow<ChatCompletionChunk> {
            streamChatCompletionCalls += 1
            lastChatCompletionRequest = request
            chatCompletionRequests += request
            endpoints += endpoint
            return if (chatCompletionResponses.isNotEmpty()) {
                chatCompletionResponses.removeAt(0)
            } else {
                emptyFlow()
            }
        }

        override fun streamResponses(request: ResponsesRequest, timeoutSeconds: Int, endpoint: ProviderEndpoint): Flow<ResponsesStreamEvent> {
            streamResponsesCalls += 1
            lastResponsesRequest = request
            responsesRequests += request
            endpoints += endpoint
            return if (responsesResponses.isNotEmpty()) {
                responsesResponses.removeAt(0)
            } else {
                emptyFlow()
            }
        }

        override suspend fun compactResponses(
            request: ResponsesCompactRequest,
            timeoutSeconds: Int,
            endpoint: ProviderEndpoint
        ): ResponsesCompactResult = error("Not used")

        override suspend fun uploadFile(
            filePath: String,
            fileName: String,
            mimeType: String,
            endpoint: ProviderEndpoint
        ): UploadedProviderFile {
            uploadFileCalls += 1
            return UploadedProviderFile(id = "file-uploaded", mimeType = mimeType)
        }

        override suspend fun isFileAvailable(fileId: String, endpoint: ProviderEndpoint): Boolean = false
    }

    private class RecordingAnthropicAPI(
        private val responses: MutableList<Flow<MessageResponseChunk>> = mutableListOf(emptyFlow())
    ) : AnthropicAPI {
        var streamCalls = 0
        var uploadFileCalls = 0
        val requests = mutableListOf<MessageRequest>()

        override fun streamChatMessage(messageRequest: MessageRequest, timeoutSeconds: Int, endpoint: ProviderEndpoint): Flow<MessageResponseChunk> {
            streamCalls += 1
            requests += messageRequest
            return if (responses.isNotEmpty()) {
                responses.removeAt(0)
            } else {
                emptyFlow()
            }
        }

        override suspend fun uploadFile(
            filePath: String,
            fileName: String,
            mimeType: String,
            endpoint: ProviderEndpoint
        ): UploadedProviderFile {
            uploadFileCalls += 1
            return UploadedProviderFile(id = "anthropic-file", mimeType = mimeType)
        }

        override suspend fun isFileAvailable(fileId: String, endpoint: ProviderEndpoint): Boolean = false
    }

    private class RecordingGoogleAPI(
        private val responses: MutableList<Flow<GenerateContentResponse>> = mutableListOf(emptyFlow())
    ) : GoogleAPI {
        var streamCalls = 0
        var uploadFileCalls = 0
        val requests = mutableListOf<GenerateContentRequest>()

        override fun streamGenerateContent(
            request: GenerateContentRequest,
            model: String,
            timeoutSeconds: Int,
            endpoint: ProviderEndpoint
        ): Flow<GenerateContentResponse> {
            streamCalls += 1
            requests += request
            return if (responses.isNotEmpty()) {
                responses.removeAt(0)
            } else {
                emptyFlow()
            }
        }

        override suspend fun uploadFile(
            filePath: String,
            fileName: String,
            mimeType: String,
            endpoint: ProviderEndpoint
        ): UploadedProviderFile {
            uploadFileCalls += 1
            return UploadedProviderFile(id = "google-file", mimeType = mimeType)
        }

        override suspend fun isFileAvailable(fileName: String, endpoint: ProviderEndpoint): Boolean = false
    }
}
