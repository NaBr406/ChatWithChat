package cn.nabr.chatwithchat.presentation.ui.chat

import cn.nabr.chatwithchat.data.database.ChatDatabaseV2
import cn.nabr.chatwithchat.data.database.entity.MessageV2
import cn.nabr.chatwithchat.data.history.ChatHistoryIndexCoordinator
import cn.nabr.chatwithchat.data.model.coerceReasoningModeForModel
import cn.nabr.chatwithchat.data.model.defaultReasoningMode
import cn.nabr.chatwithchat.data.notification.AppNotificationManager
import cn.nabr.chatwithchat.data.repository.ChatRepository
import cn.nabr.chatwithchat.data.repository.SettingRepository
import cn.nabr.chatwithchat.data.schedule.ChatTaskStore
import cn.nabr.chatwithchat.data.textskill.ChatRequestContext
import cn.nabr.chatwithchat.util.StreamTerminalOutcome
import java.time.Instant
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext

internal fun scheduledTaskFailureDetail(error: String): String =
    error.trim().take(240).ifBlank { "执行失败" }

class ScheduledChatRunner @Inject constructor(
    private val store: ChatTaskStore,
    private val db: ChatDatabaseV2,
    private val chats: ChatRepository,
    private val settings: SettingRepository,
    private val history: ChatHistoryIndexCoordinator,
    private val coordinator: ChatTurnCoordinator,
    private val notifications: AppNotificationManager
) {
    /** False asks WorkManager to retry, typically because the user is chatting in this room. */
    suspend fun run(id: String, due: Long): Boolean {
        val task = store.get(id) ?: return true
        if (store.isCloudDelegated(id)) {
            store.cancelLocalWork(id)
            return true
        }
        if (task.lastRunAt == due && task.lastStatus == ChatTaskStore.RUNNING) {
            // A restarted worker must not replay a model request already submitted by the old process.
            if (store.finish(id, due, ChatTaskStore.STATUS_INTERRUPTED)) {
                notifications.showScheduledFailure(
                    taskId = task.taskId,
                    title = task.title,
                    error = scheduledTaskFailureDetail(ChatTaskStore.STATUS_INTERRUPTED),
                    chatId = task.chatId,
                    allowRetry = true
                )
            }
            return true
        }
        if (task.chatId == null || !task.enabled || task.nextRunAt != due) return true
        if (Instant.now().epochSecond < due) return false
        val key = turnKeyFor(task.chatId, "")
        if (coordinator.isLive(key)) return false
        val room = db.chatRoomDao().getHistoryByIds(listOf(task.chatId)).singleOrNull() ?: return true
        val messages = chats.groupedMessagesFor(room.id, room.activeBranchHeadId)
        val configs = chats.fetchChatPlatformModels(room.id)
        val recentPlatform = messages.assistantMessages.lastOrNull()?.firstOrNull()?.platformType
        val platforms = settings.fetchPlatformV2s().filter { it.enabled }.associateBy { it.uid }
        val platform = (listOfNotNull(recentPlatform).filter { it in room.enabledPlatform } + room.enabledPlatform)
            .firstNotNullOfOrNull { platforms[it] }
        if (platform == null) {
            if (store.claim(id, due) != null && store.finish(id, due, "会话没有可用模型")) {
                notifications.showScheduledFailure(
                    taskId = task.taskId,
                    title = task.title,
                    error = scheduledTaskFailureDetail("会话没有可用模型"),
                    chatId = task.chatId,
                    allowRetry = true
                )
            }
            return true
        }
        val config = configs[platform.uid]
        val selected = platform.copy(model = config?.model?.ifBlank { platform.model } ?: platform.model)
        val userMessage = MessageV2(chatId = room.id, content = task.prompt, platformType = null)
        val seed = messages.copy(
            userMessages = messages.userMessages + userMessage,
            assistantMessages = messages.assistantMessages + listOf(listOf(createEmptyAssistantMessage(room.id, platform.uid)))
        )
        var claimed = false
        var retry = false
        var failure = "执行中断"
        val request = ChatTurnCoordinator.TurnRequest(
            chatRoom = MutableStateFlow(room),
            chatPlatformModels = MutableStateFlow(configs),
            seedMessages = seed,
            seedLoadingStates = listOf(ChatViewModel.LoadingState.Loading),
            turnIndex = messages.userMessages.size,
            platformIndex = 0,
            saveScheduledTurn = { result, outcome ->
                val reply = result.assistantMessages.last().single()
                val status = when (outcome) {
                    StreamTerminalOutcome.Success -> "已完成"
                    StreamTerminalOutcome.Cancelled -> "已停止"
                    else -> "执行失败"
                }
                val pair = listOf(result.userMessages.last(), reply)
                failure = "回复未能保存"
                if (claimed && store.finish(id, due, status, pair)) {
                    history.enqueueChatReconciliation(room.id)
                    notifications.showScheduledReminder(task.taskId, task.title, reply.content.take(240).ifBlank { status }, room.id)
                    room
                } else {
                    null
                }
            }
        )
        val turn = coordinator.start(key, request) { live ->
            try {
                // The foreground turn may have completed while this worker was reading its snapshot.
                if (chats.groupedMessagesFor(room.id, room.activeBranchHeadId) != messages) {
                    retry = true
                    throw CancellationException("chat_changed")
                }
                val current = store.claim(id, due) ?: throw CancellationException("stale_occurrence")
                claimed = true
                live.messagesFlow.value = seed.copy(userMessages = messages.userMessages + userMessage.copy(content = current.prompt))
                coordinator.generateReply(
                    live,
                    selected,
                    selected.coerceReasoningModeForModel(config?.reasoningMode ?: selected.defaultReasoningMode()),
                    ChatRequestContext(scheduledExecution = true)
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                retry = !claimed
                failure = error.localizedMessage?.take(200) ?: "执行失败"
                throw CancellationException("scheduled_generation_failed", error)
            }
        } ?: return false
        val job = requireNotNull(turn.job)
        try {
            job.join()
        } finally {
            withContext(NonCancellable) {
                job.cancelAndJoin()
                if (claimed && store.finish(id, due, failure)) {
                    notifications.showScheduledFailure(
                        taskId = task.taskId,
                        title = task.title,
                        error = scheduledTaskFailureDetail(failure),
                        chatId = task.chatId,
                        allowRetry = true
                    )
                }
            }
        }
        return !retry
    }
}
