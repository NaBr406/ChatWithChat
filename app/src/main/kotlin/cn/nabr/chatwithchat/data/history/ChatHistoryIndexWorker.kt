package cn.nabr.chatwithchat.data.history

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ListenableWorker
import androidx.work.WorkerParameters
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CancellationException

class ChatHistoryIndexWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): ListenableWorker.Result = ListenableWorker.Result.success()

    private companion object {
        const val MAX_PASSES = 32
    }
}

@EntryPoint
@InstallIn(SingletonComponent::class)
interface ChatHistoryWorkerEntryPoint {
    fun chatHistoryIndexCoordinator(): ChatHistoryIndexCoordinator
}
