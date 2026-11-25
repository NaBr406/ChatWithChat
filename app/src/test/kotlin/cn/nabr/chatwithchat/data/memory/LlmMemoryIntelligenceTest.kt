package cn.nabr.chatwithchat.data.memory

import cn.nabr.chatwithchat.data.database.entity.PlatformV2
import cn.nabr.chatwithchat.data.dto.ProviderUsage
import cn.nabr.chatwithchat.data.dto.anthropic.response.ContentBlock
import cn.nabr.chatwithchat.data.dto.anthropic.response.ContentBlockType
import cn.nabr.chatwithchat.data.dto.anthropic.response.ContentDeltaResponseChunk
import cn.nabr.chatwithchat.data.dto.google.common.Content
import cn.nabr.chatwithchat.data.dto.google.common.Part
import cn.nabr.chatwithchat.data.dto.google.response.Candidate
import cn.nabr.chatwithchat.data.dto.google.response.GenerateContentResponse
import cn.nabr.chatwithchat.data.dto.openai.common.TextContent as OpenAiTextContent
import cn.nabr.chatwithchat.data.dto.openai.request.ChatCompletionRequest
import cn.nabr.chatwithchat.data.dto.openai.request.ResponsesCompactRequest
import cn.nabr.chatwithchat.data.dto.openai.request.ResponsesRequest
import cn.nabr.chatwithchat.data.dto.openai.response.ChatCompletionChunk
import cn.nabr.chatwithchat.data.dto.openai.response.Choice
import cn.nabr.chatwithchat.data.dto.openai.response.Delta
import cn.nabr.chatwithchat.data.dto.openai.response.ErrorDetail
import cn.nabr.chatwithchat.data.dto.openai.response.OutputTextDeltaEvent
import cn.nabr.chatwithchat.data.dto.openai.response.ResponsesCompactResult
import cn.nabr.chatwithchat.data.dto.openai.response.ResponsesStreamEvent
import cn.nabr.chatwithchat.data.model.ClientType
import cn.nabr.chatwithchat.data.network.AnthropicAPI
import cn.nabr.chatwithchat.data.network.GoogleAPI
import cn.nabr.chatwithchat.data.network.OpenAIAPI
import cn.nabr.chatwithchat.data.network.ProviderEndpoint
import cn.nabr.chatwithchat.data.network.UploadedProviderFile
import java.net.SocketTimeoutException
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LlmMemoryIntelligenceTest {

    @Test
    fun `external memory import uses strict rewrite protocol`() = runBlocking {
        val openAIAPI = RecordingOpenAIAPI(
            chatChunks = chatChunks(
                """{"operations":[{"action":"create","text":"用户偏好简洁回答。","type":"communication_style","sensitivity":"normal","source":"explicit_user_statement","canonicalKey":"communication.response_style","scope":"general","recallState":"query","reason":"稳定偏好"}]}"""
            )
        )
        val intelligence = intelligence(openAIAPI = openAIAPI)

        val result = intelligence.rewriteImportedMemory(
            request = MemoryImportRequest(
                importedText = "我喜欢简洁的回答",
                existingMemories = emptyList()
            ),
            resolvedPlatform = platform(ClientType.OPENROUTER, "model")
        )

        assertEquals(1, result?.operations?.size)
        assertEquals(MemoryImportAction.CREATE, result?.operations?.single()?.action)
        assertEquals("communication.response_style", result?.operations?.single()?.canonicalKey)
        assertTrue(checkNotNull(openAIAPI.lastSystemPrompt).contains("外部记忆资料"))
        assertNull(checkNotNull(openAIAPI.lastChatRequest).maxTokens)
    }

    @Test
    fun `memory generation prompts enforce conservative quality gates and retirement contract`() = runBlocking {
        val openAIAPI = RecordingOpenAIAPI(chatChunks = chatChunks(EMPTY_PROPOSAL_JSON))
        val intelligence = intelligence(openAIAPI = openAIAPI)
        val platform = platform(ClientType.OPENROUTER, "model")

        intelligence.consolidateMemoryBatch(batchRequest(), platform)
        val batchPrompt = checkNotNull(openAIAPI.lastSystemPrompt)
        assertTrue(batchPrompt.contains("Default to ignore"))
        assertTrue(batchPrompt.contains("future utility"))
        assertTrue(batchPrompt.contains("one isolated assistant inference", ignoreCase = true))
        assertTrue(batchPrompt.contains("current task progress"))
        assertTrue(batchPrompt.contains("application tool-calling policy"))
        assertTrue(batchPrompt.contains("single addressing bundle"))
        assertTrue(batchPrompt.contains("must not drop the other side"))
        assertTrue(batchPrompt.contains("specific model version, price, or news item"))
        assertTrue(batchPrompt.contains("actual event with a durable consequence"))
        assertTrue(batchPrompt.contains("user_confirmed lowers the evidence bar"))

        intelligence.distillDailyMemory(dailyRequest(), platform)
        val dailyPrompt = checkNotNull(openAIAPI.lastSystemPrompt)
        assertTrue(dailyPrompt.contains("Default to ignore"))
        assertTrue(dailyPrompt.contains("repeated independent evidence"))
        assertTrue(dailyPrompt.contains("current debugging"))
        assertTrue(dailyPrompt.contains("historical context stays daily", ignoreCase = true))
        assertTrue(dailyPrompt.contains("specific version, price, or news item"))
        assertTrue(dailyPrompt.contains("actual event with a durable consequence"))
        assertTrue(dailyPrompt.contains("user_confirmed may lower the evidence bar"))

        intelligence.consolidateLongTermMemory(longTermRequest(), platform)
        val longTermPrompt = checkNotNull(openAIAPI.lastSystemPrompt)
        assertTrue(longTermPrompt.contains("\"action\":\"canonicalize|retire\""))
        assertTrue(longTermPrompt.contains("Include only decisions that change memory"))
        assertTrue(longTermPrompt.contains("{\"decisions\":[]} when no entry should change"))
        assertTrue(longTermPrompt.contains("recoverable corpus-quality action"))
        assertTrue(longTermPrompt.contains("singleton decision"))
        assertTrue(longTermPrompt.contains("do not invent a supersession target"))
        assertTrue(longTermPrompt.contains("one addressing bundle"))
        assertTrue(longTermPrompt.contains("model version, price, or news item"))
        assertTrue(longTermPrompt.contains("opinion or stance typed important_event"))
    }

    @Test
    fun `memory model requests render timestamps as local dates`() = runBlocking {
        val openAIAPI = RecordingOpenAIAPI(chatChunks = chatChunks(EMPTY_PROPOSAL_JSON))
        val intelligence = intelligence(openAIAPI = openAIAPI, clock = FIXED_CLOCK)
        val batchBase = batchRequest()
        val batch = batchBase.copy(
            turns = batchBase.turns.map { turn ->
                turn.copy(completedAt = epoch("2026-08-29T16:00:00Z"))
            },
            existingMemories = listOf(
                MemoryBatchExistingMemory(
                    id = "memory-1",
                    sourcePath = MemoryFilePaths.LONG_TERM_MEMORY_FILE_NAME,
                    text = "Prefers concise answers.",
                    type = "communication_style",
                    sensitivity = MemorySensitivity.NORMAL,
                    source = MemorySource.EXPLICIT_USER_STATEMENT,
                    updatedAt = epoch("2026-08-28T16:00:00Z"),
                    createdAt = epoch("2026-08-27T16:00:00Z"),
                    lastObservedAt = epoch("2026-08-29T16:00:00Z"),
                    canonicalKey = "communication.response_style",
                    scope = MemoryScope.GENERAL
                )
            )
        )

        intelligence.consolidateMemoryBatch(batch, platform(ClientType.OPENROUTER, "model"))
        val batchPayload = checkNotNull(openAIAPI.lastChatRequest)
            .messages[1]
            .content
            .filterIsInstance<OpenAiTextContent>()
            .single()
            .text
        assertTrue(batchPayload.contains("\"completedAt\":\"2026-08-30\""))
        assertTrue(batchPayload.contains("\"createdAt\":\"2026-08-28\""))
        assertTrue(batchPayload.contains("\"updatedAt\":\"2026-08-29\""))
        assertTrue(batchPayload.contains("\"lastObservedAt\":\"2026-08-30\""))
        assertTrue(batchPayload.contains("\"canonicalKey\":\"communication.response_style\""))
        assertTrue(batchPayload.contains("\"scope\":\"general\""))
        assertTrue(!batchPayload.contains("\"completedAt\":178"))
        assertTrue(checkNotNull(openAIAPI.lastSystemPrompt).contains("Current local date: 2026-08-30 (Asia/Shanghai)."))

        val dailyBase = dailyRequest()
        intelligence.distillDailyMemory(
            dailyBase.copy(
                createdAt = epoch("2026-08-30T00:30:00Z"),
                dailyEvidence = dailyBase.dailyEvidence.map { evidence ->
                    evidence.copy(
                        createdAt = epoch("2026-08-26T16:00:00Z"),
                        updatedAt = epoch("2026-08-29T16:00:00Z"),
                        lastObservedAt = epoch("2026-08-29T16:00:00Z")
                    )
                }
            ),
            platform(ClientType.OPENROUTER, "model")
        )
        val dailyPayload = checkNotNull(openAIAPI.lastChatRequest)
            .messages[1]
            .content
            .filterIsInstance<OpenAiTextContent>()
            .single()
            .text
        assertTrue(dailyPayload.contains("\"createdAt\":\"2026-08-27\""))
        assertTrue(dailyPayload.contains("\"updatedAt\":\"2026-08-30\""))
        assertTrue(dailyPayload.contains("\"lastObservedAt\":\"2026-08-30\""))

        val longTermBase = longTermRequest()
        intelligence.consolidateLongTermMemory(
            longTermBase.copy(
                candidateGroups = longTermBase.candidateGroups.map { group ->
                    group.copy(
                        entries = group.entries.map { entry ->
                            entry.copy(lastObservedAt = epoch("2026-08-29T16:00:00Z"))
                        }
                    )
                }
            ),
            platform(ClientType.OPENROUTER, "model")
        )
        val longTermPayload = checkNotNull(openAIAPI.lastChatRequest)
            .messages[1]
            .content
            .filterIsInstance<OpenAiTextContent>()
            .single()
            .text
        assertTrue(longTermPayload.contains("\"lastObservedAt\":\"2026-08-30\""))
    }

    @Test
    fun `openai memory platform uses responses api for batch consolidation`() = runBlocking {
        val resolvedPlatform = platform(ClientType.OPENAI, "gpt-5", reasoning = true)
        val openAIAPI = RecordingOpenAIAPI(
            responseEvents = flowOf(
                OutputTextDeltaEvent(
                    itemId = "item",
                    outputIndex = 0,
                    contentIndex = 0,
                    delta = EMPTY_PROPOSAL_JSON
                )
            )
        )
        val intelligence = intelligence(
            openAIAPI = openAIAPI
        )

        val result = intelligence.consolidateMemoryBatch(batchRequest(), resolvedPlatform)

        assertEquals(0, result?.operations?.size)
        assertEquals(1, openAIAPI.streamResponsesCalls)
        assertEquals(0, openAIAPI.streamChatCompletionCalls)
        assertNull(openAIAPI.lastResponsesRequest?.temperature)
        assertNull(openAIAPI.lastResponsesRequest?.topP)
        assertEquals("low", openAIAPI.lastResponsesRequest?.reasoning?.effort)
        assertNull(openAIAPI.lastResponsesRequest?.maxOutputTokens)
        assertEquals(120, openAIAPI.lastResponsesTimeoutSeconds)
    }

    @Test
    fun `openai compatible platform uses deterministic batch sampling`() = runBlocking {
        val resolvedPlatform = platform(ClientType.OPENROUTER, "openai/gpt-4o")
        val openAIAPI = RecordingOpenAIAPI(chatChunks = chatChunks(EMPTY_PROPOSAL_JSON))
        val intelligence = intelligence(
            openAIAPI = openAIAPI
        )

        intelligence.consolidateMemoryBatch(batchRequest(), resolvedPlatform)

        assertEquals(1, openAIAPI.streamChatCompletionCalls)
        assertEquals(0f, openAIAPI.lastChatRequest?.temperature)
        assertEquals(1f, openAIAPI.lastChatRequest?.topP)
        assertNull(openAIAPI.lastChatRequest?.maxTokens)
        assertEquals(120, openAIAPI.lastChatTimeoutSeconds)
    }

    @Test
    fun `custom compatible platform does not receive openai reasoning-only fields`() = runBlocking {
        val openAIAPI = RecordingOpenAIAPI(chatChunks = chatChunks(EMPTY_PROPOSAL_JSON))
        val intelligence = intelligence(openAIAPI = openAIAPI)

        intelligence.consolidateMemoryBatch(
            batchRequest(),
            resolvedPlatform = platform(ClientType.CUSTOM, "compatible-model", reasoning = true)
        )

        assertEquals(0f, openAIAPI.lastChatRequest?.temperature)
        assertEquals(1f, openAIAPI.lastChatRequest?.topP)
        assertNull(openAIAPI.lastChatRequest?.maxTokens)
        assertNull(openAIAPI.lastChatRequest?.maxCompletionTokens)
        assertNull(openAIAPI.lastChatRequest?.reasoningEffort)
    }

    @Test
    fun `official deepseek memory request disables thinking`() = runBlocking {
        val openAIAPI = RecordingOpenAIAPI(chatChunks = chatChunks(EMPTY_PROPOSAL_JSON))
        val intelligence = intelligence(openAIAPI = openAIAPI)

        intelligence.consolidateMemoryBatch(
            batchRequest(),
            resolvedPlatform = platform(ClientType.CUSTOM, "deepseek-v4-flash").copy(
                apiUrl = "https://api.deepseek.com"
            )
        )

        assertEquals("disabled", openAIAPI.lastChatRequest?.thinking?.type)
        assertNull(openAIAPI.lastChatRequest?.temperature)
        assertNull(openAIAPI.lastChatRequest?.topP)
        assertNull(openAIAPI.lastChatRequest?.maxTokens)
    }

    @Test
    fun `opencode deepseek memory requests disable reasoning on base and full urls`() = runBlocking {
        val openAIAPI = RecordingOpenAIAPI(chatChunks = chatChunks(EMPTY_LONG_TERM_PROPOSAL_JSON))
        val intelligence = intelligence(openAIAPI = openAIAPI)
        val endpoints = listOf(
            "https://opencode.ai/zen/go/v1" to false,
            "https://opencode.ai/zen/v1" to false,
            "https://OPENCODE.AI/zen/go/v1/chat/completions" to true
        )

        for ((apiUrl, isFullApiUrl) in endpoints) {
            val result = intelligence.consolidateLongTermMemory(
                longTermRequest(),
                platform(ClientType.CUSTOM, "deepseek-v4.1-flash", reasoning = true).copy(
                    apiUrl = apiUrl,
                    isFullApiUrl = isFullApiUrl
                )
            )

            assertEquals(0, result?.decisions?.size)
            assertEquals("none", openAIAPI.lastChatRequest?.reasoningEffort)
            assertNull(openAIAPI.lastChatRequest?.thinking)
            assertNull(openAIAPI.lastChatRequest?.maxCompletionTokens)
            assertNull(checkNotNull(openAIAPI.lastChatRequest).maxTokens)
        }
        assertEquals(endpoints.size, openAIAPI.streamChatCompletionCalls)
    }

    @Test
    fun `opencode reasoning override does not apply to other hosts or models`() = runBlocking {
        val openAIAPI = RecordingOpenAIAPI(chatChunks = chatChunks(EMPTY_PROPOSAL_JSON))
        val intelligence = intelligence(openAIAPI = openAIAPI)
        val platforms = listOf(
            "https://opencode.ai.example.com/zen/go/v1" to "deepseek-v4.1-flash",
            "https://example.com/opencode.ai/zen/go/v1" to "deepseek-v4.1-flash",
            "https://opencode.ai@example.com/zen/go/v1" to "deepseek-v4.1-flash",
            "https://example.com/v1" to "deepseek-v4.1-flash",
            "https://opencode.ai/zen/go/v1" to "another-model"
        )

        for ((apiUrl, model) in platforms) {
            intelligence.consolidateMemoryBatch(
                batchRequest(),
                platform(ClientType.CUSTOM, model).copy(apiUrl = apiUrl)
            )

            assertNull(openAIAPI.lastChatRequest?.reasoningEffort)
            assertNull(openAIAPI.lastChatRequest?.thinking)
        }
    }

    @Test
    fun `reasoning-only long term response at token cap is truncated with bounded diagnostics`() = runBlocking {
        val openAIAPI = RecordingOpenAIAPI(
            chatChunks = flowOf(
                ChatCompletionChunk(
                    choices = listOf(
                        Choice(
                            index = 0,
                            delta = Delta(reasoningContent = "x".repeat(9084)),
                            finishReason = "length"
                        )
                    ),
                    usage = ProviderUsage(completionTokens = 2000)
                )
            )
        )
        val activityLogger = RecordingMemoryActivityLogger()
        val intelligence = intelligence(openAIAPI = openAIAPI, activityLogger = activityLogger)
        val activityRunId = activityLogger.startSemanticAttempt()

        val response = intelligence.consolidateLongTermMemoryWithRawResponse(
            longTermRequest(),
            platform(ClientType.CUSTOM, "deepseek-v4.1-flash").copy(apiUrl = "https://opencode.ai/zen/go/v1"),
            activityRunId
        )

        assertNull(response.proposal)
        assertTrue(response.truncated)
        assertEquals("", response.rawResponseJson)
        assertEquals(1, openAIAPI.streamChatCompletionCalls)
        val run = activityLogger.run(activityRunId)
        assertEquals("response_truncated", run.data.errorCode)
        assertEquals(MemoryActivityStatus.FAILED, run.status)
        val detail = run.data.errorDetail
        assertTrue(detail?.contains("finish_reason=length") == true)
        assertTrue(detail?.contains("reasoning_chars=9084") == true)
        assertTrue(detail?.contains("completion_tokens=2000") == true)
        assertTrue(detail?.contains("provider output token cap") == true)
        assertTrue(detail!!.length <= 500)
        assertFalse(detail.contains("x".repeat(20)))
    }

    @Test
    fun `blank response without length stop remains a model call failure`() = runBlocking {
        val openAIAPI = RecordingOpenAIAPI(
            chatChunks = flowOf(
                ChatCompletionChunk(
                    choices = listOf(Choice(index = 0, delta = Delta(reasoning = "plan"), finishReason = "stop"))
                )
            )
        )
        val activityLogger = RecordingMemoryActivityLogger()
        val intelligence = intelligence(openAIAPI = openAIAPI, activityLogger = activityLogger)
        val activityRunId = activityLogger.startSemanticAttempt()

        val response = intelligence.consolidateMemoryBatchWithRawResponse(
            batchRequest(),
            platform(ClientType.CUSTOM, "model"),
            activityRunId
        )

        assertNull(response.proposal)
        assertFalse(response.truncated)
        assertEquals(1, openAIAPI.streamChatCompletionCalls)
        val run = activityLogger.run(activityRunId)
        assertEquals("model_call_failed", run.data.errorCode)
        assertTrue(run.data.errorDetail?.contains("reasoning_chars=4") == true)
    }

    @Test
    fun `network error retries once before returning a model failure`() = runBlocking {
        var attempt = 0
        val openAIAPI = RecordingOpenAIAPI(
            chatChunkProvider = {
                if (attempt++ == 0) {
                    flowOf(ChatCompletionChunk(error = ErrorDetail(type = "network_error", message = "temporary")))
                } else {
                    chatChunks(EMPTY_PROPOSAL_JSON)
                }
            }
        )
        val intelligence = intelligence(openAIAPI = openAIAPI)

        val result = intelligence.consolidateMemoryBatch(batchRequest(), platform(ClientType.OPENROUTER, "model"))

        assertEquals(0, result?.operations?.size)
        assertEquals(2, openAIAPI.streamChatCompletionCalls)
        assertTrue(openAIAPI.chatEndpoints[0] === openAIAPI.chatEndpoints[1])
    }

    @Test
    fun `batch uses the exact resolved platform snapshot`() = runBlocking {
        val openAIAPI = RecordingOpenAIAPI(chatChunks = chatChunks(EMPTY_PROPOSAL_JSON))
        val intelligence = intelligence(openAIAPI = openAIAPI)

        intelligence.consolidateMemoryBatch(
            batchRequest(),
            resolvedPlatform = platform(ClientType.CUSTOM, "resolved-model")
        )

        assertEquals("resolved-model", openAIAPI.lastChatRequest?.model)
    }

    @Test
    fun `batch provider payload exposes maintenance aliases but no local memory identifiers`() = runBlocking {
        val openAIAPI = RecordingOpenAIAPI(chatChunks = chatChunks(EMPTY_PROPOSAL_JSON))
        val intelligence = intelligence(openAIAPI = openAIAPI)
        val localId = "mem_local_only_123"

        intelligence.consolidateMemoryBatch(
            batchRequest().copy(
                existingMemories = listOf(
                    MemoryBatchExistingMemory(
                        id = localId,
                        sourcePath = "memory/MEMORY.md",
                        text = "The user prefers concise answers.",
                        type = "communication_style",
                        sensitivity = MemorySensitivity.NORMAL,
                        source = MemorySource.EXPLICIT_USER_STATEMENT,
                        updatedAt = 10L
                    )
                ),
                existingMemoryAliases = listOf(MemoryAliasBinding("M01", localId))
            ),
            resolvedPlatform = platform(ClientType.OPENROUTER, "model")
        )

        val providerRequest = checkNotNull(openAIAPI.lastChatRequest).toString()
        assertTrue(providerRequest.contains("M01"))
        assertTrue(providerRequest.contains("The user prefers concise answers."))
        assertTrue(!providerRequest.contains(localId))
        assertTrue(!providerRequest.contains("MEMORY.md"))
    }

    @Test
    fun `resolved anthropic platform executes the same batch contract`() = runBlocking {
        val anthropicAPI = RecordingAnthropicAPI(
            chunks = flowOf(
                ContentDeltaResponseChunk(
                    index = 0,
                    delta = ContentBlock(type = ContentBlockType.DELTA, text = EMPTY_PROPOSAL_JSON)
                )
            )
        )
        val intelligence = intelligence(anthropicAPI = anthropicAPI)

        val result = intelligence.consolidateMemoryBatch(
            batchRequest(),
            resolvedPlatform = platform(ClientType.ANTHROPIC, "claude-current")
        )

        assertEquals(0, result?.operations?.size)
        assertEquals(1, anthropicAPI.streamCalls)
        assertEquals("claude-current", anthropicAPI.lastRequest?.model)
        assertEquals(4096, anthropicAPI.lastRequest?.maxTokens)
        assertEquals(120, anthropicAPI.lastTimeoutSeconds)
    }

    @Test
    fun `resolved google platform executes the same batch contract`() = runBlocking {
        val googleAPI = RecordingGoogleAPI(
            responses = flowOf(
                GenerateContentResponse(
                    candidates = listOf(Candidate(content = Content(parts = listOf(Part.text(EMPTY_PROPOSAL_JSON)))))
                )
            )
        )
        val intelligence = intelligence(googleAPI = googleAPI)

        val result = intelligence.consolidateMemoryBatch(
            batchRequest(),
            resolvedPlatform = platform(ClientType.GOOGLE, "gemini-current")
        )

        assertEquals(0, result?.operations?.size)
        assertEquals(1, googleAPI.streamCalls)
        assertEquals("gemini-current", googleAPI.lastModel)
        assertNull(googleAPI.lastRequest?.generationConfig?.maxOutputTokens)
        assertEquals(120, googleAPI.lastTimeoutSeconds)
    }

    @Test
    fun `batch timeout preserves disabled timeout setting`() = runBlocking {
        val resolvedPlatform = platform(ClientType.OPENROUTER, "model", timeout = 0)
        val openAIAPI = RecordingOpenAIAPI(chatChunks = chatChunks(EMPTY_PROPOSAL_JSON))
        val intelligence = intelligence(openAIAPI = openAIAPI)

        intelligence.consolidateMemoryBatch(batchRequest(), resolvedPlatform)

        assertEquals(0, openAIAPI.lastChatTimeoutSeconds)
    }

    @Test
    fun `batch timeout preserves larger user timeout`() = runBlocking {
        val resolvedPlatform = platform(ClientType.OPENROUTER, "model", timeout = 180)
        val openAIAPI = RecordingOpenAIAPI(chatChunks = chatChunks(EMPTY_PROPOSAL_JSON))
        val intelligence = intelligence(openAIAPI = openAIAPI)

        intelligence.consolidateMemoryBatch(batchRequest(), resolvedPlatform)

        assertEquals(180, openAIAPI.lastChatTimeoutSeconds)
    }

    @Test
    fun `socket timeout is recorded as a retryable model timeout`() = runBlocking {
        val openAIAPI = RecordingOpenAIAPI(chatChunks = flow { throw SocketTimeoutException() })
        val activityLogger = RecordingMemoryActivityLogger()
        val intelligence = intelligence(openAIAPI = openAIAPI, activityLogger = activityLogger)
        val activityRunId = activityLogger.startSemanticAttempt()

        val response = intelligence.consolidateMemoryBatchWithRawResponse(
            batchRequest(),
            platform(ClientType.CUSTOM, "model"),
            activityRunId
        )

        assertNull(response.proposal)
        assertEquals(MEMORY_MODEL_CALL_TIMEOUT, response.errorCode)
        assertEquals(MEMORY_MODEL_CALL_TIMEOUT, activityLogger.run(activityRunId).data.errorCode)
        assertEquals(1, openAIAPI.streamChatCompletionCalls)
    }

    @Test
    fun `cancelling a memory request propagates without logging a provider failure`() = runBlocking {
        val activityLogger = RecordingMemoryActivityLogger()
        val openAIAPI = RecordingOpenAIAPI(chatChunks = flow { throw CancellationException("stopped") })
        val intelligence = intelligence(openAIAPI = openAIAPI, activityLogger = activityLogger)
        val activityRunId = activityLogger.startSemanticAttempt()

        val outcome = runCatching {
            intelligence.consolidateMemoryBatchWithRawResponse(
                batchRequest(),
                platform(ClientType.CUSTOM, "model"),
                activityRunId
            )
        }

        assertTrue(outcome.exceptionOrNull() is CancellationException)
        assertEquals(MemoryActivityStatus.RUNNING, activityLogger.run(activityRunId).status)
    }

    @Test
    fun `batch invalid json finishes the same activity run at generation`() = runBlocking {
        val resolvedPlatform = platform(ClientType.OPENROUTER, "model")
        val openAIAPI = RecordingOpenAIAPI(
            chatChunks = chatChunks("""{"operations":[],"unexpected":true}""")
        )
        val activityLogger = RecordingMemoryActivityLogger()
        val intelligence = intelligence(
            openAIAPI = openAIAPI,
            activityLogger = activityLogger
        )

        val activityRunId = activityLogger.startSemanticAttempt()
        val result = intelligence.consolidateMemoryBatch(
            batchRequest(),
            resolvedPlatform,
            activityRunId
        )

        assertNull(result)
        assertEquals(1, openAIAPI.streamChatCompletionCalls)
        assertEquals(1, activityLogger.runs.size)
        val activityRun = activityLogger.run(activityRunId)
        assertEquals(
            listOf(
                MemoryActivityPhase.MODEL_RESOLUTION,
                MemoryActivityPhase.MODEL_CALL,
                MemoryActivityPhase.GENERATION
            ),
            activityRun.phases
        )
        assertEquals(MemoryActivityPhase.GENERATION, activityRun.phase)
        assertEquals(MemoryActivityStatus.FAILED, activityRun.status)
        assertEquals("invalid_model_json", activityRun.data.errorCode)
        assertEquals(MemoryActivityCategory.TURN_BATCH_CONSOLIDATION, activityRun.category)
        assertEquals(resolvedPlatform.uid, activityRun.data.platformUid)
        assertEquals(resolvedPlatform.model, activityRun.data.modelId)
    }

    @Test
    fun `batch response cut on the output cap fails as truncated without a decode attempt`() = runBlocking {
        val resolvedPlatform = platform(ClientType.OPENROUTER, "model")
        val cutPayload = """{"operations":[{"destination":"long_term","action"""
        val openAIAPI = RecordingOpenAIAPI(
            chatChunks = flowOf(
                ChatCompletionChunk(
                    choices = listOf(
                        Choice(
                            index = 0,
                            delta = Delta(content = cutPayload),
                            finishReason = "length"
                        )
                    )
                )
            )
        )
        val activityLogger = RecordingMemoryActivityLogger()
        val intelligence = intelligence(openAIAPI = openAIAPI, activityLogger = activityLogger)

        val activityRunId = activityLogger.startSemanticAttempt()
        val response = intelligence.consolidateMemoryBatchWithRawResponse(
            batchRequest(),
            resolvedPlatform,
            activityRunId
        )

        assertNull(response.proposal)
        assertTrue(response.truncated)
        assertEquals(cutPayload, response.rawResponseJson)
        val activityRun = activityLogger.run(activityRunId)
        assertEquals(
            listOf(MemoryActivityPhase.MODEL_RESOLUTION, MemoryActivityPhase.MODEL_CALL),
            activityRun.phases
        )
        assertEquals(MemoryActivityStatus.FAILED, activityRun.status)
        assertEquals("response_truncated", activityRun.data.errorCode)
        assertTrue(activityRun.data.errorDetail?.contains("provider output token cap") == true)
    }

    @Test
    fun `unavailable resolved platform finishes the same activity run at model call`() = runBlocking {
        val activityLogger = RecordingMemoryActivityLogger()
        val intelligence = intelligence(activityLogger = activityLogger)

        val activityRunId = activityLogger.startSemanticAttempt()
        val result = intelligence.consolidateMemoryBatch(
            batchRequest(),
            platform(ClientType.OPENROUTER, "model").copy(enabled = false),
            activityRunId
        )

        assertNull(result)
        assertEquals(1, activityLogger.runs.size)
        val activityRun = activityLogger.run(activityRunId)
        assertEquals(
            listOf(MemoryActivityPhase.MODEL_RESOLUTION, MemoryActivityPhase.MODEL_CALL),
            activityRun.phases
        )
        assertEquals(MemoryActivityPhase.MODEL_CALL, activityRun.phase)
        assertEquals(MemoryActivityStatus.FAILED, activityRun.status)
        assertEquals("model_call_failed", activityRun.data.errorCode)
        assertEquals(MemoryActivityCategory.TURN_BATCH_CONSOLIDATION, activityRun.category)
    }

    @Test
    fun `provider error keeps a bounded diagnostic detail in the activity run`() = runBlocking {
        val activityLogger = RecordingMemoryActivityLogger()
        val intelligence = intelligence(
            openAIAPI = RecordingOpenAIAPI(
                chatChunks = flowOf(
                    ChatCompletionChunk(
                        error = ErrorDetail(
                            type = "http_error",
                            code = "400",
                            message = "Unsupported parameter: reasoning_effort"
                        )
                    )
                )
            ),
            activityLogger = activityLogger
        )
        val activityRunId = activityLogger.startSemanticAttempt()

        assertNull(intelligence.consolidateMemoryBatch(batchRequest(), platform(ClientType.CUSTOM, "model"), activityRunId))

        val run = activityLogger.run(activityRunId)
        assertEquals("model_call_failed", run.data.errorCode)
        assertTrue(run.data.errorDetail?.contains("Unsupported parameter") == true)
    }

    @Test
    fun `daily distillation uses one strict provider request`() = runBlocking {
        val resolvedPlatform = platform(ClientType.OPENROUTER, "model")
        val response =
            """{"operations":[{"action":"create","text":"Prefers concise answers.","type":"communication_style","sensitivity":"normal","source":"explicit_user_statement","evidenceKeys":["evidence-1"],"canonicalKey":"communication.response_style","scope":"general","evidenceAt":2,"recallState":"core","reason":"stable preference"}]}"""
        val openAIAPI = RecordingOpenAIAPI(chatChunks = chatChunks(response))
        val intelligence = intelligence(openAIAPI = openAIAPI)

        val result = intelligence.distillDailyMemory(dailyRequest(), resolvedPlatform)

        assertEquals(1, result?.operations?.size)
        assertEquals(MemoryDailyDistillationAction.CREATE, result?.operations?.single()?.action)
        assertEquals(listOf("evidence-1"), result?.operations?.single()?.evidenceKeys)
        assertEquals("communication.response_style", result?.operations?.single()?.canonicalKey)
        assertEquals(2L, result?.operations?.single()?.evidenceAt)
        assertEquals(1, openAIAPI.streamChatCompletionCalls)
        assertEquals(120, openAIAPI.lastChatTimeoutSeconds)
        assertNull(openAIAPI.lastChatRequest?.maxTokens)
    }

    @Test
    fun `daily distillation rejects non strict json after one call`() = runBlocking {
        val resolvedPlatform = platform(ClientType.OPENROUTER, "model")
        val openAIAPI = RecordingOpenAIAPI(
            chatChunks = chatChunks("""{"operations":[],"unexpected":true}""")
        )
        val intelligence = intelligence(openAIAPI = openAIAPI)

        val result = intelligence.distillDailyMemory(dailyRequest(), resolvedPlatform)

        assertNull(result)
        assertEquals(1, openAIAPI.streamChatCompletionCalls)
    }

    @Test
    fun `long term consolidation uses the exact frozen platform`() = runBlocking {
        val openAIAPI = RecordingOpenAIAPI(chatChunks = chatChunks(EMPTY_LONG_TERM_PROPOSAL_JSON))
        val intelligence = intelligence(openAIAPI = openAIAPI)

        val result = intelligence.consolidateLongTermMemory(
            request = longTermRequest(),
            resolvedPlatform = platform(ClientType.CUSTOM, "frozen-model")
        )

        assertEquals(0, result?.decisions?.size)
        assertEquals(1, openAIAPI.streamChatCompletionCalls)
        assertEquals("frozen-model", openAIAPI.lastChatRequest?.model)
        assertNull(checkNotNull(openAIAPI.lastChatRequest).maxTokens)
        assertNull(openAIAPI.lastChatRequest?.maxCompletionTokens)
    }

    @Test
    fun `long term consolidation rejects an oversized serialized request before provider call`() = runBlocking {
        val openAIAPI = RecordingOpenAIAPI(chatChunks = chatChunks(EMPTY_LONG_TERM_PROPOSAL_JSON))
        val intelligence = intelligence(openAIAPI = openAIAPI)
        val request = longTermRequest().copy(
            candidateGroups = longTermRequest().candidateGroups.map { group ->
                group.copy(
                    entries = group.entries.map { entry ->
                        entry.copy(text = "\"".repeat(MemoryLongTermConsolidationPolicy.MAX_SERIALIZED_REQUEST_CHARS))
                    }
                )
            }
        )

        val failure = runCatching {
            intelligence.consolidateLongTermMemory(
                request = request,
                resolvedPlatform = platform(ClientType.OPENROUTER, "frozen-model")
            )
        }.exceptionOrNull()

        assertTrue(failure is IllegalArgumentException)
        assertEquals(0, openAIAPI.streamChatCompletionCalls)
    }

    @Test
    fun `unavailable frozen long term platform never falls back`() = runBlocking {
        val openAIAPI = RecordingOpenAIAPI(chatChunks = chatChunks(EMPTY_LONG_TERM_PROPOSAL_JSON))
        val intelligence = intelligence(openAIAPI = openAIAPI)

        val result = intelligence.consolidateLongTermMemory(
            request = longTermRequest(),
            resolvedPlatform = platform(ClientType.ANTHROPIC, "frozen-model").copy(token = null)
        )

        assertNull(result)
        assertEquals(0, openAIAPI.streamChatCompletionCalls)
    }

    @Test
    fun `long term consolidation rejects unknown response fields after one call`() = runBlocking {
        val openAIAPI = RecordingOpenAIAPI(
            chatChunks = chatChunks("""{"decisions":[],"unexpected":true}""")
        )
        val intelligence = intelligence(openAIAPI = openAIAPI)

        val result = intelligence.consolidateLongTermMemory(
            request = longTermRequest(),
            resolvedPlatform = platform(ClientType.OPENROUTER, "frozen-model")
        )

        assertNull(result)
        assertEquals(1, openAIAPI.streamChatCompletionCalls)
    }

    private fun intelligence(
        openAIAPI: RecordingOpenAIAPI = RecordingOpenAIAPI(),
        anthropicAPI: RecordingAnthropicAPI = RecordingAnthropicAPI(),
        googleAPI: RecordingGoogleAPI = RecordingGoogleAPI(),
        activityLogger: MemoryActivityLogger = MemoryActivityLogger.None,
        clock: Clock = FIXED_CLOCK
    ) = LlmMemoryIntelligence(
        openAIAPI = openAIAPI,
        anthropicAPI = anthropicAPI,
        googleAPI = googleAPI,
        activityLogger = activityLogger,
        clock = clock
    )

    private fun epoch(value: String): Long = Instant.parse(value).epochSecond

    private fun chatChunks(content: String): Flow<ChatCompletionChunk> = flowOf(
        ChatCompletionChunk(
            choices = listOf(Choice(index = 0, delta = Delta(content = content)))
        )
    )

    private fun batchRequest() = MemoryBatchConsolidationRequest(
        batchId = "memory_batch:1:first:last:hash",
        chatId = 1,
        chatTitle = "Chat",
        triggerReason = MemoryTurnBatchTriggerReason.THRESHOLD,
        turns = listOf(
            MemoryCompletedTurnSnapshot(
                turnKey = "chat:1:user:1",
                chatId = 1,
                chatTitle = "Chat",
                userMessageId = 1,
                userContent = "Remember that I prefer concise answers.",
                userAttachments = emptyList(),
                assistantPlatformUid = "platform",
                assistantContent = "Understood.",
                completedAt = 100L
            )
        ),
        existingMemories = emptyList()
    )

    private fun dailyRequest() = MemoryDailyDistillationFrozenInput(
        batchId = "daily-batch",
        batchKey = "batch-0000",
        windowId = "daily_2026-06-28_2026-07-11",
        windowStartDate = "2026-06-28",
        windowEndDate = "2026-07-11",
        windowSourceManifest = listOf(
            MemoryDailyDistillationSourceManifest(
                sourcePath = "memory/2026-07-11.md",
                sourceDate = "2026-07-11",
                sourceHash = "d".repeat(64)
            )
        ),
        windowSourceManifestHash = "d".repeat(64),
        dailyEvidence = listOf(
            MemoryDailyDistillationEvidence(
                evidenceKey = "evidence-1",
                contentHash = "e".repeat(64),
                sourcePath = "memory/2026-07-11.md",
                sourceDate = "2026-07-11",
                entryId = "daily-1",
                text = "The user explicitly prefers concise answers.",
                type = "communication_style",
                sensitivity = MemorySensitivity.NORMAL,
                source = MemorySource.EXPLICIT_USER_STATEMENT,
                createdAt = 1,
                updatedAt = 2
            )
        ),
        existingMemories = emptyList(),
        targetBaseHash = "b".repeat(64),
        createdAt = 10
    )

    private fun longTermRequest() = MemoryLongTermConsolidationPartitionRequest(
        checkpointId = "checkpoint-1",
        partitionStart = 0,
        partitionEndExclusive = 1,
        candidateGroups = listOf(
            MemoryLongTermCandidateGroup(
                groupId = "group-1",
                anchorMemoryIds = listOf("memory-1"),
                entries = listOf(
                    MemoryLongTermCandidateEntry(
                        memoryId = "memory-1",
                        text = "Prefers concise answers.",
                        type = "communication_style",
                        source = MemorySource.EXPLICIT_USER_STATEMENT,
                        scope = MemoryScope.GENERAL,
                        lastObservedAt = 2,
                        recallState = MemoryRecallState.QUERY
                    )
                )
            )
        )
    )

    private fun platform(
        compatibleType: ClientType,
        model: String,
        reasoning: Boolean = false,
        timeout: Int = 30
    ) = PlatformV2(
        name = compatibleType.name,
        compatibleType = compatibleType,
        enabled = true,
        apiUrl = "https://example.test/",
        token = "token",
        model = model,
        reasoning = reasoning,
        timeout = timeout
    )

    private companion object {
        const val EMPTY_PROPOSAL_JSON = """{"operations":[]}"""
        const val EMPTY_LONG_TERM_PROPOSAL_JSON = """{"decisions":[]}"""
        val FIXED_CLOCK: Clock = Clock.fixed(
            Instant.parse("2026-08-30T00:30:00Z"),
            ZoneId.of("Asia/Shanghai")
        )
    }
}

