package cn.nabr.chatwithchat.data.repository

import cn.nabr.chatwithchat.data.database.entity.PlatformModelV2
import cn.nabr.chatwithchat.data.database.entity.PlatformV2
import cn.nabr.chatwithchat.data.dto.Platform
import cn.nabr.chatwithchat.data.dto.ThemeSetting
import cn.nabr.chatwithchat.data.memory.MemoryModelPreference
import cn.nabr.chatwithchat.data.model.AvailableChatModel
import cn.nabr.chatwithchat.data.model.LastSelectedModel
import cn.nabr.chatwithchat.data.model.ModelRefreshResult
import cn.nabr.chatwithchat.data.model.ReasoningMode
import cn.nabr.chatwithchat.data.tool.ToolCallingMode
import cn.nabr.chatwithchat.data.tool.ToolEnablementOverrides
import cn.nabr.chatwithchat.data.websearch.WebSearchBackend
import cn.nabr.chatwithchat.data.websearch.WebSearchMode

interface SettingRepository {
    suspend fun fetchPlatforms(): List<Platform>
    suspend fun fetchPlatformV2s(): List<PlatformV2>
    suspend fun fetchPlatformModels(): List<PlatformModelV2>
    suspend fun fetchPlatformModels(platformUid: String): List<PlatformModelV2>
    suspend fun fetchEnabledChatModels(): List<AvailableChatModel>
    suspend fun resolveDefaultChatModel(): AvailableChatModel?
    suspend fun fetchThemes(): ThemeSetting
    suspend fun fetchLastSelectedModel(): LastSelectedModel?
    suspend fun fetchMemoryEnabled(): Boolean
    suspend fun fetchMemoryModelPreference(): MemoryModelPreference
    suspend fun fetchMemoryMaintenanceNotificationsEnabled(): Boolean
    suspend fun fetchAutomaticStickerRepliesEnabled(): Boolean = true
    suspend fun fetchToolCallingMode(): ToolCallingMode
    suspend fun fetchMcpAllowLowRiskOperations(): Boolean = false
    suspend fun fetchDisabledToolNames(): Set<String>
    suspend fun fetchToolEnablementOverrides(): ToolEnablementOverrides = ToolEnablementOverrides(
        disabledToolNames = fetchDisabledToolNames()
    )
    suspend fun fetchWebSearchMode(): WebSearchMode
    suspend fun fetchWebSearchBackend(): WebSearchBackend
    suspend fun fetchWebSearchSearxngBaseUrl(): String
    suspend fun fetchWebSearchAnySearchApiKey(): String

    /**
     * 搜索工具能不能上桌。SearXNG 得先有实例地址；AnySearch 匿名也能调，所以选中即可用。
     * 派生结论放在接口里，免得调用方各自拼一遍后端判断。
     */
    suspend fun isWebSearchBackendConfigured(): Boolean = when (fetchWebSearchBackend()) {
        WebSearchBackend.Searxng -> fetchWebSearchSearxngBaseUrl().trim().isNotBlank()
        WebSearchBackend.AnySearch -> true
    }
    suspend fun migrateToPlatformV2()
    suspend fun updatePlatforms(platforms: List<Platform>)
    suspend fun updateThemes(themeSetting: ThemeSetting)
    suspend fun updateLastSelectedModel(platformUid: String, model: String, reasoningMode: ReasoningMode = ReasoningMode.AUTO)
    suspend fun updateMemoryEnabled(enabled: Boolean)
    suspend fun updateMemoryModelPreference(preference: MemoryModelPreference)
    suspend fun updateMemoryMaintenanceNotificationsEnabled(enabled: Boolean)
    suspend fun updateAutomaticStickerRepliesEnabled(enabled: Boolean) = Unit
    suspend fun updateToolCallingMode(mode: ToolCallingMode)
    suspend fun updateMcpAllowLowRiskOperations(enabled: Boolean)
    suspend fun updateToolEnabled(toolName: String, enabled: Boolean)
    suspend fun updateWebSearchMode(mode: WebSearchMode)
    suspend fun updateWebSearchBackend(backend: WebSearchBackend)
    suspend fun updateWebSearchSearxngBaseUrl(baseUrl: String)
    suspend fun updateWebSearchAnySearchApiKey(apiKey: String)
    suspend fun refreshPlatformModels(platformUid: String): ModelRefreshResult
    suspend fun updatePlatformModelEnabled(platformUid: String, modelId: String, enabled: Boolean)
    suspend fun setPlatformDefaultModel(platformUid: String, modelId: String)

    // PlatformV2 CRUD operations
    suspend fun addPlatformV2(platform: PlatformV2)
    suspend fun updatePlatformV2(platform: PlatformV2)
    suspend fun deletePlatformV2(platform: PlatformV2)
    suspend fun getPlatformV2ById(id: Int): PlatformV2?
}
