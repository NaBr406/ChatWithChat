package cn.nabr.chatwithchat.data.notification

import android.content.Context
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

internal fun updateScheduledTaskAttention(
    current: Set<String>,
    taskId: String,
    unread: Boolean
): Set<String> = if (unread) current + taskId else current - taskId

@Singleton
class ScheduledTaskAttentionStore @Inject constructor(
    @ApplicationContext context: Context
) {
    private val preferences = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
    private val updateLock = Any()
    private val _unreadTaskIds = MutableStateFlow(loadIds())
    val unreadTaskIds: StateFlow<Set<String>> = _unreadTaskIds.asStateFlow()

    fun markUnread(taskId: String) {
        update(taskId, unread = true)
    }

    fun markRead(taskId: String) {
        update(taskId, unread = false)
    }

    private fun update(taskId: String, unread: Boolean) {
        synchronized(updateLock) {
            val current = _unreadTaskIds.value
            val next = updateScheduledTaskAttention(current, taskId, unread)
            if (next == current) return

            // This set is the recovery path when the OS notification was unavailable. Use commit()
            // so a process kill immediately after a failed task cannot lose the attention marker.
            // The in-memory state is still updated when the disk write fails, allowing the current
            // process to show the failure and making the write failure visible in logcat.
            val persisted = preferences.edit()
                .putStringSet(KEY_UNREAD_TASK_IDS, next)
                .commit()
            if (!persisted) {
                Log.w(TAG, "Could not persist scheduled task attention state")
            }
            _unreadTaskIds.value = next
        }
    }

    private fun loadIds(): Set<String> =
        preferences.getStringSet(KEY_UNREAD_TASK_IDS, emptySet()).orEmpty().toSet()

    private companion object {
        const val TAG = "ScheduledTaskAttention"
        const val PREFERENCES_NAME = "scheduled_task_attention"
        const val KEY_UNREAD_TASK_IDS = "unread_task_ids"
    }
}
