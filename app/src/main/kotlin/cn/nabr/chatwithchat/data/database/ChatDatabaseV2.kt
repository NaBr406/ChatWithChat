package cn.nabr.chatwithchat.data.database

import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import cn.nabr.chatwithchat.data.database.dao.AccountSyncDao
import cn.nabr.chatwithchat.data.database.dao.ChatHistoryDao
import cn.nabr.chatwithchat.data.database.dao.ChatPlatformModelV2Dao
import cn.nabr.chatwithchat.data.database.dao.ChatRoomV2Dao
import cn.nabr.chatwithchat.data.database.dao.CloudThreadCacheDao
import cn.nabr.chatwithchat.data.database.dao.ContextManagementDao
import cn.nabr.chatwithchat.data.database.dao.McpDao
import cn.nabr.chatwithchat.data.database.dao.MemoryActivityLogDao
import cn.nabr.chatwithchat.data.database.dao.MemoryLongTermConsolidationDao
import cn.nabr.chatwithchat.data.database.dao.MemoryMaintenanceJobDao
import cn.nabr.chatwithchat.data.database.dao.MemoryProposalDao
import cn.nabr.chatwithchat.data.database.dao.MemoryRecoveryDao
import cn.nabr.chatwithchat.data.database.dao.MemoryTurnBatchDao
import cn.nabr.chatwithchat.data.database.dao.MessageV2Dao
import cn.nabr.chatwithchat.data.database.dao.PlatformModelV2Dao
import cn.nabr.chatwithchat.data.database.dao.PlatformV2Dao
import cn.nabr.chatwithchat.data.database.dao.StickerCatalogDao
import cn.nabr.chatwithchat.data.database.dao.TextSkillDao
import cn.nabr.chatwithchat.data.database.dao.UsageDao
import cn.nabr.chatwithchat.data.database.dao.VisualAssetDao
import cn.nabr.chatwithchat.data.database.entity.AccountSyncBinding
import cn.nabr.chatwithchat.data.database.entity.AccountSyncOutbox
import cn.nabr.chatwithchat.data.database.entity.AccountSyncRemote
import cn.nabr.chatwithchat.data.database.entity.AccountSyncMaterializationIssue
import cn.nabr.chatwithchat.data.database.entity.AccountSyncResourceBinding
import cn.nabr.chatwithchat.data.database.entity.AccountSyncState
import cn.nabr.chatwithchat.data.database.entity.AssistantRevisionListConverter
import cn.nabr.chatwithchat.data.database.entity.ChatAttachmentListConverter
import cn.nabr.chatwithchat.data.database.entity.ChatHistoryBackfillCheckpointEntity
import cn.nabr.chatwithchat.data.database.entity.ChatHistoryEmbeddingCacheEntity
import cn.nabr.chatwithchat.data.database.entity.ChatHistoryIndexQueueEntity
import cn.nabr.chatwithchat.data.database.entity.ChatHistoryIndexStateEntity
import cn.nabr.chatwithchat.data.database.entity.ChatHistoryProjectionEntity
import cn.nabr.chatwithchat.data.database.entity.ChatHistoryVectorEntryEntity
import cn.nabr.chatwithchat.data.database.entity.ChatHistoryVectorSnapshotEntity
import cn.nabr.chatwithchat.data.database.entity.ChatPlatformModelV2
import cn.nabr.chatwithchat.data.database.entity.ChatRoomV2
import cn.nabr.chatwithchat.data.database.entity.CloudThreadCacheEntity
import cn.nabr.chatwithchat.data.database.entity.CloudThreadSnapshotCacheEntity
import cn.nabr.chatwithchat.data.database.entity.ContextCheckpointSegment
import cn.nabr.chatwithchat.data.database.entity.ContextNativeCompactionState
import cn.nabr.chatwithchat.data.database.entity.ContextRangeState
import cn.nabr.chatwithchat.data.database.entity.McpServerEntity
import cn.nabr.chatwithchat.data.database.entity.McpToolEntity
import cn.nabr.chatwithchat.data.database.entity.MemoryActivityLog
import cn.nabr.chatwithchat.data.database.entity.MemoryChatCheckpoint
import cn.nabr.chatwithchat.data.database.entity.MemoryCorpusState
import cn.nabr.chatwithchat.data.database.entity.MemoryDailyEvidence
import cn.nabr.chatwithchat.data.database.entity.MemoryDistillationCheckpoint
import cn.nabr.chatwithchat.data.database.entity.MemoryLongTermConsolidationCheckpoint
import cn.nabr.chatwithchat.data.database.entity.MemoryMaintenanceJob
import cn.nabr.chatwithchat.data.database.entity.MemoryMutationGroup
import cn.nabr.chatwithchat.data.database.entity.MemoryMutationReceipt
import cn.nabr.chatwithchat.data.database.entity.MemoryPendingTurn
import cn.nabr.chatwithchat.data.database.entity.MemoryProposal
import cn.nabr.chatwithchat.data.database.entity.MessageSourceMetadataListConverter
import cn.nabr.chatwithchat.data.database.entity.MessageStickerRefListConverter
import cn.nabr.chatwithchat.data.database.entity.MessageTextSkillInvocation
import cn.nabr.chatwithchat.data.database.entity.MessageV2
import cn.nabr.chatwithchat.data.database.entity.MessageVisualRefEntity
import cn.nabr.chatwithchat.data.database.entity.ModelPricingOverrideEntity
import cn.nabr.chatwithchat.data.database.entity.PlatformModelV2
import cn.nabr.chatwithchat.data.database.entity.PlatformV2
import cn.nabr.chatwithchat.data.database.entity.SessionTextSkillBinding
import cn.nabr.chatwithchat.data.database.entity.StickerAssetEntity
import cn.nabr.chatwithchat.data.database.entity.StickerItemEntity
import cn.nabr.chatwithchat.data.database.entity.StickerPackEntity
import cn.nabr.chatwithchat.data.database.entity.StringListConverter
import cn.nabr.chatwithchat.data.database.entity.TokenUsageRecordConverter
import cn.nabr.chatwithchat.data.database.entity.ToolProgressListConverter
import cn.nabr.chatwithchat.data.database.entity.UsageLocalStateEntity
import cn.nabr.chatwithchat.data.database.entity.UsageRecordEntity
import cn.nabr.chatwithchat.data.database.entity.VisualAssetCatalogEntity
import cn.nabr.chatwithchat.data.database.entity.VisualAssetEntity
import cn.nabr.chatwithchat.data.database.entity.VisualAssetProviderRefEntity
import cn.nabr.chatwithchat.data.schedule.ChatScheduledTask
import cn.nabr.chatwithchat.data.schedule.ChatScheduledTaskDao
import cn.nabr.chatwithchat.data.schedule.ChatScheduledTaskRun
import cn.nabr.chatwithchat.data.schedule.ChatScheduledTaskRunDao

