package cn.nabr.chatwithchat.data.repository

import cn.nabr.chatwithchat.data.database.entity.ChatRoomV2
import cn.nabr.chatwithchat.data.database.entity.MemoryProposal
import cn.nabr.chatwithchat.data.database.entity.MessageV2
import cn.nabr.chatwithchat.data.database.entity.PlatformV2
import cn.nabr.chatwithchat.data.debug.PromptTraceStore
import cn.nabr.chatwithchat.data.history.ChatHistoryIndexCoordinator
import cn.nabr.chatwithchat.data.history.ChatHistoryRetriever
import cn.nabr.chatwithchat.data.memory.MemoryActivityLogger
import cn.nabr.chatwithchat.data.memory.MemoryCompletedTurnInput
import cn.nabr.chatwithchat.data.memory.MemoryDailyDistillationScheduler
import cn.nabr.chatwithchat.data.memory.MemoryFileStore
import cn.nabr.chatwithchat.data.memory.MemoryLongTermConsolidationScheduler
import cn.nabr.chatwithchat.data.memory.MemoryPromptBuilder
import cn.nabr.chatwithchat.data.memory.MemoryProposalStore
import cn.nabr.chatwithchat.data.memory.MemoryRetriever
import cn.nabr.chatwithchat.data.memory.MemoryTurnBatchCoordinator
import cn.nabr.chatwithchat.data.memory.MemoryTurnBatchScheduler
import cn.nabr.chatwithchat.data.memory.MemoryTurnRecordingResult
import cn.nabr.chatwithchat.data.memory.PreparedMemoryContext
import kotlinx.coroutines.flow.Flow

/** Android local-memory adapter backed by the production Room/File/Memory services. */
internal class RetiredLocalMemoryRepository(
    memoryPromptBuilder: MemoryPromptBuilder,
    memoryRetriever: MemoryRetriever? = null,
    memoryFileStore: MemoryFileStore? = null,
    memoryTurnBatchCoordinator: MemoryTurnBatchCoordinator? = null,
    memoryTurnBatchScheduler: MemoryTurnBatchScheduler? = null,
    memoryProposalStore: MemoryProposalStore? = null,
    memoryDailyDistillationScheduler: MemoryDailyDistillationScheduler? = null,
    memoryLongTermConsolidationScheduler: MemoryLongTermConsolidationScheduler? = null,
    promptTraceStore: PromptTraceStore? = null,
    activityLogger: MemoryActivityLogger = MemoryActivityLogger.None,
    chatHistoryRetriever: ChatHistoryRetriever? = null,
    chatHistoryIndexCoordinator: ChatHistoryIndexCoordinator? = null
) : MemoryRepository {
    private val delegate = MemoryRepositoryImpl(
        memoryPromptBuilder = memoryPromptBuilder,
        memoryRetriever = memoryRetriever,
        memoryFileStore = memoryFileStore,
        memoryTurnBatchCoordinator = memoryTurnBatchCoordinator,
        memoryTurnBatchScheduler = memoryTurnBatchScheduler,
        memoryProposalStore = memoryProposalStore,
        memoryDailyDistillationScheduler = memoryDailyDistillationScheduler,
        memoryLongTermConsolidationScheduler = memoryLongTermConsolidationScheduler,
        promptTraceStore = promptTraceStore,
        activityLogger = activityLogger,
        chatHistoryRetriever = chatHistoryRetriever,
        chatHistoryIndexCoordinator = chatHistoryIndexCoordinator
    )

    override suspend fun onMemoryEnabledChanged(enabled: Boolean) {
        delegate.onMemoryEnabledChanged(enabled)
    }

    override suspend fun recordUserActivity(chatId: Int, activityAt: Long) {
        delegate.recordUserActivity(chatId, activityAt)
    }

    override suspend fun recordCompletedTurn(input: MemoryCompletedTurnInput): MemoryTurnRecordingResult =
        delegate.recordCompletedTurn(input)

    override suspend fun bindApprovedMemoryProposals(turnKey: String, now: Long): List<MemoryProposal> =
        delegate.bindApprovedMemoryProposals(turnKey, now)

    override suspend fun prepareMemoryContext(
        chatRoom: ChatRoomV2,
        userMessages: List<MessageV2>,
        assistantMessages: List<List<MessageV2>>,
        memoryPlatform: PlatformV2?
    ): PreparedMemoryContext = delegate.prepareMemoryContext(
        chatRoom = chatRoom,
        userMessages = userMessages,
        assistantMessages = assistantMessages,
        memoryPlatform = memoryPlatform
    )

    override suspend fun getLongTermMarkdown(): String = delegate.getLongTermMarkdown()

    override fun observeLongTermMarkdown(): Flow<String> = delegate.observeLongTermMarkdown()
}
