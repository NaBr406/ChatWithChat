package cn.nabr.chatwithchat.di

import android.content.Context
import androidx.room.Room
import cn.nabr.chatwithchat.data.database.ChatDatabase
import cn.nabr.chatwithchat.data.database.ChatDatabaseV2
import cn.nabr.chatwithchat.data.database.ChatDatabaseV2Migrations
import cn.nabr.chatwithchat.data.database.ChatHistoryDatabaseCallback
import cn.nabr.chatwithchat.data.database.dao.AccountSyncDao
import cn.nabr.chatwithchat.data.database.dao.ChatHistoryDao
import cn.nabr.chatwithchat.data.database.dao.ChatPlatformModelV2Dao
import cn.nabr.chatwithchat.data.database.dao.ChatRoomDao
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
import cn.nabr.chatwithchat.data.database.dao.MessageDao
import cn.nabr.chatwithchat.data.database.dao.MessageV2Dao
import cn.nabr.chatwithchat.data.database.dao.PlatformModelV2Dao
import cn.nabr.chatwithchat.data.database.dao.PlatformV2Dao
import cn.nabr.chatwithchat.data.database.dao.StickerCatalogDao
import cn.nabr.chatwithchat.data.database.dao.TextSkillDao
import cn.nabr.chatwithchat.data.database.dao.UsageDao
import cn.nabr.chatwithchat.data.database.dao.VisualAssetDao
import cn.nabr.chatwithchat.data.schedule.ChatScheduledTaskDao
import cn.nabr.chatwithchat.data.usage.RoomUsageLedgerRecorder
import cn.nabr.chatwithchat.data.usage.UsageLedgerRecorder
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {
    private const val DB_NAME = "chat"
    private const val DB_NAME_V2 = "chat_v2"

    @Provides
    fun provideChatPlatformModelV2Dao(chatDatabaseV2: ChatDatabaseV2): ChatPlatformModelV2Dao = chatDatabaseV2.chatPlatformModelDao()

    @Provides
    fun providePlatformV2Dao(chatDatabaseV2: ChatDatabaseV2): PlatformV2Dao = chatDatabaseV2.platformDao()

    @Provides
    fun providePlatformModelV2Dao(chatDatabaseV2: ChatDatabaseV2): PlatformModelV2Dao = chatDatabaseV2.platformModelDao()

    @Provides
    fun provideChatRoomDao(chatDatabase: ChatDatabase): ChatRoomDao = chatDatabase.chatRoomDao()

    @Provides
    fun provideChatRoomV2Dao(chatDatabaseV2: ChatDatabaseV2): ChatRoomV2Dao = chatDatabaseV2.chatRoomDao()

    @Provides
    fun provideMessageDao(chatDatabase: ChatDatabase): MessageDao = chatDatabase.messageDao()

    @Provides
    fun provideMessageV2Dao(chatDatabaseV2: ChatDatabaseV2): MessageV2Dao = chatDatabaseV2.messageDao()

    @Provides
    fun provideMemoryMaintenanceJobDao(chatDatabaseV2: ChatDatabaseV2): MemoryMaintenanceJobDao = chatDatabaseV2.memoryMaintenanceJobDao()

    @Provides
    fun provideMemoryRecoveryDao(chatDatabaseV2: ChatDatabaseV2): MemoryRecoveryDao = chatDatabaseV2.memoryRecoveryDao()

    @Provides
    fun provideMemoryTurnBatchDao(chatDatabaseV2: ChatDatabaseV2): MemoryTurnBatchDao = chatDatabaseV2.memoryTurnBatchDao()

    @Provides
    @Singleton
    fun provideMemoryProposalDao(chatDatabaseV2: ChatDatabaseV2): MemoryProposalDao = chatDatabaseV2.memoryProposalDao()

    @Provides
    fun provideMemoryActivityLogDao(chatDatabaseV2: ChatDatabaseV2): MemoryActivityLogDao = chatDatabaseV2.memoryActivityLogDao()

    @Provides
    fun provideMemoryLongTermConsolidationDao(chatDatabaseV2: ChatDatabaseV2): MemoryLongTermConsolidationDao =
        chatDatabaseV2.memoryLongTermConsolidationDao()

    @Provides
    fun provideStickerCatalogDao(chatDatabaseV2: ChatDatabaseV2): StickerCatalogDao = chatDatabaseV2.stickerCatalogDao()

    @Provides
    fun provideAccountSyncDao(chatDatabaseV2: ChatDatabaseV2): AccountSyncDao = chatDatabaseV2.accountSyncDao()

    @Provides
    fun provideCloudThreadCacheDao(chatDatabaseV2: ChatDatabaseV2): CloudThreadCacheDao = chatDatabaseV2.cloudThreadCacheDao()

    @Provides
    fun provideScheduledTaskDao(chatDatabaseV2: ChatDatabaseV2): ChatScheduledTaskDao = chatDatabaseV2.scheduledTaskDao()

    @Provides
    fun provideChatHistoryDao(chatDatabaseV2: ChatDatabaseV2): ChatHistoryDao = chatDatabaseV2.chatHistoryDao()

    @Provides
    fun provideContextManagementDao(chatDatabaseV2: ChatDatabaseV2): ContextManagementDao = chatDatabaseV2.contextManagementDao()

    @Provides
    fun provideTextSkillDao(chatDatabaseV2: ChatDatabaseV2): TextSkillDao = chatDatabaseV2.textSkillDao()

    @Provides
    fun provideMcpDao(chatDatabaseV2: ChatDatabaseV2): McpDao = chatDatabaseV2.mcpDao()

    @Provides
    fun provideUsageDao(chatDatabaseV2: ChatDatabaseV2): UsageDao = chatDatabaseV2.usageDao()

    @Provides
    @Singleton
    fun provideUsageLedgerRecorder(usageDao: UsageDao): UsageLedgerRecorder = RoomUsageLedgerRecorder(usageDao)

    @Provides
    @Singleton
    fun provideVisualAssetDao(chatDatabaseV2: ChatDatabaseV2): VisualAssetDao = chatDatabaseV2.visualAssetDao()

    @Provides
    @Singleton
    fun provideChatDatabase(@ApplicationContext appContext: Context): ChatDatabase = Room.databaseBuilder(
        appContext,
        ChatDatabase::class.java,
        DB_NAME
    ).build()

    @Provides
    @Singleton
    fun provideChatDatabaseV2(@ApplicationContext appContext: Context): ChatDatabaseV2 = Room.databaseBuilder(
        appContext,
        ChatDatabaseV2::class.java,
        DB_NAME_V2
    ).addMigrations(
        ChatDatabaseV2Migrations.MIGRATION_1_2,
        ChatDatabaseV2Migrations.MIGRATION_2_3,
        ChatDatabaseV2Migrations.MIGRATION_3_4,
        ChatDatabaseV2Migrations.MIGRATION_4_5,
        ChatDatabaseV2Migrations.MIGRATION_5_6,
        ChatDatabaseV2Migrations.MIGRATION_6_7,
        ChatDatabaseV2Migrations.MIGRATION_7_8,
        ChatDatabaseV2Migrations.MIGRATION_8_9,
        ChatDatabaseV2Migrations.MIGRATION_9_10,
        ChatDatabaseV2Migrations.MIGRATION_10_11,
        ChatDatabaseV2Migrations.MIGRATION_11_12,
        ChatDatabaseV2Migrations.MIGRATION_12_13,
        ChatDatabaseV2Migrations.MIGRATION_13_14,
        ChatDatabaseV2Migrations.MIGRATION_14_15,
        ChatDatabaseV2Migrations.MIGRATION_15_16,
        ChatDatabaseV2Migrations.MIGRATION_16_17,
        ChatDatabaseV2Migrations.MIGRATION_17_18,
        ChatDatabaseV2Migrations.MIGRATION_18_19,
        ChatDatabaseV2Migrations.MIGRATION_19_20,
        ChatDatabaseV2Migrations.MIGRATION_20_21,
        ChatDatabaseV2Migrations.MIGRATION_21_22,
        ChatDatabaseV2Migrations.MIGRATION_22_23,
        ChatDatabaseV2Migrations.MIGRATION_23_24,
        ChatDatabaseV2Migrations.MIGRATION_24_25,
        ChatDatabaseV2Migrations.MIGRATION_25_26,
        ChatDatabaseV2Migrations.MIGRATION_26_27,
        ChatDatabaseV2Migrations.MIGRATION_27_28,
        ChatDatabaseV2Migrations.MIGRATION_28_29,
        ChatDatabaseV2Migrations.MIGRATION_29_30
    ).addCallback(ChatHistoryDatabaseCallback()).build()
}