private class RecordingOpenAIAPI(
    private val chatChunks: Flow<ChatCompletionChunk> = emptyFlow(),
    private val responseEvents: Flow<ResponsesStreamEvent> = emptyFlow(),
    private val chatChunkProvider: (() -> Flow<ChatCompletionChunk>)? = null
) : OpenAIAPI {
    var streamChatCompletionCalls = 0
    var streamResponsesCalls = 0
    var lastChatRequest: ChatCompletionRequest? = null
    var lastResponsesRequest: ResponsesRequest? = null
    var lastSystemPrompt: String? = null
    var lastChatTimeoutSeconds: Int? = null
    var lastResponsesTimeoutSeconds: Int? = null
    val chatEndpoints = mutableListOf<ProviderEndpoint>()

    override fun streamChatCompletion(request: ChatCompletionRequest, timeoutSeconds: Int, endpoint: ProviderEndpoint): Flow<ChatCompletionChunk> {
        streamChatCompletionCalls += 1
        chatEndpoints += endpoint
        lastChatRequest = request
        lastSystemPrompt = request.messages.firstOrNull()?.content?.filterIsInstance<OpenAiTextContent>()
            ?.firstOrNull()
            ?.text
        lastChatTimeoutSeconds = timeoutSeconds
        return chatChunkProvider?.invoke() ?: chatChunks
    }

    override fun streamResponses(request: ResponsesRequest, timeoutSeconds: Int, endpoint: ProviderEndpoint): Flow<ResponsesStreamEvent> {
        streamResponsesCalls += 1
        lastResponsesRequest = request
        lastSystemPrompt = request.instructions
        lastResponsesTimeoutSeconds = timeoutSeconds
        return responseEvents
    }

    override suspend fun compactResponses(
        request: ResponsesCompactRequest,
        timeoutSeconds: Int,
        endpoint: ProviderEndpoint
    ): ResponsesCompactResult = error("Not used")

    override suspend fun uploadFile(filePath: String, fileName: String, mimeType: String, endpoint: ProviderEndpoint): UploadedProviderFile =
        error("Not used")
    override suspend fun isFileAvailable(fileId: String, endpoint: ProviderEndpoint): Boolean = error("Not used")
}

