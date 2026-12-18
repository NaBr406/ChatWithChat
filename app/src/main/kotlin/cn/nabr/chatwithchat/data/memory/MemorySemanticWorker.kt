package cn.nabr.chatwithchat.data.memory

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ListenableWorker
import androidx.work.WorkerParameters

class MemorySemanticWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    // Stale scheduled work finishes without constructing the old graph or
    // clearing its local database/files.
    override suspend fun doWork(): ListenableWorker.Result = ListenableWorker.Result.success()
}
