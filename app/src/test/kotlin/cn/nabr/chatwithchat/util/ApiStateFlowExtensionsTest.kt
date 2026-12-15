package cn.nabr.chatwithchat.util

import cn.nabr.chatwithchat.data.database.entity.ACTIVE_REVISION_LATEST
import cn.nabr.chatwithchat.data.database.entity.AppSourceNavigationTarget
import cn.nabr.chatwithchat.data.database.entity.AssistantRevision
import cn.nabr.chatwithchat.data.database.entity.MessageSourceMetadata
import cn.nabr.chatwithchat.data.database.entity.MessageSourceType
import cn.nabr.chatwithchat.data.database.entity.MessageStickerRef
import cn.nabr.chatwithchat.data.database.entity.ToolProgressState
import cn.nabr.chatwithchat.data.database.entity.ToolProgressStatus
import cn.nabr.chatwithchat.data.database.entity.MessageV2
import cn.nabr.chatwithchat.data.dto.ApiState
import cn.nabr.chatwithchat.data.tool.TOOL_ARGUMENTS_TOO_LARGE
import cn.nabr.chatwithchat.presentation.ui.chat.ChatViewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ApiStateFlowExtensionsTest {

    @Test
    fun `buildAssistantErrorContent returns plain error when no content exists`() {
        assertEquals(
            "错误：Request timed out.",
            buildAssistantErrorContent("", "Request timed out.")
        )
    }

    @Test
    fun `handleStates writes the resolved error text rather than the internal code`() = runBlocking {
        val messageFlow = MutableStateFlow(
            ChatViewModel.GroupedMessages(
                userMessages = listOf(MessageV2(content = "Hello", platformType = null)),
                assistantMessages = listOf(
                    listOf(MessageV2(content = "", platformType = "platform-1"))
                )
            )
        )
        val resolved = mutableListOf<String>()

        flowOf(ApiState.Error(TOOL_ARGUMENTS_TOO_LARGE)).handleStates(
            messageFlow = messageFlow,
            turnIndex = 0,
            platformIdx = 0,
            onLoadingComplete = {},
            resolveErrorMessage = { message ->
                resolved += message
                if (message == TOOL_ARGUMENTS_TOO_LARGE) "工具参数过长，本次调用已中止" else message
            }
        )

        assertEquals(listOf(TOOL_ARGUMENTS_TOO_LARGE), resolved)
        assertEquals(
            "错误：工具参数过长，本次调用已中止",
            messageFlow.value.assistantMessages.last().first().content
        )
    }

    @Test
    fun `handleStates leaves an unrecognised provider error untouched`() = runBlocking {
        val messageFlow = MutableStateFlow(
            ChatViewModel.GroupedMessages(
                userMessages = listOf(MessageV2(content = "Hello", platformType = null)),
                assistantMessages = listOf(
                    listOf(MessageV2(content = "", platformType = "platform-1"))
                )
            )
        )

        flowOf(ApiState.Error("Upstream refused the connection")).handleStates(
            messageFlow = messageFlow,
            turnIndex = 0,
            platformIdx = 0,
            onLoadingComplete = {}
        )

        assertEquals(
            "错误：Upstream refused the connection",
            messageFlow.value.assistantMessages.last().first().content
        )
    }

    @Test
    fun `handleStates keeps partial content and appends failure note`() = runBlocking {
        val messageFlow = MutableStateFlow(
            ChatViewModel.GroupedMessages(
                userMessages = listOf(MessageV2(content = "Hello", platformType = null)),
                assistantMessages = listOf(
                    listOf(MessageV2(content = "", platformType = "platform-1"))
                )
            )
        )

        flowOf(
            ApiState.Success("Partial answer"),
            ApiState.Error("Request timed out.")
        ).handleStates(
            messageFlow = messageFlow,
            turnIndex = 0,
            platformIdx = 0,
            onLoadingComplete = {}
        )

        val assistantContent = messageFlow.value.assistantMessages.last().first().content
        assertTrue(assistantContent.contains("Partial answer"))
        assertTrue(assistantContent.contains("[响应已停止：Request timed out.]"))
    }

    @Test
    fun `handleStates flushes buffered content when stream completes without terminal state`() = runBlocking {
        val messageFlow = MutableStateFlow(
            ChatViewModel.GroupedMessages(
                userMessages = listOf(MessageV2(content = "Hello", platformType = null)),
                assistantMessages = listOf(
                    listOf(MessageV2(content = "", platformType = "platform-1"))
                )
            )
        )
        var loadingCompleteCalls = 0

        flowOf(
            ApiState.Success("Partial "),
            ApiState.Success("answer")
        ).handleStates(
            messageFlow = messageFlow,
            turnIndex = 0,
            platformIdx = 0,
            onLoadingComplete = { loadingCompleteCalls += 1 }
        )

        assertEquals("Partial answer", messageFlow.value.assistantMessages.last().first().content)
        assertEquals(1, loadingCompleteCalls)
    }

    @Test
    fun `handleStates flushes buffered content and completes loading when collection throws`() = runBlocking {
        val messageFlow = MutableStateFlow(
            ChatViewModel.GroupedMessages(
                userMessages = listOf(MessageV2(content = "Hello", platformType = null)),
                assistantMessages = listOf(
                    listOf(MessageV2(content = "", platformType = "platform-1"))
                )
            )
        )
        var loadingCompleteCalls = 0
        var thrownMessage: String? = null

        try {
            flow {
                emit(ApiState.Success("Partial "))
                emit(ApiState.Success("answer"))
                throw IllegalStateException("boom")
            }.handleStates(
                messageFlow = messageFlow,
                turnIndex = 0,
                platformIdx = 0,
                onLoadingComplete = { loadingCompleteCalls += 1 }
            )
        } catch (error: IllegalStateException) {
            thrownMessage = error.message
        }

        assertEquals("boom", thrownMessage)
        assertEquals("Partial answer", messageFlow.value.assistantMessages.last().first().content)
        assertEquals(1, loadingCompleteCalls)
    }

    @Test
    fun `stripAssistantErrorNote removes appended stop note from assistant history`() {
        val content = "Partial answer\n\n[响应已停止：Request timed out.]"

        assertEquals("Partial answer", stripAssistantErrorNote(content))
    }

    @Test
    fun `response start marks thinking until the first answer without creating thought text`() = runBlocking {
        val messageFlow = singlePlatformMessageFlow()
        val thinkingChanges = mutableListOf<Boolean>()

        flow {
            emit(ApiState.Loading)
            assertTrue(thinkingChanges.isEmpty())
            emit(ApiState.ResponseStarted)
            assertEquals(listOf(true), thinkingChanges)
            assertEquals("", messageFlow.value.assistantMessages[0][0].thoughts)
            emit(ApiState.Success(" "))
            assertEquals(listOf(true), thinkingChanges)
            emit(ApiState.Success("Answer"))
            assertEquals(listOf(true, false), thinkingChanges)
            assertEquals(" Answer", messageFlow.value.assistantMessages[0][0].content)
            emit(ApiState.ResponseStarted)
            emit(ApiState.Done)
        }.handleStates(
            messageFlow = messageFlow,
            turnIndex = 0,
            platformIdx = 0,
            onLoadingComplete = {},
            onThinkingChanged = thinkingChanges::add
        )

        assertEquals(listOf(true, false), thinkingChanges)
        assertEquals(" Answer", messageFlow.value.assistantMessages[0][0].content)
        assertEquals("", messageFlow.value.assistantMessages[0][0].thoughts)
    }

    @Test
    fun `response start clears thinking when the stream ends without text`() = runBlocking {
        val thinkingChanges = mutableListOf<Boolean>()
        flowOf(ApiState.Loading, ApiState.ResponseStarted, ApiState.Done).handleStates(
            messageFlow = singlePlatformMessageFlow(),
            turnIndex = 0,
            platformIdx = 0,
            onLoadingComplete = {},
            onThinkingChanged = thinkingChanges::add
        )

        assertEquals(listOf(true, false), thinkingChanges)
    }

    @Test
    fun `handleStates publishes the first thinking chunk immediately and the second after the interval`() = runBlocking {
        val messageFlow = MutableStateFlow(
            ChatViewModel.GroupedMessages(
                userMessages = listOf(MessageV2(content = "Hello", platformType = null)),
                assistantMessages = listOf(
                    listOf(MessageV2(content = "", platformType = "platform-1"))
                )
            )
        )
        val firstChunkEmitted = CompletableDeferred<Unit>()
        val allowSecondChunk = CompletableDeferred<Unit>()
        val secondChunkEmitted = CompletableDeferred<Unit>()
        val allowCompletion = CompletableDeferred<Unit>()

        val collection = launch {
            flow {
                emit(ApiState.Thinking("First"))
                firstChunkEmitted.complete(Unit)
                allowSecondChunk.await()
                emit(ApiState.Thinking(" thought"))
                secondChunkEmitted.complete(Unit)
                allowCompletion.await()
                emit(ApiState.Done)
            }.handleStates(
                messageFlow = messageFlow,
                turnIndex = 0,
                platformIdx = 0,
                onLoadingComplete = {}
            )
        }

        firstChunkEmitted.await()
        assertEquals("First", messageFlow.value.assistantMessages[0][0].thoughts)

        allowSecondChunk.complete(Unit)
        secondChunkEmitted.await()
        assertEquals("First", messageFlow.value.assistantMessages[0][0].thoughts)
        withTimeout(1_000) {
            messageFlow.first { it.assistantMessages[0][0].thoughts == "First thought" }
        }

        allowCompletion.complete(Unit)
        collection.join()
    }

    @Test
    fun `handleStates merges dense content chunks into one scheduled update`() = runBlocking {
        val messageFlow = MutableStateFlow(
            ChatViewModel.GroupedMessages(
                userMessages = listOf(MessageV2(content = "Hello", platformType = null)),
                assistantMessages = listOf(
                    listOf(MessageV2(content = "", platformType = "platform-1"))
                )
            )
        )
        val chunksEmitted = CompletableDeferred<Unit>()
        val allowCompletion = CompletableDeferred<Unit>()

        val collection = launch {
            flow {
                emit(ApiState.Success("0"))
                repeat(9) { index -> emit(ApiState.Success((index + 1).toString())) }
                chunksEmitted.complete(Unit)
                allowCompletion.await()
                emit(ApiState.Done)
            }.handleStates(
                messageFlow = messageFlow,
                turnIndex = 0,
                platformIdx = 0,
                onLoadingComplete = {}
            )
        }

        chunksEmitted.await()
        assertEquals("0", messageFlow.value.assistantMessages[0][0].content)
        withTimeout(1_000) {
            messageFlow.first { it.assistantMessages[0][0].content == "0123456789" }
        }

        allowCompletion.complete(Unit)
        collection.join()
    }

    @Test
    fun `handleStates removes sticker markers from thoughts`() = runBlocking {
        val messageFlow = MutableStateFlow(
            ChatViewModel.GroupedMessages(
                userMessages = listOf(MessageV2(content = "Hello", platformType = null)),
                assistantMessages = listOf(
                    listOf(MessageV2(content = "", platformType = "platform-1"))
                )
            )
        )

        flowOf(
            ApiState.Thinking("Reasoning\n[assistant sent sticker: hidden marker]"),
            ApiState.Done
        ).handleStates(
            messageFlow = messageFlow,
            turnIndex = 0,
            platformIdx = 0,
            onLoadingComplete = {}
        )

        val thoughts = messageFlow.value.assistantMessages[0][0].thoughts
        assertEquals("Reasoning", thoughts)
        assertFalse(thoughts.contains("assistant sent sticker"))
    }

    @Test
    fun `handleStates hides an unfinished sticker marker in thoughts`() = runBlocking {
        val messageFlow = MutableStateFlow(
            ChatViewModel.GroupedMessages(
                userMessages = listOf(MessageV2(content = "Hello", platformType = null)),
                assistantMessages = listOf(
                    listOf(MessageV2(content = "", platformType = "platform-1"))
                )
            )
        )

        flowOf(
            ApiState.Thinking("Reasoning\n[assistant sent sticker: hidden"),
            ApiState.Done
        ).handleStates(
            messageFlow = messageFlow,
            turnIndex = 0,
            platformIdx = 0,
            onLoadingComplete = {}
        )

        assertEquals("Reasoning", messageFlow.value.assistantMessages[0][0].thoughts)
    }

    @Test
    fun `handleStates flushes pending text when collection is cancelled`() = runBlocking {
        val messageFlow = MutableStateFlow(
            ChatViewModel.GroupedMessages(
                userMessages = listOf(MessageV2(content = "Hello", platformType = null)),
                assistantMessages = listOf(
                    listOf(MessageV2(content = "", platformType = "platform-1"))
                )
            )
        )
        val chunksEmitted = CompletableDeferred<Unit>()

        val collection = launch {
            flow {
                emit(ApiState.Thinking("First"))
                emit(ApiState.Thinking(" thought"))
                emit(ApiState.Success("Answer"))
                emit(ApiState.Success(" preserved"))
                chunksEmitted.complete(Unit)
                awaitCancellation()
            }.handleStates(
                messageFlow = messageFlow,
                turnIndex = 0,
                platformIdx = 0,
                onLoadingComplete = {}
            )
        }

        chunksEmitted.await()
        collection.cancelAndJoin()

        val assistantMessage = messageFlow.value.assistantMessages[0][0]
        assertEquals("First thought", assistantMessage.thoughts)
        assertEquals("Answer preserved", assistantMessage.content)
    }

    /**
     * A stop is a completion, so the partial answer is timestamped and kept — and, critically, the
     * answer it was replacing survives. `revisionToAppendOnSuccess` is only appended on the success
     * branch, so before stopping was distinguishable from a dying scope, pressing stop on a retry
     * destroyed both the old answer and the new one.
     */
    @Test
    fun `handleStates treats a user stop as a completion and keeps the replaced revision`() = runBlocking {
        val messageFlow = MutableStateFlow(
            ChatViewModel.GroupedMessages(
                userMessages = listOf(MessageV2(content = "Hello", platformType = null)),
                assistantMessages = listOf(
                    listOf(MessageV2(content = "", platformType = "platform-1"))
                )
            )
        )
        val replaced = AssistantRevision(content = "The answer being retried", createdAt = 11L)
        val chunksEmitted = CompletableDeferred<Unit>()

        val collection = launch {
            flow {
                emit(ApiState.Success("Half an "))
                emit(ApiState.Success("answer"))
                chunksEmitted.complete(Unit)
                awaitCancellation()
            }.handleStates(
                messageFlow = messageFlow,
                turnIndex = 0,
                platformIdx = 0,
                onLoadingComplete = {},
                currentTimeProvider = { 42L },
                revisionToAppendOnSuccess = replaced,
                wasStoppedByUser = { true }
            )
        }

        chunksEmitted.await()
        collection.cancelAndJoin()

        val assistantMessage = messageFlow.value.assistantMessages[0][0]
        assertEquals("Half an answer", assistantMessage.content)
        assertEquals(42L, assistantMessage.createdAt)
        assertEquals(listOf(replaced), assistantMessage.revisions)
    }

    /**
     * The other half of the pair: a turn that dies with its screen must stay untimestamped, because
     * nothing has decided it is finished.
     */
    @Test
    fun `handleStates leaves a scope-death cancellation untimestamped`() = runBlocking {
        val messageFlow = MutableStateFlow(
            ChatViewModel.GroupedMessages(
                userMessages = listOf(MessageV2(content = "Hello", platformType = null)),
                assistantMessages = listOf(
                    listOf(MessageV2(content = "", platformType = "platform-1", createdAt = 0L))
                )
            )
        )
        val chunksEmitted = CompletableDeferred<Unit>()

        val collection = launch {
            flow {
                emit(ApiState.Success("Half an answer"))
                chunksEmitted.complete(Unit)
                awaitCancellation()
            }.handleStates(
                messageFlow = messageFlow,
                turnIndex = 0,
                platformIdx = 0,
                onLoadingComplete = {},
                currentTimeProvider = { 42L },
                revisionToAppendOnSuccess = AssistantRevision(content = "The answer being retried", createdAt = 11L)
            )
        }

        chunksEmitted.await()
        collection.cancelAndJoin()

        val assistantMessage = messageFlow.value.assistantMessages[0][0]
        assertEquals("Half an answer", assistantMessage.content)
        assertEquals(0L, assistantMessage.createdAt)
        assertEquals(emptyList<AssistantRevision>(), assistantMessage.revisions)
    }

    @Test
    fun `handleStates updates only the requested turn and platform`() = runBlocking {
        val untouchedTurn = listOf(
            MessageV2(content = "Other platform", platformType = "platform-1"),
            MessageV2(content = "Other turn", platformType = "platform-2")
        )
        val messageFlow = MutableStateFlow(
            ChatViewModel.GroupedMessages(
                userMessages = listOf(
                    MessageV2(content = "Hello", platformType = null),
                    MessageV2(content = "Again", platformType = null)
                ),
                assistantMessages = listOf(
                    listOf(
                        MessageV2(content = "Keep me", platformType = "platform-1"),
                        MessageV2(content = "", platformType = "platform-2")
                    ),
                    untouchedTurn
                )
            )
        )

        flowOf(
            ApiState.Success("Partial answer"),
            ApiState.Error("Request timed out.")
        ).handleStates(
            messageFlow = messageFlow,
            turnIndex = 0,
            platformIdx = 1,
            onLoadingComplete = {}
        )

        assertEquals("Keep me", messageFlow.value.assistantMessages[0][0].content)
        assertTrue(messageFlow.value.assistantMessages[0][1].content.contains("Partial answer"))
        assertEquals(untouchedTurn, messageFlow.value.assistantMessages[1])
    }

    @Test
    fun `handleStates stores sources without appending them to assistant content`() = runBlocking {
        val source = MessageSourceMetadata(
            title = "Android docs",
            url = "https://developer.android.com/",
            snippet = "Android platform docs",
            sourceToolName = "web_search"
        )
        val messageFlow = MutableStateFlow(
            ChatViewModel.GroupedMessages(
                userMessages = listOf(MessageV2(content = "Hello", platformType = null)),
                assistantMessages = listOf(
                    listOf(MessageV2(content = "", platformType = "platform-1"))
                )
            )
        )

        flowOf(
            ApiState.SourcesUpdated(listOf(source)),
            ApiState.Success("Answer"),
            ApiState.Done
        ).handleStates(
            messageFlow = messageFlow,
            turnIndex = 0,
            platformIdx = 0,
            onLoadingComplete = {}
        )

        val assistantMessage = messageFlow.value.assistantMessages[0][0]
        assertEquals("Answer", assistantMessage.content)
        assertEquals(listOf(source), assistantMessage.sourceMetadata)
    }

    @Test
    fun `handleStates keeps safe local sources and drops unsafe external schemes`() = runBlocking {
        val localSource = MessageSourceMetadata(
            title = "Project chat",
            sourceToolName = "local_search",
            sourceType = MessageSourceType.LOCAL_APP,
            localEntityId = "chat:42",
            appNavigationTarget = AppSourceNavigationTarget.CHAT_ROOM
        )
        val unsafeSource = MessageSourceMetadata(
            title = "Private file",
            url = "file:///private/chat.db",
            sourceToolName = "local_search"
        )
        val messageFlow = MutableStateFlow(
            ChatViewModel.GroupedMessages(
                userMessages = listOf(MessageV2(content = "Hello", platformType = null)),
                assistantMessages = listOf(listOf(MessageV2(content = "", platformType = "platform-1")))
            )
        )

        flowOf(ApiState.SourcesUpdated(listOf(localSource, unsafeSource)), ApiState.Done).handleStates(
            messageFlow = messageFlow,
            turnIndex = 0,
            platformIdx = 0,
            onLoadingComplete = {}
        )

        assertEquals(listOf(localSource), messageFlow.value.assistantMessages[0][0].sourceMetadata)
    }

    @Test
    fun `handleStates defers stickers until the final answer completes`() = runBlocking {
        val messageFlow = MutableStateFlow(
            ChatViewModel.GroupedMessages(
                userMessages = listOf(MessageV2(content = "Hello", platformType = null)),
                assistantMessages = listOf(
                    listOf(MessageV2(content = "", platformType = "platform-1"))
                )
            )
        )
        val sticker = MessageStickerRef(
            instanceId = "sticker-instance",
            stickerId = "builtin.reactions.crying_cat",
            assetKey = "sha256:sticker",
            altText = "A crying cat"
        )
        val stickerEmitted = CompletableDeferred<Unit>()
        val allowCompletion = CompletableDeferred<Unit>()

        val collection = launch {
            flow {
                emit(ApiState.Thinking("Reasoning"))
                emit(ApiState.StickerAdded(sticker))
                emit(ApiState.Success("Answer\n[assistant sent sticker: builtin.reactions.crying_cat]"))
                stickerEmitted.complete(Unit)
                allowCompletion.await()
                emit(ApiState.Done)
            }.handleStates(
                messageFlow = messageFlow,
                turnIndex = 0,
                platformIdx = 0,
                onLoadingComplete = {}
            )
        }

        stickerEmitted.await()
        assertTrue(messageFlow.value.assistantMessages[0][0].stickerRefs.isEmpty())

        allowCompletion.complete(Unit)
        collection.join()

        assertEquals(listOf(sticker), messageFlow.value.assistantMessages[0][0].stickerRefs)
        assertEquals("Answer", messageFlow.value.assistantMessages[0][0].content)
    }

    @Test
    fun `handleStates drops pending stickers when the stream fails`() = runBlocking {
        val messageFlow = MutableStateFlow(
            ChatViewModel.GroupedMessages(
                userMessages = listOf(MessageV2(content = "Hello", platformType = null)),
                assistantMessages = listOf(
                    listOf(MessageV2(content = "", platformType = "platform-1"))
                )
            )
        )
        val sticker = MessageStickerRef(
            instanceId = "sticker-instance",
            stickerId = "builtin.reactions.crying_cat",
            assetKey = "sha256:sticker",
            altText = "A crying cat"
        )

        flowOf(
            ApiState.StickerAdded(sticker),
            ApiState.Error("Request timed out.")
        ).handleStates(
            messageFlow = messageFlow,
            turnIndex = 0,
            platformIdx = 0,
            onLoadingComplete = {}
        )

        assertTrue(messageFlow.value.assistantMessages[0][0].stickerRefs.isEmpty())
    }

    @Test
    fun `handleStates anchors repeated tool calls between the reasoning rounds`() = runBlocking {
        val messageFlow = singlePlatformMessageFlow()

        flowOf(
            ApiState.Thinking("First round. \n"),
            ApiState.ToolStarted("web_search", "latest Android SDK"),
            ApiState.ToolFinished("web_search", "latest Android SDK"),
            ApiState.Thinking("Second round."),
            ApiState.ToolStarted("web_search", "latest Android SDK"),
            ApiState.ToolFailed("web_search", "search failed"),
            ApiState.Thinking("Third round."),
            ApiState.Success("Answer"),
            ApiState.Done
        ).handleStates(
            messageFlow = messageFlow,
            turnIndex = 0,
            platformIdx = 0,
            onLoadingComplete = {}
        )

        val reply = messageFlow.value.assistantMessages[0][0]
        assertEquals("Answer", reply.content)
        assertEquals("First round.\n\nSecond round.\n\nThird round.", reply.thoughts)
        assertEquals(
            listOf(
                ToolProgressState("web_search", "latest Android SDK", ToolProgressStatus.Finished, "First round.".length),
                ToolProgressState(
                    "web_search", "latest Android SDK", ToolProgressStatus.Failed,
                    "First round.\n\nSecond round.".length, message = "search failed"
                )
            ),
            reply.toolProgress
        )
    }

    @Test
    fun `rollback drops replayed tool rows and stream termination settles a running tool`() = runBlocking {
        val messageFlow = singlePlatformMessageFlow()
        flowOf(
            ApiState.ToolFinished("current_datetime", ""),
            ApiState.StreamCheckpoint("request"),
            ApiState.Thinking("rewound reasoning"),
            ApiState.ToolStarted("web_search", "discarded"),
            ApiState.StreamRollback("request"),
            ApiState.ToolStarted("web_search", "kept"),
            ApiState.Error("Request timed out")
        ).handleStates(messageFlow, 0, 0, onLoadingComplete = {})

        val reply = messageFlow.value.assistantMessages[0][0]
        assertEquals("", reply.thoughts)
        assertEquals(
            listOf(
                ToolProgressState("current_datetime", "", ToolProgressStatus.Finished, 0),
                ToolProgressState("web_search", "kept", ToolProgressStatus.Interrupted, 0)
            ),
            reply.toolProgress
        )
    }

    @Test
    fun `handleStates separates consecutive tool rounds into paragraphs`() = runBlocking {
        val messageFlow = singlePlatformMessageFlow()

        flowOf(
            ApiState.Success("好的大哥，我再直接拉一次 README 试试。"),
            ApiState.ToolStarted("get_file_contents", "README.md"),
            ApiState.ToolFinished("get_file_contents", "README.md"),
            ApiState.Success("大哥，我直接拉 README 的原文试了下，"),
            ApiState.Success("结果那工具只转发纯文本。"),
            ApiState.Done
        ).handleStates(
            messageFlow = messageFlow,
            turnIndex = 0,
            platformIdx = 0,
            onLoadingComplete = {}
        )

        assertEquals(
            "好的大哥，我再直接拉一次 README 试试。\n\n大哥，我直接拉 README 的原文试了下，结果那工具只转发纯文本。",
            messageFlow.value.assistantMessages[0][0].content
        )
    }

    @Test
    fun `handleStates separates consecutive tool rounds of reasoning into paragraphs`() = runBlocking {
        val messageFlow = singlePlatformMessageFlow()

        flowOf(
            ApiState.Thinking("先看看仓库顶层有哪些文档。"),
            ApiState.ToolStarted("get_file_contents", "README.md"),
            ApiState.ToolFinished("get_file_contents", "README.md"),
            ApiState.Thinking("换个路子，用 blob SHA 直取。"),
            ApiState.Done
        ).handleStates(
            messageFlow = messageFlow,
            turnIndex = 0,
            platformIdx = 0,
            onLoadingComplete = {}
        )

        assertEquals(
            "先看看仓库顶层有哪些文档。\n\n换个路子，用 blob SHA 直取。",
            messageFlow.value.assistantMessages[0][0].thoughts
        )
    }

    @Test
    fun `handleStates does not open the answer with a paragraph break`() = runBlocking {
        val messageFlow = singlePlatformMessageFlow()

        flowOf(
            ApiState.ToolStarted("web_search", "latest Android SDK"),
            ApiState.ToolFinished("web_search", "latest Android SDK"),
            ApiState.Success("Answer"),
            ApiState.Done
        ).handleStates(
            messageFlow = messageFlow,
            turnIndex = 0,
            platformIdx = 0,
            onLoadingComplete = {}
        )

        assertEquals("Answer", messageFlow.value.assistantMessages[0][0].content)
    }

    @Test
    fun `handleStates reuses newlines the model already sent at a round boundary`() = runBlocking {
        val messageFlow = singlePlatformMessageFlow()

        flowOf(
            ApiState.Success("First round.\n"),
            ApiState.ToolStarted("get_file_contents", "README.md"),
            ApiState.ToolFinished("get_file_contents", "README.md"),
            ApiState.Success("\nSecond round."),
            ApiState.Done
        ).handleStates(
            messageFlow = messageFlow,
            turnIndex = 0,
            platformIdx = 0,
            onLoadingComplete = {}
        )

        assertEquals(
            "First round.\n\nSecond round.",
            messageFlow.value.assistantMessages[0][0].content
        )
    }

    @Test
    fun `handleStates leaves no trailing break when a round ends the response`() = runBlocking {
        val messageFlow = singlePlatformMessageFlow()

        flowOf(
            ApiState.Success("Answer"),
            ApiState.ToolStarted("web_search", "follow up"),
            ApiState.ToolFinished("web_search", "follow up"),
            ApiState.Done
        ).handleStates(
            messageFlow = messageFlow,
            turnIndex = 0,
            platformIdx = 0,
            onLoadingComplete = {}
        )

        assertEquals("Answer", messageFlow.value.assistantMessages[0][0].content)
    }

    @Test
    fun `handleStates breaks only once across a silent tool round`() = runBlocking {
        val messageFlow = singlePlatformMessageFlow()

        flowOf(
            ApiState.Success("First round."),
            ApiState.ToolStarted("get_file_contents", "README.md"),
            ApiState.ToolFinished("get_file_contents", "README.md"),
            ApiState.ToolStarted("get_file_contents", "AGENTS.md"),
            ApiState.ToolFinished("get_file_contents", "AGENTS.md"),
            ApiState.Success("Third round."),
            ApiState.Done
        ).handleStates(
            messageFlow = messageFlow,
            turnIndex = 0,
            platformIdx = 0,
            onLoadingComplete = {}
        )

        assertEquals(
            "First round.\n\nThird round.",
            messageFlow.value.assistantMessages[0][0].content
        )
    }

    @Test
    fun `handleStates completion timestamps only the requested turn and platform`() = runBlocking {
        val originalTimestamp = 10L
        val untouchedTimestamp = 20L
        val messageFlow = MutableStateFlow(
            ChatViewModel.GroupedMessages(
                userMessages = listOf(
                    MessageV2(content = "Hello", platformType = null),
                    MessageV2(content = "Again", platformType = null)
                ),
                assistantMessages = listOf(
                    listOf(
                        MessageV2(content = "Keep me", platformType = "platform-1", createdAt = untouchedTimestamp),
                        MessageV2(content = "Stamp me", platformType = "platform-2", createdAt = originalTimestamp)
                    ),
                    listOf(
                        MessageV2(content = "Other turn", platformType = "platform-1", createdAt = untouchedTimestamp),
                        MessageV2(content = "Leave me", platformType = "platform-2", createdAt = untouchedTimestamp)
                    )
                )
            )
        )

        flowOf(ApiState.Done).handleStates(
            messageFlow = messageFlow,
            turnIndex = 0,
            platformIdx = 1,
            onLoadingComplete = {},
            currentTimeProvider = { 1234L }
        )

        assertEquals(untouchedTimestamp, messageFlow.value.assistantMessages[0][0].createdAt)
        assertEquals(1234L, messageFlow.value.assistantMessages[0][1].createdAt)
        assertEquals(untouchedTimestamp, messageFlow.value.assistantMessages[1][0].createdAt)
        assertEquals(untouchedTimestamp, messageFlow.value.assistantMessages[1][1].createdAt)
    }

    @Test
    fun `handleStates appends retry revision only when stream succeeds`() = runBlocking {
        val messageFlow = MutableStateFlow(
            ChatViewModel.GroupedMessages(
                userMessages = listOf(MessageV2(content = "Hello", platformType = null)),
                assistantMessages = listOf(
                    listOf(
                        MessageV2(
                            content = "",
                            revisions = listOf(AssistantRevision(content = "Older answer", createdAt = 5L)),
                            platformType = "platform-1"
                        )
                    )
                )
            )
        )

        flowOf(
            ApiState.Success("New answer"),
            ApiState.Done
        ).handleStates(
            messageFlow = messageFlow,
            turnIndex = 0,
            platformIdx = 0,
            onLoadingComplete = {},
            currentTimeProvider = { 1234L },
            revisionToAppendOnSuccess = AssistantRevision(content = "Previous answer", thoughts = "Previous thoughts", createdAt = 100L)
        )

        val assistantMessage = messageFlow.value.assistantMessages[0][0]
        assertEquals("New answer", assistantMessage.content)
        assertEquals(ACTIVE_REVISION_LATEST, assistantMessage.activeRevisionIndex)
        assertEquals(2, assistantMessage.revisions.size)
        assertEquals("Previous answer", assistantMessage.revisions[0].content)
        assertEquals("Previous thoughts", assistantMessage.revisions[0].thoughts)
        assertEquals("Older answer", assistantMessage.revisions[1].content)
    }

    @Test
    fun `handleStates preserves previous retry revision when stream errors`() = runBlocking {
        val messageFlow = MutableStateFlow(
            ChatViewModel.GroupedMessages(
                userMessages = listOf(MessageV2(content = "Hello", platformType = null)),
                assistantMessages = listOf(
                    listOf(
                        MessageV2(
                            content = "",
                            revisions = listOf(AssistantRevision(content = "Older answer", createdAt = 5L)),
                            platformType = "platform-1"
                        )
                    )
                )
            )
        )

        flowOf(
            ApiState.Success("Partial answer"),
            ApiState.Error("Request timed out.")
        ).handleStates(
            messageFlow = messageFlow,
            turnIndex = 0,
            platformIdx = 0,
            onLoadingComplete = {},
            revisionToAppendOnSuccess = AssistantRevision(content = "Previous answer", createdAt = 100L)
        )

        val assistantMessage = messageFlow.value.assistantMessages[0][0]
        assertTrue(assistantMessage.content.contains("Partial answer"))
        assertEquals(2, assistantMessage.revisions.size)
        assertEquals("Previous answer", assistantMessage.revisions[0].content)
        assertEquals("Older answer", assistantMessage.revisions[1].content)
    }

    private fun singlePlatformMessageFlow() = MutableStateFlow(
        ChatViewModel.GroupedMessages(
            userMessages = listOf(MessageV2(content = "Hello", platformType = null)),
            assistantMessages = listOf(
                listOf(MessageV2(content = "", platformType = "platform-1"))
            )
        )
    )
}
