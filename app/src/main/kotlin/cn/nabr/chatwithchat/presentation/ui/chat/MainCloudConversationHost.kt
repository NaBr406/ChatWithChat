package cn.nabr.chatwithchat.presentation.ui.chat

import android.content.Context
import cn.nabr.chatwithchat.R
import cn.nabr.chatwithchat.data.cloud.AutomaticLegacyMigration
import cn.nabr.chatwithchat.data.cloud.LegacyMigrationEntryPoint
import dagger.hilt.android.EntryPointAccessors
import cn.nabr.chatwithchat.data.cloud.CloudChatOrigin
import cn.nabr.chatwithchat.data.cloud.CloudChatTlsTrust
import cn.nabr.chatwithchat.data.cloud.CloudThreadCacheStore
import cn.nabr.chatwithchat.data.cloud.MAIN_CLOUD_AVATAR_CACHE_FILE
import cn.nabr.chatwithchat.data.cloud.MAIN_CLOUD_BOOTSTRAP_CACHE_FILE
import cn.nabr.chatwithchat.data.cloud.MAIN_CLOUD_MEMORY_OVERVIEW_CACHE_FILE
import cn.nabr.chatwithchat.data.cloud.MAIN_CLOUD_USAGE_CACHE_FILE
import cn.nabr.chatwithchat.data.cloud.MainCloudBootstrapCacheStore
import cn.nabr.chatwithchat.data.cloud.MainCloudMemoryCacheStore
import cn.nabr.chatwithchat.data.cloud.MainCloudProfile
import cn.nabr.chatwithchat.data.cloud.MAIN_CLOUD_PROFILE_FILE
import cn.nabr.chatwithchat.data.cloud.MainCloudProfileStore
import cn.nabr.chatwithchat.data.cloud.MainCloudSessionStore
import cn.nabr.chatwithchat.data.cloud.MainCloudUsageCacheStore
import cn.nabr.chatwithchat.data.cloud.RoomCloudThreadCacheBackend
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** Share one active cloud account across Android navigation, never per local Room chat. */
internal object MainCloudConversationHost {
    private var controller: MainCloudConversation? = null

    @Synchronized
    fun forApplication(context: Context): MainCloudConversation = controller ?: run {
        val app = context.applicationContext
        val folder = app.noBackupFilesDir
        val migration = AutomaticLegacyMigration(File(app.filesDir, "legacy-account-migration-v1"))
        val entry = EntryPointAccessors.fromApplication(app, LegacyMigrationEntryPoint::class.java)
        MainCloudConversation(
            CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
            MainCloudProfileStore(File(folder, MAIN_CLOUD_PROFILE_FILE)),
            MainCloudSessionStore(File(folder, "cloud-session-v1")),
            bootstrapCacheStore = MainCloudBootstrapCacheStore(
                File(folder, MAIN_CLOUD_BOOTSTRAP_CACHE_FILE),
                File(folder, MAIN_CLOUD_AVATAR_CACHE_FILE)
            ),
            memoryCacheStore = MainCloudMemoryCacheStore(
                File(folder, MAIN_CLOUD_MEMORY_OVERVIEW_CACHE_FILE)
            ),
            usageCacheStore = MainCloudUsageCacheStore(
                File(folder, MAIN_CLOUD_USAGE_CACHE_FILE)
            ),
            threadCacheStore = CloudThreadCacheStore(RoomCloudThreadCacheBackend(entry.cloudThreadCacheDao())),
            migrate = { owner, client, onProgress ->
                migration.run(owner, entry.legacySources(), onProgress, client::importLegacy)
            },
            connections = entry.accountConnections(),
            accountSyncDao = entry.accountSyncDao(),
            accountSyncLocalRecorder = entry.accountSyncLocalRecorder(),
            accountSyncMaterializer = entry.accountSyncMaterializer(),
            legacyMigration = migration,
            initialProfile = {
                val origin = CloudChatOrigin.parse("https://43.142.246.162:8787")
                val pem = context.applicationContext.resources.openRawResource(R.raw.cwc_account_leaf).use { it.readBytes() }
                val trust = CloudChatTlsTrust.parse(pem)
                require(trust.isValidFor(origin))
                MainCloudProfile(origin, trust)
            }
        ).also {
            controller = it
            it.restoreSavedSession()
        }
    }
}
