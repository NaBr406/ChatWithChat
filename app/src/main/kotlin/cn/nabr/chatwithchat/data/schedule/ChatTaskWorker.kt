package cn.nabr.chatwithchat.data.schedule

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import cn.nabr.chatwithchat.presentation.ui.chat.ScheduledChatRunner
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CancellationException

class ChatTaskWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val taskId = inputData.getString("task") ?: return Result.failure()
        val due = inputData.getLong("due", -1)
        return try {
            val runner = EntryPointAccessors.fromApplication(applicationContext, ChatTaskEntryPoint::class.java).runner()
            if (runner.run(taskId, due)) Result.success() else Result.retry()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            android.util.Log.w("ChatTaskWorker", "Scheduled task could not finish", error)
            Result.retry()
        }
    }
}

@EntryPoint
@InstallIn(SingletonComponent::class)
interface ChatTaskEntryPoint {
    fun runner(): ScheduledChatRunner
}
