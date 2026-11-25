package cn.nabr.chatwithchat.di

import android.content.Context
import cn.nabr.chatwithchat.data.database.dao.ChatRoomV2Dao
import cn.nabr.chatwithchat.data.database.dao.MemoryProposalDao
import cn.nabr.chatwithchat.data.database.dao.MessageV2Dao
import cn.nabr.chatwithchat.data.memory.MarkdownLexicalRetriever
import cn.nabr.chatwithchat.data.memory.MemoryCorpusSnapshotter
import cn.nabr.chatwithchat.data.memory.MemoryProposalStore
import cn.nabr.chatwithchat.data.memory.RoomMemoryProposalStore
import cn.nabr.chatwithchat.data.repository.SettingRepository
import cn.nabr.chatwithchat.data.schedule.ChatTaskStore
import cn.nabr.chatwithchat.data.sticker.StickerRepository
import cn.nabr.chatwithchat.data.tool.AndroidAlarmLauncher
import cn.nabr.chatwithchat.data.tool.AndroidDeviceLocationReader
import cn.nabr.chatwithchat.data.tool.AndroidScheduleEventLauncher
import cn.nabr.chatwithchat.data.tool.AndroidToolPermissionChecker
import cn.nabr.chatwithchat.data.tool.AskUserQuestionBroker
import cn.nabr.chatwithchat.data.tool.BuiltInTools
import cn.nabr.chatwithchat.data.tool.ChatTaskAction
import cn.nabr.chatwithchat.data.tool.ChatTaskToolProvider
import cn.nabr.chatwithchat.data.tool.JsonToolCallParser
import cn.nabr.chatwithchat.data.tool.NoOpToolAuditSink
import cn.nabr.chatwithchat.data.tool.SearchMemoryToolProvider
import cn.nabr.chatwithchat.data.tool.ToolApprovalAuthority
import cn.nabr.chatwithchat.data.tool.ToolApprovalBroker
import cn.nabr.chatwithchat.data.tool.ToolApprovalCoordinator
import cn.nabr.chatwithchat.data.tool.ToolApprovalSessionGrants
import cn.nabr.chatwithchat.data.tool.ToolAuditSink
import cn.nabr.chatwithchat.data.tool.ToolAutoApprovalPolicy
import cn.nabr.chatwithchat.data.tool.ToolExecutionContextFactory
import cn.nabr.chatwithchat.data.tool.ToolExecutor
import cn.nabr.chatwithchat.data.tool.ToolLoopOrchestrator
import cn.nabr.chatwithchat.data.tool.ToolPermissionChecker
import cn.nabr.chatwithchat.data.tool.ToolProvider
import cn.nabr.chatwithchat.data.tool.ToolRegistry
import cn.nabr.chatwithchat.data.visual.VisualAssetRepository
import cn.nabr.chatwithchat.data.websearch.WebPageExtractor
import cn.nabr.chatwithchat.data.websearch.WebSearchRepository
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton
import kotlin.jvm.JvmSuppressWildcards

@Module
@InstallIn(SingletonComponent::class)
object ToolModule {
    @Provides
    @Singleton
    fun provideToolProviders(
        webSearchRepository: WebSearchRepository,
        webPageExtractor: WebPageExtractor,
        stickerRepository: StickerRepository,
        memoryProposalStore: MemoryProposalStore,
        visualAssetRepository: VisualAssetRepository,
        askUserQuestionBroker: AskUserQuestionBroker,
        chatRoomDao: ChatRoomV2Dao,
        messageDao: MessageV2Dao,
        memoryCorpusSnapshotter: MemoryCorpusSnapshotter,
        markdownLexicalRetriever: MarkdownLexicalRetriever,
        settingRepository: SettingRepository,
        chatTaskStore: ChatTaskStore,
        @ApplicationContext context: Context
    ): List<ToolProvider> = BuiltInTools(
        webSearchRepository,
        webPageExtractor,
        AndroidDeviceLocationReader(context),
        AndroidScheduleEventLauncher(context),
        AndroidAlarmLauncher(context),
        stickerRepository,
        memoryProposalStore,
        visualAssetRepository,
        askUserQuestionBroker,
        chatRoomDao,
        messageDao
    ).providers() +
        SearchMemoryToolProvider(memoryCorpusSnapshotter, markdownLexicalRetriever, settingRepository::fetchMemoryEnabled) +
        ChatTaskAction.entries.map { ChatTaskToolProvider(it, chatTaskStore) }

    @Provides
    @Singleton
    fun provideMemoryProposalStore(dao: MemoryProposalDao): MemoryProposalStore = RoomMemoryProposalStore(dao)

    @Provides
    @Singleton
    fun provideToolRegistry(toolProviders: List<@JvmSuppressWildcards ToolProvider>): ToolRegistry =
        ToolRegistry(toolProviders)

    @Provides
    @Singleton
    fun provideToolPermissionChecker(
        @ApplicationContext context: Context
    ): ToolPermissionChecker = AndroidToolPermissionChecker(context)

    @Provides
    @Singleton
    fun provideToolApprovalAuthority(): ToolApprovalAuthority = ToolApprovalAuthority()

    @Provides
    @Singleton
    fun provideToolApprovalSessionGrants(): ToolApprovalSessionGrants = ToolApprovalSessionGrants()

    @Provides
    @Singleton
    fun provideToolApprovalBroker(
        coordinator: ToolApprovalCoordinator,
        sessionGrants: ToolApprovalSessionGrants,
        autoApprovalPolicy: ToolAutoApprovalPolicy
    ): ToolApprovalBroker = ToolApprovalBroker(coordinator, sessionGrants, autoApprovalPolicy)

    @Provides
    @Singleton
    fun provideToolExecutionContextFactory(): ToolExecutionContextFactory = ToolExecutionContextFactory()

    @Provides
    @Singleton
    fun provideToolAuditSink(): ToolAuditSink = NoOpToolAuditSink

    @Provides
    @Singleton
    fun provideToolExecutor(
        toolRegistry: ToolRegistry,
        toolPermissionChecker: ToolPermissionChecker,
        toolApprovalAuthority: ToolApprovalAuthority,
        toolExecutionContextFactory: ToolExecutionContextFactory,
        toolAuditSink: ToolAuditSink
    ): ToolExecutor = ToolExecutor(
        toolRegistry = toolRegistry,
        permissionChecker = toolPermissionChecker,
        approvalAuthority = toolApprovalAuthority,
        executionContextFactory = toolExecutionContextFactory,
        auditSink = toolAuditSink
    )

    @Provides
    @Singleton
    fun provideJsonToolCallParser(): JsonToolCallParser = JsonToolCallParser()

    @Provides
    @Singleton
    fun provideToolLoopOrchestrator(
        toolExecutor: ToolExecutor,
        jsonToolCallParser: JsonToolCallParser,
        toolApprovalBroker: ToolApprovalBroker
    ): ToolLoopOrchestrator = ToolLoopOrchestrator(
        toolExecutor = toolExecutor,
        jsonToolCallParser = jsonToolCallParser,
        toolApprovalBroker = toolApprovalBroker
    )
}
