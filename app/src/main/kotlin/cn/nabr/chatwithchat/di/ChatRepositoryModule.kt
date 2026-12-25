package cn.nabr.chatwithchat.di

import android.content.Context
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import cn.nabr.chatwithchat.data.cloud.AccountSyncLocalRecorder
import cn.nabr.chatwithchat.data.context.ContextBuilder
import cn.nabr.chatwithchat.data.context.ContextCheckpointRepository
import cn.nabr.chatwithchat.data.context.ContextFoldScheduler
import cn.nabr.chatwithchat.data.context.OpenAINativeCompactionService
import cn.nabr.chatwithchat.data.context.ContextWindowResolver
import cn.nabr.chatwithchat.data.database.ChatDatabaseV2
import cn.nabr.chatwithchat.data.database.dao.ChatPlatformModelV2Dao
import cn.nabr.chatwithchat.data.database.dao.ChatRoomDao
import cn.nabr.chatwithchat.data.database.dao.ChatRoomV2Dao
import cn.nabr.chatwithchat.data.database.dao.MessageDao
import cn.nabr.chatwithchat.data.database.dao.MessageV2Dao
import cn.nabr.chatwithchat.data.database.dao.TextSkillDao
import cn.nabr.chatwithchat.data.debug.PromptTraceStore
import cn.nabr.chatwithchat.data.network.AnthropicAPI
import cn.nabr.chatwithchat.data.network.GoogleAPI
import cn.nabr.chatwithchat.data.network.GroqAPI
import cn.nabr.chatwithchat.data.network.OpenAIAPI
import cn.nabr.chatwithchat.data.repository.ChatRepository
import cn.nabr.chatwithchat.data.repository.ChatRepositoryImpl
import cn.nabr.chatwithchat.data.repository.SettingRepository
import cn.nabr.chatwithchat.data.tool.ToolLoopOrchestrator
import cn.nabr.chatwithchat.data.usage.UsageLedgerRecorder
import cn.nabr.chatwithchat.data.visual.VisualAssetGarbageCollector
import cn.nabr.chatwithchat.data.visual.VisualAssetRepository
import cn.nabr.chatwithchat.data.websearch.SearchDecisionService
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope

@Module
@InstallIn(SingletonComponent::class)
object ChatRepositoryModule {

    @Provides
    @Singleton
    fun provideChatRepository(
        @ApplicationContext context: Context,
        chatRoomDao: ChatRoomDao,
        messageDao: MessageDao,
        chatDatabaseV2: ChatDatabaseV2,
        accountSyncLocalRecorder: AccountSyncLocalRecorder,
        chatRoomV2Dao: ChatRoomV2Dao,
        messageV2Dao: MessageV2Dao,
        textSkillDao: TextSkillDao,
        chatPlatformModelV2Dao: ChatPlatformModelV2Dao,
        settingRepository: SettingRepository,
        openAIAPI: OpenAIAPI,
        groqAPI: GroqAPI,
        anthropicAPI: AnthropicAPI,
        googleAPI: GoogleAPI,
        attachmentUploadCoordinator: cn.nabr.chatwithchat.data.repository.AttachmentUploadCoordinator,
        contextBuilder: ContextBuilder,
        contextCheckpointRepository: ContextCheckpointRepository,
        contextFoldScheduler: ContextFoldScheduler,
        openAINativeCompactionService: OpenAINativeCompactionService,
        contextWindowResolver: ContextWindowResolver,
        toolLoopOrchestrator: ToolLoopOrchestrator,
        searchDecisionService: SearchDecisionService,
        promptTraceStore: PromptTraceStore,
        visualAssetRepository: VisualAssetRepository,
        visualAssetGarbageCollector: VisualAssetGarbageCollector,
        usageLedgerRecorder: UsageLedgerRecorder,
        @ApplicationScope applicationScope: CoroutineScope
    ): ChatRepository = ChatRepositoryImpl(
        context,
        chatRoomDao,
        messageDao,
        chatRoomV2Dao,
        messageV2Dao,
        chatPlatformModelV2Dao,
        settingRepository,
        openAIAPI,
        groqAPI,
        anthropicAPI,
        googleAPI,
        attachmentUploadCoordinator,
        contextBuilder,
        toolLoopOrchestrator,
        contextCheckpointRepository = contextCheckpointRepository,
        contextWindowResolver = contextWindowResolver,
        contextFoldScheduler = contextFoldScheduler,
        openAINativeCompactionService = openAINativeCompactionService,
        searchDecisionService = searchDecisionService,
        chatDatabaseV2 = chatDatabaseV2,
        accountSyncLocalRecorder = accountSyncLocalRecorder,
        promptTraceStore = promptTraceStore,
        applicationScope = applicationScope,
        textSkillDao = textSkillDao,
        visualAssetRepository = visualAssetRepository,
        visualAssetGarbageCollector = visualAssetGarbageCollector,
        usageLedgerRecorder = usageLedgerRecorder
    )
}
