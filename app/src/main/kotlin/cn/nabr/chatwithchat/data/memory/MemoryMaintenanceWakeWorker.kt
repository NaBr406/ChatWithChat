package cn.nabr.chatwithchat.data.memory

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ListenableWorker
import androidx.work.WorkerParameters
import dagger.hilt.android.EntryPointAccessors

class MemoryMaintenanceWakeWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): ListenableWorker.Result = ListenableWorker.Result.success()

    companion object {
        internal const val INPUT_FAMILY = "memory_maintenance_family"
    }
}

private fun MemoryMaintenanceWorkerDisposition.toWakeWorkerResult(): ListenableWorker.Result = when (this) {
    MemoryMaintenanceWorkerDisposition.SUCCESS -> ListenableWorker.Result.success()
    MemoryMaintenanceWorkerDisposition.RETRY -> ListenableWorker.Result.retry()
    MemoryMaintenanceWorkerDisposition.FAILURE -> ListenableWorker.Result.failure()
}
