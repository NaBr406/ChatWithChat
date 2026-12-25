package cn.nabr.chatwithchat.presentation.ui.chat

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cn.nabr.chatwithchat.data.notification.ScheduledTaskAttentionStore
import cn.nabr.chatwithchat.data.schedule.ChatScheduledTask
import cn.nabr.chatwithchat.data.schedule.ChatScheduledTaskRun
import cn.nabr.chatwithchat.data.schedule.ChatTaskStore
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

@HiltViewModel
class ChatTasksViewModel @Inject constructor(
    private val store: ChatTaskStore,
    private val attention: ScheduledTaskAttentionStore
) : ViewModel() {
    fun observe(chatId: Int?) = store.observe(chatId)
    fun observeRuns(taskId: String) = store.observeRuns(taskId)
    val unreadTaskIds = attention.unreadTaskIds

    fun markAttentionRead(taskId: String) {
        attention.markRead(taskId)
    }
    private val _error = MutableStateFlow<String?>(null)
    val error = _error.asStateFlow()

    fun clearError() {
        _error.value = null
    }

    fun edit(
        task: ChatScheduledTask,
        prompt: String,
        schedule: String,
        title: String = task.title,
        onError: () -> Unit = {},
        onSaved: () -> Unit
    ) = launchEdit(onError = onError) {
        store.update(
            requireNotNull(task.chatId),
            task.taskId,
            title = title.takeIf { it != task.title },
            prompt = prompt.takeIf { it != task.prompt },
            schedule = schedule.takeIf { it != task.schedule }
        )
        onSaved()
    }

    fun toggle(task: ChatScheduledTask) = launchEdit {
        store.update(requireNotNull(task.chatId), task.taskId, enabled = !task.enabled)
    }

    fun delete(task: ChatScheduledTask) = launchEdit { store.delete(task.chatId, task.taskId) }

    fun removeSyncedMirror(taskId: String) = launchEdit { store.removeMaterializedRemote(taskId) }

    private fun launchEdit(onError: () -> Unit = {}, action: suspend () -> Unit) = viewModelScope.launch {
        try {
            action()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            _error.value = error.localizedMessage ?: "任务更新失败"
            onError()
        }
    }
}