private class RecordingAnthropicAPI(
    private val chunks: Flow<cn.nabr.chatwithchat.data.dto.anthropic.response.MessageResponseChunk> = emptyFlow()
) : AnthropicAPI {
    var streamCalls = 0
    var lastRequest: cn.nabr.chatwithchat.data.dto.anthropic.request.MessageRequest? = null
    var lastTimeoutSeconds: Int? = null

    override fun streamChatMessage(
        messageRequest: cn.nabr.chatwithchat.data.dto.anthropic.request.MessageRequest,
        timeoutSeconds: Int,
        endpoint: ProviderEndpoint
    ): Flow<cn.nabr.chatwithchat.data.dto.anthropic.response.MessageResponseChunk> {
        streamCalls += 1
        lastRequest = messageRequest
        lastTimeoutSeconds = timeoutSeconds
        return chunks
    }

    override suspend fun uploadFile(filePath: String, fileName: String, mimeType: String, endpoint: ProviderEndpoint): UploadedProviderFile =
        error("Not used")
    override suspend fun isFileAvailable(fileId: String, endpoint: ProviderEndpoint): Boolean = error("Not used")
}

private class RecordingGoogleAPI(
    private val responses: Flow<GenerateContentResponse> = emptyFlow()
) : GoogleAPI {
    var streamCalls = 0
    var lastRequest: cn.nabr.chatwithchat.data.dto.google.request.GenerateContentRequest? = null
    var lastModel: String? = null
    var lastTimeoutSeconds: Int? = null

    override fun streamGenerateContent(
        request: cn.nabr.chatwithchat.data.dto.google.request.GenerateContentRequest,
        model: String,
        timeoutSeconds: Int,
        endpoint: ProviderEndpoint
    ): Flow<GenerateContentResponse> {
        streamCalls += 1
        lastRequest = request
        lastModel = model
        lastTimeoutSeconds = timeoutSeconds
        return responses
    }

    override suspend fun uploadFile(filePath: String, fileName: String, mimeType: String, endpoint: ProviderEndpoint): UploadedProviderFile =
        error("Not used")
    override suspend fun isFileAvailable(fileName: String, endpoint: ProviderEndpoint): Boolean = error("Not used")
}