@Database(
    entities = [
        AccountSyncBinding::class,
        AccountSyncState::class,
        AccountSyncOutbox::class,
        AccountSyncRemote::class,
        AccountSyncMaterializationIssue::class,
        AccountSyncResourceBinding::class,
        ChatRoomV2::class,
        ChatScheduledTask::class,
        ChatScheduledTaskRun::class,
        MessageV2::class,
        PlatformV2::class,
        PlatformModelV2::class,
        ChatPlatformModelV2::class,
        MemoryMaintenanceJob::class,
        MemoryMutationGroup::class,
        MemoryMutationReceipt::class,
        MemoryCorpusState::class,
        MemoryDailyEvidence::class,
        MemoryDistillationCheckpoint::class,
        MemoryLongTermConsolidationCheckpoint::class,
        MemoryChatCheckpoint::class,
        MemoryPendingTurn::class,
        MemoryProposal::class,
        MemoryActivityLog::class,
        StickerPackEntity::class,
        StickerAssetEntity::class,
        StickerItemEntity::class,
        ChatHistoryProjectionEntity::class,
        ChatHistoryIndexQueueEntity::class,
        ChatHistoryBackfillCheckpointEntity::class,
        ChatHistoryIndexStateEntity::class,
        ChatHistoryEmbeddingCacheEntity::class,
        ChatHistoryVectorSnapshotEntity::class,
        ChatHistoryVectorEntryEntity::class,
        ContextCheckpointSegment::class,
        ContextRangeState::class,
        ContextNativeCompactionState::class,
        SessionTextSkillBinding::class,
        MessageTextSkillInvocation::class,
        McpServerEntity::class,
        McpToolEntity::class,
        VisualAssetEntity::class,
        VisualAssetCatalogEntity::class,
        MessageVisualRefEntity::class,
        VisualAssetProviderRefEntity::class,
        CloudThreadCacheEntity::class,
        CloudThreadSnapshotCacheEntity::class,
        UsageRecordEntity::class,
        ModelPricingOverrideEntity::class,
        UsageLocalStateEntity::class
    ],
    version = 38,
    autoMigrations = [
        AutoMigration(from = 30, to = 31),
        AutoMigration(from = 31, to = 32),
        AutoMigration(from = 32, to = 33),
        AutoMigration(from = 33, to = 34),
        AutoMigration(from = 34, to = 35),
        AutoMigration(from = 35, to = 36),
        AutoMigration(from = 36, to = 37),
        AutoMigration(from = 37, to = 38)
    ],
    exportSchema = true
)
@TypeConverters(
    StringListConverter::class,
    ChatAttachmentListConverter::class,
    MessageStickerRefListConverter::class,
    AssistantRevisionListConverter::class,
    MessageSourceMetadataListConverter::class,
    TokenUsageRecordConverter::class,
    ToolProgressListConverter::class
)
abstract class ChatDatabaseV2 : RoomDatabase() {

    abstract fun accountSyncDao(): AccountSyncDao
    abstract fun cloudThreadCacheDao(): CloudThreadCacheDao

    abstract fun scheduledTaskDao(): ChatScheduledTaskDao
    abstract fun scheduledTaskRunDao(): ChatScheduledTaskRunDao
    abstract fun platformDao(): PlatformV2Dao
    abstract fun chatRoomDao(): ChatRoomV2Dao
    abstract fun messageDao(): MessageV2Dao
    abstract fun chatPlatformModelDao(): ChatPlatformModelV2Dao
    abstract fun platformModelDao(): PlatformModelV2Dao
    abstract fun memoryMaintenanceJobDao(): MemoryMaintenanceJobDao
    abstract fun memoryRecoveryDao(): MemoryRecoveryDao
    abstract fun memoryTurnBatchDao(): MemoryTurnBatchDao
    abstract fun memoryProposalDao(): MemoryProposalDao
    abstract fun memoryActivityLogDao(): MemoryActivityLogDao
    abstract fun memoryLongTermConsolidationDao(): MemoryLongTermConsolidationDao
    abstract fun stickerCatalogDao(): StickerCatalogDao
    abstract fun chatHistoryDao(): ChatHistoryDao
    abstract fun contextManagementDao(): ContextManagementDao
    abstract fun textSkillDao(): TextSkillDao
    abstract fun mcpDao(): McpDao
    abstract fun usageDao(): UsageDao
    abstract fun visualAssetDao(): VisualAssetDao
}
