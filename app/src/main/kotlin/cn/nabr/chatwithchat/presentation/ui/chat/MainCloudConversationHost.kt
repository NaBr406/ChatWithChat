package cn.nabr.chatwithchat.presentation.ui.chat

import android.content.Context
import cn.nabr.chatwithchat.data.cloud.MAIN_CLOUD_PROFILE_FILE
import cn.nabr.chatwithchat.data.cloud.MainCloudProfileStore
import cn.nabr.chatwithchat.data.cloud.MainCloudSessionStore
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** Share one active cloud account across Android navigation, never per local Room chat. */
internal object MainCloudConversationHost {
    private var controller: MainCloudConversation? = null

    @Synchronized
    fun forApplication(context: Context): MainCloudConversation = controller ?: run {
        val folder = context.applicationContext.noBackupFilesDir
        MainCloudConversation(
            CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
            MainCloudProfileStore(File(folder, MAIN_CLOUD_PROFILE_FILE)),
            MainCloudSessionStore(File(folder, "cloud-session-v1"))
        ).also {
            controller = it
            it.restoreSavedSession()
        }
    }
}