private class RecordingMemoryActivityLogger : MemoryActivityLogger {
    val runs = linkedMapOf<String, RecordedMemoryActivityRun>()

    suspend fun startSemanticAttempt(): String = startRun(
        MemoryActivityRunStart(
            key = MemoryActivityRunKey(
                jobId = "llm-memory-intelligence-test",
                retryCycle = 0,
                attempt = 1
            ),
            category = MemoryActivityCategory.TURN_BATCH_CONSOLIDATION,
            jobType = MemoryMaintenanceJobType.CONSOLIDATE_TURN_BATCH,
            initialPhase = MemoryActivityPhase.MODEL_RESOLUTION,
            data = MemoryActivityRunData(inputCount = 1)
        )
    )

    override suspend fun startRun(start: MemoryActivityRunStart): String {
        val activityRunId = start.key.activityRunId
        runs.putIfAbsent(
            activityRunId,
            RecordedMemoryActivityRun(
                category = start.category,
                phase = start.initialPhase,
                status = start.initialStatus,
                phases = mutableListOf(start.initialPhase),
                data = start.data
            )
        )
        return activityRunId
    }

    override suspend fun advancePhase(
        activityRunId: String,
        expectedPhase: String,
        nextPhase: String,
        data: MemoryActivityRunData
    ): Boolean {
        val run = runs[activityRunId] ?: return false
        if (run.status in MemoryActivityStatus.TERMINAL || run.phase != expectedPhase) return false
        run.phase = nextPhase
        run.status = MemoryActivityStatus.RUNNING
        run.phases += nextPhase
        run.data = run.data.merge(data)
        return true
    }

