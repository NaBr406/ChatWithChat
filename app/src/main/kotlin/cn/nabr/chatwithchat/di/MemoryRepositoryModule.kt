package cn.nabr.chatwithchat.di

import android.content.Context
import cn.nabr.chatwithchat.data.database.dao.MemoryActivityLogDao
import cn.nabr.chatwithchat.data.database.dao.MemoryLongTermConsolidationDao
import cn.nabr.chatwithchat.data.database.dao.MemoryMaintenanceJobDao
import cn.nabr.chatwithchat.data.database.dao.MemoryRecoveryDao
import cn.nabr.chatwithchat.data.database.dao.MemoryTurnBatchDao
import cn.nabr.chatwithchat.data.debug.PromptTraceStore
import cn.nabr.chatwithchat.data.history.ChatHistoryIndexCoordinator
import cn.nabr.chatwithchat.data.history.ChatHistoryRetriever
import cn.nabr.chatwithchat.data.memory.FileMemoryMaintenanceFailureResponseStore
import cn.nabr.chatwithchat.data.memory.HybridMemoryRetriever
import cn.nabr.chatwithchat.data.memory.LlmMemoryIntelligence
import cn.nabr.chatwithchat.data.memory.MarkdownLexicalRetriever
import cn.nabr.chatwithchat.data.memory.MarkdownMemoryCodec
import cn.nabr.chatwithchat.data.memory.MemoryActivityLogger
import cn.nabr.chatwithchat.data.memory.MemoryBatchConsolidationService
import cn.nabr.chatwithchat.data.memory.MemoryChunker
import cn.nabr.chatwithchat.data.memory.MemoryCorpusSnapshotter
import cn.nabr.chatwithchat.data.memory.MemoryDailyDistillationOperationController
import cn.nabr.chatwithchat.data.memory.MemoryDailyEvidenceRetentionService
import cn.nabr.chatwithchat.data.memory.MemoryDailyDistillationRecoveryFinalizer
import cn.nabr.chatwithchat.data.memory.MemoryDailyDistillationScheduler
import cn.nabr.chatwithchat.data.memory.MemoryDailyDistillationService
import cn.nabr.chatwithchat.data.memory.MemoryFilePaths
import cn.nabr.chatwithchat.data.memory.MemoryFileStore
import cn.nabr.chatwithchat.data.memory.MemoryIndexSyncService
import cn.nabr.chatwithchat.data.memory.MemoryIndexSynchronizer
import cn.nabr.chatwithchat.data.memory.MemoryIntelligence
import cn.nabr.chatwithchat.data.memory.MemoryLongTermConsolidationOperationController
import cn.nabr.chatwithchat.data.memory.MemoryLongTermConsolidationRecoveryFinalizer
import cn.nabr.chatwithchat.data.memory.MemoryLongTermConsolidationScheduler
import cn.nabr.chatwithchat.data.memory.MemoryLongTermConsolidationService
import cn.nabr.chatwithchat.data.memory.MemoryMaintenanceCorpusReader
import cn.nabr.chatwithchat.data.memory.MemoryMaintenanceEventSink
import cn.nabr.chatwithchat.data.memory.MemoryMaintenanceFailureResponseStore
import cn.nabr.chatwithchat.data.memory.MemoryMaintenanceLeaseWatchdog
import cn.nabr.chatwithchat.data.memory.MemoryMaintenanceNotificationEventSink
import cn.nabr.chatwithchat.data.memory.MemoryMaintenanceNotificationPolicy
import cn.nabr.chatwithchat.data.memory.MemoryMaintenanceScheduler
import cn.nabr.chatwithchat.data.memory.MemoryMaintenanceWorkEnqueuer
import cn.nabr.chatwithchat.data.memory.MemoryMaintenanceWorkScheduler
import cn.nabr.chatwithchat.data.memory.MemoryModelDependencyNotifier
import cn.nabr.chatwithchat.data.memory.MemoryModelResolver
import cn.nabr.chatwithchat.data.usage.UsageLedgerRecorder
import cn.nabr.chatwithchat.data.memory.SchedulerMemoryModelDependencyNotifier
import cn.nabr.chatwithchat.data.memory.MemoryMutationCoordinator
import cn.nabr.chatwithchat.data.memory.MemoryMutationRecoveryService
import cn.nabr.chatwithchat.data.memory.MemoryPromptBuilder
import cn.nabr.chatwithchat.data.memory.MemoryRetriever
import cn.nabr.chatwithchat.data.memory.MemoryTurnBatchCoordinator
import cn.nabr.chatwithchat.data.memory.MemoryTurnBatchScheduler
import cn.nabr.chatwithchat.data.memory.MemoryProposalStore
import cn.nabr.chatwithchat.data.memory.MemoryVectorIndexBootstrapService
import cn.nabr.chatwithchat.data.memory.MemoryVectorIndexRecoveryService
import cn.nabr.chatwithchat.data.memory.MemoryVectorRecallRepairTrigger
import cn.nabr.chatwithchat.data.memory.MemoryVectorRecallStateSource
import cn.nabr.chatwithchat.data.memory.RoomMemoryActivityLogger
import cn.nabr.chatwithchat.data.memory.RoomMemoryVectorRecallStateSource
import cn.nabr.chatwithchat.data.memory.WorkEnqueuingMemoryVectorRecallRepairTrigger
import cn.nabr.chatwithchat.data.memory.embedding.MemoryEmbeddingArtifactInstaller
import cn.nabr.chatwithchat.data.memory.embedding.MemoryEmbeddingCapabilitySource
import cn.nabr.chatwithchat.data.memory.embedding.MutableMemoryEmbeddingCapabilitySource
import cn.nabr.chatwithchat.data.memory.embedding.ProductionMemoryEmbeddingProvisioner
import cn.nabr.chatwithchat.data.memory.vector.MemoryVectorStore
import cn.nabr.chatwithchat.data.memory.vector.MemoryVectorStoreFactory
import cn.nabr.chatwithchat.data.network.AnthropicAPI
import cn.nabr.chatwithchat.data.network.GoogleAPI
import cn.nabr.chatwithchat.data.network.OpenAIAPI
import cn.nabr.chatwithchat.data.repository.MemoryRepository
import cn.nabr.chatwithchat.data.repository.MemoryRepositoryImpl
import cn.nabr.chatwithchat.data.repository.SettingRepository
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Provider
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object MemoryRepositoryModule {

    @Provides
    @Singleton
    fun provideMemoryActivityLogger(
        memoryActivityLogDao: MemoryActivityLogDao,
        memoryMaintenanceJobDao: MemoryMaintenanceJobDao
    ): MemoryActivityLogger = RoomMemoryActivityLogger(
        logDao = memoryActivityLogDao,
        jobDao = memoryMaintenanceJobDao
    )

    @Provides
    @Singleton
    fun provideMemoryPromptBuilder(): MemoryPromptBuilder = MemoryPromptBuilder()

    @Provides
    @Singleton
    fun provideMarkdownMemoryCodec(): MarkdownMemoryCodec = MarkdownMemoryCodec()

    @Provides
    @Singleton
    fun provideMemoryFilePaths(
        @ApplicationContext context: Context
    ): MemoryFilePaths = MemoryFilePaths.fromContext(context)

    @Provides
    @Singleton
    fun provideMemoryFileStore(memoryFilePaths: MemoryFilePaths): MemoryFileStore =
        MemoryFileStore(memoryFilePaths)

    @Provides
    @Singleton
    fun provideMemoryMaintenanceFailureResponseStore(
        memoryFilePaths: MemoryFilePaths
    ): MemoryMaintenanceFailureResponseStore = FileMemoryMaintenanceFailureResponseStore(memoryFilePaths)

    @Provides
    @Singleton
    fun provideMemoryVectorStore(
        @ApplicationContext context: Context
    ): MemoryVectorStore = MemoryVectorStoreFactory(context).create()

    @Provides
    @Singleton
    fun provideMutableMemoryEmbeddingCapabilitySource(): MutableMemoryEmbeddingCapabilitySource =
        MutableMemoryEmbeddingCapabilitySource()

    @Provides
    @Singleton
    fun provideMemoryEmbeddingCapabilitySource(
        source: MutableMemoryEmbeddingCapabilitySource
    ): MemoryEmbeddingCapabilitySource = source

    @Provides
    @Singleton
    fun provideMemoryEmbeddingArtifactInstaller(
        @ApplicationContext context: Context
    ): MemoryEmbeddingArtifactInstaller = MemoryEmbeddingArtifactInstaller.fromContext(context)

    @Provides
    @Singleton
    fun provideProductionMemoryEmbeddingProvisioner(
        artifactInstaller: MemoryEmbeddingArtifactInstaller,
        capabilitySource: MutableMemoryEmbeddingCapabilitySource
    ): ProductionMemoryEmbeddingProvisioner = ProductionMemoryEmbeddingProvisioner(
        artifactInstaller = artifactInstaller,
        capabilitySource = capabilitySource
    )

    @Provides
    @Singleton
    fun provideMemoryChunker(): MemoryChunker = MemoryChunker()

    @Provides
    @Singleton
    fun provideMemoryCorpusSnapshotter(
        memoryFileStore: MemoryFileStore,
        memoryChunker: MemoryChunker
    ): MemoryCorpusSnapshotter = MemoryCorpusSnapshotter(memoryFileStore, memoryChunker)

    @Provides
    @Singleton
    fun provideMemoryIndexSyncService(
        memoryRecoveryDao: MemoryRecoveryDao,
        memoryCorpusSnapshotter: MemoryCorpusSnapshotter,
        memoryFileStore: MemoryFileStore,
        memoryVectorStore: MemoryVectorStore,
        memoryEmbeddingCapabilitySource: MemoryEmbeddingCapabilitySource
    ): MemoryIndexSyncService = MemoryIndexSynchronizer(
        recoveryDao = memoryRecoveryDao,
        snapshotSource = memoryCorpusSnapshotter,
        memoryFileStore = memoryFileStore,
        vectorStore = memoryVectorStore,
        embeddingCapabilitySource = memoryEmbeddingCapabilitySource
    )

    @Provides
    @Singleton
    fun provideMemoryVectorIndexRecoveryService(
        memoryRecoveryDao: MemoryRecoveryDao,
        memoryCorpusSnapshotter: MemoryCorpusSnapshotter,
        memoryFileStore: MemoryFileStore,
        memoryVectorStore: MemoryVectorStore,
        memoryEmbeddingCapabilitySource: MemoryEmbeddingCapabilitySource,
        memoryMaintenanceScheduler: MemoryMaintenanceScheduler
    ): MemoryVectorIndexRecoveryService = MemoryVectorIndexRecoveryService(
        recoveryDao = memoryRecoveryDao,
        snapshotSource = memoryCorpusSnapshotter,
        memoryFileStore = memoryFileStore,
        vectorStore = memoryVectorStore,
        embeddingCapabilitySource = memoryEmbeddingCapabilitySource,
        maintenanceScheduler = memoryMaintenanceScheduler
    )

    @Provides
    @Singleton
    fun provideMarkdownLexicalRetriever(
        memoryCorpusSnapshotter: MemoryCorpusSnapshotter
    ): MarkdownLexicalRetriever = MarkdownLexicalRetriever(memoryCorpusSnapshotter)

    @Provides
    @Singleton
    fun provideMemoryVectorRecallStateSource(
        memoryRecoveryDao: MemoryRecoveryDao
    ): MemoryVectorRecallStateSource = RoomMemoryVectorRecallStateSource(memoryRecoveryDao)

    @Provides
    @Singleton
    fun provideMemoryVectorRecallRepairTrigger(
        memoryMaintenanceWorkEnqueuer: MemoryMaintenanceWorkEnqueuer
    ): MemoryVectorRecallRepairTrigger =
        WorkEnqueuingMemoryVectorRecallRepairTrigger(memoryMaintenanceWorkEnqueuer)

    @Provides
    @Singleton
    fun provideHybridMemoryRetriever(
        memoryCorpusSnapshotter: MemoryCorpusSnapshotter,
        markdownLexicalRetriever: MarkdownLexicalRetriever,
        memoryVectorStore: MemoryVectorStore,
        memoryEmbeddingCapabilitySource: MemoryEmbeddingCapabilitySource,
        memoryVectorRecallStateSource: MemoryVectorRecallStateSource,
        memoryVectorRecallRepairTrigger: MemoryVectorRecallRepairTrigger
    ): HybridMemoryRetriever = HybridMemoryRetriever(
        snapshotSource = memoryCorpusSnapshotter,
        lexicalRetriever = markdownLexicalRetriever,
        vectorStore = memoryVectorStore,
        embeddingCapabilitySource = memoryEmbeddingCapabilitySource,
        vectorRecallStateSource = memoryVectorRecallStateSource,
        repairTrigger = memoryVectorRecallRepairTrigger
    )

    @Provides
    @Singleton
    fun provideMemoryRetriever(hybridMemoryRetriever: HybridMemoryRetriever): MemoryRetriever =
        hybridMemoryRetriever

    @Provides
    @Singleton
    fun provideMemoryMaintenanceCorpusReader(
        markdownLexicalRetriever: MarkdownLexicalRetriever
    ): MemoryMaintenanceCorpusReader = markdownLexicalRetriever

    @Provides
    @Singleton
    fun provideMemoryMaintenanceNotificationPolicy(): MemoryMaintenanceNotificationPolicy =
        MemoryMaintenanceNotificationPolicy()

    @Provides
    @Singleton
    fun provideMemoryMaintenanceEventSink(
        notificationEventSink: MemoryMaintenanceNotificationEventSink
    ): MemoryMaintenanceEventSink = notificationEventSink

    @Provides
    @Singleton
    fun provideMemoryMaintenanceScheduler(
        memoryMaintenanceJobDao: MemoryMaintenanceJobDao,
        memoryMaintenanceEventSink: MemoryMaintenanceEventSink
    ): MemoryMaintenanceScheduler = MemoryMaintenanceScheduler(
        jobDao = memoryMaintenanceJobDao,
        eventSink = memoryMaintenanceEventSink
    )

    @Provides
    @Singleton
    fun provideMemoryMaintenanceWorkEnqueuer(
        memoryMaintenanceWorkScheduler: MemoryMaintenanceWorkScheduler
    ): MemoryMaintenanceWorkEnqueuer = memoryMaintenanceWorkScheduler

    @Provides
    @Singleton
    fun provideMemoryModelDependencyNotifier(
        schedulerProvider: Provider<MemoryMaintenanceScheduler>,
        memoryMaintenanceWorkEnqueuer: MemoryMaintenanceWorkEnqueuer,
        modelResolverProvider: Provider<MemoryModelResolver>
    ): MemoryModelDependencyNotifier = SchedulerMemoryModelDependencyNotifier(
        schedulerProvider = schedulerProvider,
        workEnqueuer = memoryMaintenanceWorkEnqueuer,
        modelResolverProvider = modelResolverProvider
    )

    @Provides
    @Singleton
    fun provideMemoryLongTermConsolidationScheduler(
        memoryFileStore: MemoryFileStore,
        markdownMemoryCodec: MarkdownMemoryCodec,
        memoryLongTermConsolidationDao: MemoryLongTermConsolidationDao,
        memoryMaintenanceScheduler: MemoryMaintenanceScheduler,
        settingRepository: SettingRepository,
        memoryMaintenanceWorkEnqueuer: MemoryMaintenanceWorkEnqueuer,
        memoryChunker: MemoryChunker,
        memoryActivityLogger: MemoryActivityLogger
    ): MemoryLongTermConsolidationScheduler = MemoryLongTermConsolidationScheduler(
        memoryFileStore = memoryFileStore,
        markdownMemoryCodec = markdownMemoryCodec,
        checkpointDao = memoryLongTermConsolidationDao,
        maintenanceScheduler = memoryMaintenanceScheduler,
        settingRepository = settingRepository,
        workEnqueuer = memoryMaintenanceWorkEnqueuer,
        memoryChunker = memoryChunker,
        activityLogger = memoryActivityLogger
    )

    @Provides
    @Singleton
    fun provideMemoryMutationCoordinator(
        memoryRecoveryDao: MemoryRecoveryDao,
        memoryFileStore: MemoryFileStore,
        memoryMaintenanceScheduler: MemoryMaintenanceScheduler,
        memoryMaintenanceWorkEnqueuer: MemoryMaintenanceWorkEnqueuer,
        memoryLongTermConsolidationScheduler: MemoryLongTermConsolidationScheduler,
        memoryChunker: MemoryChunker
    ): MemoryMutationCoordinator = MemoryMutationCoordinator(
        recoveryDao = memoryRecoveryDao,
        memoryFileStore = memoryFileStore,
        maintenanceScheduler = memoryMaintenanceScheduler,
        workEnqueuer = memoryMaintenanceWorkEnqueuer,
        materialMutationObserver = memoryLongTermConsolidationScheduler,
        memoryChunker = memoryChunker
    )

    @Provides
    @Singleton
    fun provideMemoryVectorIndexBootstrapService(
        memoryRecoveryDao: MemoryRecoveryDao,
        memoryFileStore: MemoryFileStore,
        memoryMutationCoordinator: MemoryMutationCoordinator,
        memoryChunker: MemoryChunker
    ): MemoryVectorIndexBootstrapService = MemoryVectorIndexBootstrapService(
        recoveryDao = memoryRecoveryDao,
        memoryFileStore = memoryFileStore,
        mutationCoordinator = memoryMutationCoordinator,
        memoryChunker = memoryChunker
    )

    @Provides
    @Singleton
    fun provideMemoryMutationRecoveryService(
        memoryMutationCoordinator: MemoryMutationCoordinator,
        memoryTurnBatchDao: MemoryTurnBatchDao,
        memoryMaintenanceScheduler: MemoryMaintenanceScheduler,
        memoryDailyDistillationRecoveryFinalizer: MemoryDailyDistillationRecoveryFinalizer,
        memoryLongTermConsolidationRecoveryFinalizer: MemoryLongTermConsolidationRecoveryFinalizer
    ): MemoryMutationRecoveryService = MemoryMutationRecoveryService(
        memoryMutationCoordinator = memoryMutationCoordinator,
        turnBatchDao = memoryTurnBatchDao,
        maintenanceScheduler = memoryMaintenanceScheduler,
        dailyDistillationFinalizer = memoryDailyDistillationRecoveryFinalizer,
        longTermConsolidationFinalizer = memoryLongTermConsolidationRecoveryFinalizer
    )

    @Provides
    @Singleton
    fun provideMemoryTurnBatchCoordinator(
        memoryTurnBatchDao: MemoryTurnBatchDao,
        memoryTurnBatchScheduler: MemoryTurnBatchScheduler
    ): MemoryTurnBatchCoordinator = MemoryTurnBatchCoordinator(
        turnBatchDao = memoryTurnBatchDao,
        pendingTurnObserver = memoryTurnBatchScheduler
    )

    @Provides
    @Singleton
    fun provideMemoryTurnBatchScheduler(
        memoryTurnBatchDao: MemoryTurnBatchDao,
        memoryMaintenanceJobDao: MemoryMaintenanceJobDao,
        memoryMaintenanceScheduler: MemoryMaintenanceScheduler,
        memoryMaintenanceWorkScheduler: MemoryMaintenanceWorkEnqueuer,
        settingRepository: SettingRepository
    ): MemoryTurnBatchScheduler = MemoryTurnBatchScheduler(
        turnBatchDao = memoryTurnBatchDao,
        maintenanceJobDao = memoryMaintenanceJobDao,
        maintenanceScheduler = memoryMaintenanceScheduler,
        workEnqueuer = memoryMaintenanceWorkScheduler,
        settingRepository = settingRepository
    )

    @Provides
    @Singleton
    fun provideMemoryMaintenanceLeaseWatchdog(
        memoryTurnBatchScheduler: MemoryTurnBatchScheduler
    ): MemoryMaintenanceLeaseWatchdog = memoryTurnBatchScheduler

    @Provides
    @Singleton
    fun provideMemoryDailyDistillationScheduler(
        memoryFileStore: MemoryFileStore,
        markdownMemoryCodec: MarkdownMemoryCodec,
        memoryRecoveryDao: MemoryRecoveryDao,
        memoryMaintenanceScheduler: MemoryMaintenanceScheduler,
        settingRepository: SettingRepository,
        memoryMaintenanceWorkEnqueuer: MemoryMaintenanceWorkEnqueuer,
        memoryActivityLogger: MemoryActivityLogger
    ): MemoryDailyDistillationScheduler = MemoryDailyDistillationScheduler(
        memoryFileStore = memoryFileStore,
        markdownMemoryCodec = markdownMemoryCodec,
        recoveryDao = memoryRecoveryDao,
        maintenanceScheduler = memoryMaintenanceScheduler,
        settingRepository = settingRepository,
        workEnqueuer = memoryMaintenanceWorkEnqueuer,
        activityLogger = memoryActivityLogger
    )

    @Provides
    @Singleton
    fun provideMemoryDailyDistillationOperationController(
        markdownMemoryCodec: MarkdownMemoryCodec
    ): MemoryDailyDistillationOperationController =
        MemoryDailyDistillationOperationController(markdownMemoryCodec)

    @Provides
    @Singleton
    fun provideMemoryDailyEvidenceRetentionService(
        memoryFileStore: MemoryFileStore,
        markdownMemoryCodec: MarkdownMemoryCodec,
        memoryRecoveryDao: MemoryRecoveryDao,
        memoryMutationCoordinator: MemoryMutationCoordinator
    ): MemoryDailyEvidenceRetentionService = MemoryDailyEvidenceRetentionService(
        memoryFileStore = memoryFileStore,
        markdownMemoryCodec = markdownMemoryCodec,
        recoveryDao = memoryRecoveryDao,
        memoryMutationCoordinator = memoryMutationCoordinator
    )

    @Provides
    @Singleton
    fun provideMemoryDailyDistillationService(
        memoryRecoveryDao: MemoryRecoveryDao,
        memoryMaintenanceScheduler: MemoryMaintenanceScheduler,
        settingRepository: SettingRepository,
        memoryModelResolver: MemoryModelResolver,
        memoryIntelligence: MemoryIntelligence,
        memoryFileStore: MemoryFileStore,
        memoryDailyDistillationOperationController: MemoryDailyDistillationOperationController,
        memoryMutationCoordinator: MemoryMutationCoordinator,
        memoryDailyDistillationScheduler: MemoryDailyDistillationScheduler,
        failureResponseStore: MemoryMaintenanceFailureResponseStore,
        memoryActivityLogger: MemoryActivityLogger
    ): MemoryDailyDistillationService = MemoryDailyDistillationService(
        recoveryDao = memoryRecoveryDao,
        maintenanceScheduler = memoryMaintenanceScheduler,
        settingRepository = settingRepository,
        modelResolver = memoryModelResolver,
        memoryIntelligence = memoryIntelligence,
        memoryFileStore = memoryFileStore,
        operationController = memoryDailyDistillationOperationController,
        memoryMutationCoordinator = memoryMutationCoordinator,
        dailyDistillationScheduler = memoryDailyDistillationScheduler,
        failureResponseStore = failureResponseStore,
        activityLogger = memoryActivityLogger
    )

    @Provides
    @Singleton
    fun provideMemoryDailyDistillationRecoveryFinalizer(
        memoryDailyDistillationService: MemoryDailyDistillationService
    ): MemoryDailyDistillationRecoveryFinalizer = memoryDailyDistillationService

    @Provides
    @Singleton
    fun provideMemoryModelResolver(
        settingRepository: SettingRepository
    ): MemoryModelResolver = MemoryModelResolver(settingRepository)

    @Provides
    @Singleton
    fun provideMemoryLongTermConsolidationOperationController(
        markdownMemoryCodec: MarkdownMemoryCodec
    ): MemoryLongTermConsolidationOperationController =
        MemoryLongTermConsolidationOperationController(markdownMemoryCodec)

    @Provides
    @Singleton
    fun provideMemoryLongTermConsolidationService(
        memoryLongTermConsolidationDao: MemoryLongTermConsolidationDao,
        memoryMaintenanceScheduler: MemoryMaintenanceScheduler,
        settingRepository: SettingRepository,
        memoryModelResolver: MemoryModelResolver,
        memoryIntelligence: MemoryIntelligence,
        memoryFileStore: MemoryFileStore,
        markdownMemoryCodec: MarkdownMemoryCodec,
        operationController: MemoryLongTermConsolidationOperationController,
        memoryMutationCoordinator: MemoryMutationCoordinator,
        memoryLongTermConsolidationScheduler: MemoryLongTermConsolidationScheduler,
        failureResponseStore: MemoryMaintenanceFailureResponseStore,
        memoryActivityLogger: MemoryActivityLogger
    ): MemoryLongTermConsolidationService = MemoryLongTermConsolidationService(
        checkpointDao = memoryLongTermConsolidationDao,
        maintenanceScheduler = memoryMaintenanceScheduler,
        settingRepository = settingRepository,
        modelResolver = memoryModelResolver,
        memoryIntelligence = memoryIntelligence,
        memoryFileStore = memoryFileStore,
        markdownMemoryCodec = markdownMemoryCodec,
        operationController = operationController,
        memoryMutationCoordinator = memoryMutationCoordinator,
        longTermScheduler = memoryLongTermConsolidationScheduler,
        failureResponseStore = failureResponseStore,
        activityLogger = memoryActivityLogger
    )

    @Provides
    @Singleton
    fun provideMemoryLongTermConsolidationRecoveryFinalizer(
        service: MemoryLongTermConsolidationService
    ): MemoryLongTermConsolidationRecoveryFinalizer = service

    @Provides
    @Singleton
    fun provideMemoryBatchConsolidationService(
        memoryTurnBatchDao: MemoryTurnBatchDao,
        memoryMaintenanceScheduler: MemoryMaintenanceScheduler,
        memoryTurnBatchScheduler: MemoryTurnBatchScheduler,
        memoryProposalStore: MemoryProposalStore,
        settingRepository: SettingRepository,
        memoryModelResolver: MemoryModelResolver,
        memoryIntelligence: MemoryIntelligence,
        memoryFileStore: MemoryFileStore,
        markdownMemoryCodec: MarkdownMemoryCodec,
        memoryMaintenanceCorpusReader: MemoryMaintenanceCorpusReader,
        memoryMutationCoordinator: MemoryMutationCoordinator,
        failureResponseStore: MemoryMaintenanceFailureResponseStore,
        memoryActivityLogger: MemoryActivityLogger
    ): MemoryBatchConsolidationService = MemoryBatchConsolidationService(
        turnBatchDao = memoryTurnBatchDao,
        maintenanceScheduler = memoryMaintenanceScheduler,
        turnBatchScheduler = memoryTurnBatchScheduler,
        memoryProposalStore = memoryProposalStore,
        settingRepository = settingRepository,
        modelResolver = memoryModelResolver,
        memoryIntelligence = memoryIntelligence,
        memoryFileStore = memoryFileStore,
        markdownMemoryCodec = markdownMemoryCodec,
        memoryMaintenanceCorpusReader = memoryMaintenanceCorpusReader,
        memoryMutationCoordinator = memoryMutationCoordinator,
        failureResponseStore = failureResponseStore,
        activityLogger = memoryActivityLogger
    )

    @Provides
    @Singleton
    fun provideMemoryIntelligence(
        openAIAPI: OpenAIAPI,
        anthropicAPI: AnthropicAPI,
        googleAPI: GoogleAPI,
        memoryActivityLogger: MemoryActivityLogger,
        usageLedgerRecorder: UsageLedgerRecorder
    ): MemoryIntelligence = LlmMemoryIntelligence(
        openAIAPI = openAIAPI,
        anthropicAPI = anthropicAPI,
        googleAPI = googleAPI,
        activityLogger = memoryActivityLogger,
        usageLedgerRecorder = usageLedgerRecorder
    )

    @Provides
    @Singleton
    fun provideMemoryRepository(
        memoryPromptBuilder: MemoryPromptBuilder,
        memoryRetriever: MemoryRetriever,
        memoryFileStore: MemoryFileStore,
        memoryTurnBatchCoordinator: MemoryTurnBatchCoordinator,
        memoryTurnBatchScheduler: MemoryTurnBatchScheduler,
        memoryProposalStore: MemoryProposalStore,
        memoryDailyDistillationScheduler: MemoryDailyDistillationScheduler,
        memoryLongTermConsolidationScheduler: MemoryLongTermConsolidationScheduler,
        promptTraceStore: PromptTraceStore,
        memoryActivityLogger: MemoryActivityLogger,
        chatHistoryRetriever: ChatHistoryRetriever,
        chatHistoryIndexCoordinator: ChatHistoryIndexCoordinator
    ): MemoryRepository = MemoryRepositoryImpl(
        memoryPromptBuilder = memoryPromptBuilder,
        memoryRetriever = memoryRetriever,
        memoryFileStore = memoryFileStore,
        memoryTurnBatchCoordinator = memoryTurnBatchCoordinator,
        memoryTurnBatchScheduler = memoryTurnBatchScheduler,
        memoryProposalStore = memoryProposalStore,
        memoryDailyDistillationScheduler = memoryDailyDistillationScheduler,
        memoryLongTermConsolidationScheduler = memoryLongTermConsolidationScheduler,
        promptTraceStore = promptTraceStore,
        activityLogger = memoryActivityLogger,
        chatHistoryRetriever = chatHistoryRetriever,
        chatHistoryIndexCoordinator = chatHistoryIndexCoordinator
    )
}
