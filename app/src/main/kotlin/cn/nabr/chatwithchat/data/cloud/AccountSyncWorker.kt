package cn.nabr.chatwithchat.data.cloud

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import cn.nabr.chatwithchat.presentation.ui.chat.MainCloudConversationHost
import kotlinx.coroutines.CancellationException

class AccountSyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = try {
        val session = MainCloudConversationHost.forApplication(applicationContext)
        if (session.synchronizeAccountNow()) Result.success() else Result.retry()
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (failure: Exception) {
        android.util.Log.w("AccountSyncWorker", "Account sync did not finish", failure)
        Result.retry()
    }
}
