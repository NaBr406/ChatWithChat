package cn.nabr.chatwithchat.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import cn.nabr.chatwithchat.data.notification.AppNotificationManager
import cn.nabr.chatwithchat.data.schedule.ChatTaskStore
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

@AndroidEntryPoint
class ScheduledTaskRetryReceiver : BroadcastReceiver() {
    @Inject
    lateinit var taskStore: ChatTaskStore

    @Inject
    lateinit var notifications: AppNotificationManager

    override fun onReceive(context: Context, intent: Intent) {
        val taskId = intent.getStringExtra(EXTRA_TASK_ID)?.takeIf(String::isNotBlank) ?: return
        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            runCatching {
                val retried = taskStore.retry(taskId)
                if (retried != null) notifications.cancelScheduledNotification(taskId)
            }.onFailure { error ->
                android.util.Log.w(TAG, "Could not retry scheduled task $taskId", error)
            }
            pendingResult.finish()
        }
    }

    companion object {
        const val EXTRA_TASK_ID = "scheduled_task_id"
        private const val TAG = "ScheduledTaskRetry"
    }
}