    override suspend fun finishRun(
        activityRunId: String,
        expectedPhase: String,
        status: String,
        data: MemoryActivityRunData
    ): Boolean {
        val run = runs[activityRunId] ?: return false
        if (run.status in MemoryActivityStatus.TERMINAL || run.phase != expectedPhase) return false
        run.status = status
        run.data = run.data.merge(data)
        return true
    }

    override suspend fun start(
        batchId: String,
        category: String,
        platformName: String?,
        modelName: String?,
        attempt: Int?,
        turnCount: Int?
    ): String = error("Legacy activity rows are not expected")

    override suspend fun finish(logId: String, status: String, detail: String?, operationCount: Int?) =
        error("Legacy activity rows are not expected")

    fun run(activityRunId: String): RecordedMemoryActivityRun = checkNotNull(runs[activityRunId])
}

private data class RecordedMemoryActivityRun(
    val category: String,
    var phase: String,
    var status: String,
    val phases: MutableList<String>,
    var data: MemoryActivityRunData
)

private fun MemoryActivityRunData.merge(update: MemoryActivityRunData): MemoryActivityRunData = copy(
    platformUid = update.platformUid ?: platformUid,
    modelId = update.modelId ?: modelId,
    platformName = update.platformName ?: platformName,
    modelName = update.modelName ?: modelName,
    inputCount = update.inputCount ?: inputCount,
    operationCount = update.operationCount ?: operationCount,
    cursor = update.cursor ?: cursor,
    hashPrefix = update.hashPrefix ?: hashPrefix,
    errorCode = update.errorCode ?: errorCode,
    errorDetail = update.errorDetail ?: errorDetail
)
