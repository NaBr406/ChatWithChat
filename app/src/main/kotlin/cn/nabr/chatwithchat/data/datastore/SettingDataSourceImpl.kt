package cn.nabr.chatwithchat.data.datastore

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import cn.nabr.chatwithchat.data.memory.MemoryModelPreference
import cn.nabr.chatwithchat.data.model.ApiType
import cn.nabr.chatwithchat.data.model.DynamicTheme
import cn.nabr.chatwithchat.data.model.ThemeMode
import javax.inject.Inject
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

class SettingDataSourceImpl @Inject constructor(
    private val dataStore: DataStore<Preferences>
) : SettingDataSource,
    ContextWindowOverrideStore {
    private val apiStatusMap = mapOf(
        ApiType.OPENAI to booleanPreferencesKey("openai_status"),
        ApiType.GLM to booleanPreferencesKey("glm_status"),
        ApiType.ANTHROPIC to booleanPreferencesKey("anthropic_status"),
        ApiType.GOOGLE to booleanPreferencesKey("google_status"),
        ApiType.GROQ to booleanPreferencesKey("groq_status"),
        ApiType.OLLAMA to booleanPreferencesKey("ollama_status")
    )
    private val apiUrlMap = mapOf(
        ApiType.OPENAI to stringPreferencesKey("openai_url"),
        ApiType.GLM to stringPreferencesKey("glm_url"),
        ApiType.ANTHROPIC to stringPreferencesKey("anthropic_url"),
        ApiType.GOOGLE to stringPreferencesKey("google_url"),
        ApiType.GROQ to stringPreferencesKey("groq_url"),
        ApiType.OLLAMA to stringPreferencesKey("ollama_url")
    )
    private val apiTokenMap = mapOf(
        ApiType.OPENAI to stringPreferencesKey("openai_token"),
        ApiType.GLM to stringPreferencesKey("glm_token"),
        ApiType.ANTHROPIC to stringPreferencesKey("anthropic_token"),
        ApiType.GOOGLE to stringPreferencesKey("google_token"),
        ApiType.GROQ to stringPreferencesKey("groq_token"),
        ApiType.OLLAMA to stringPreferencesKey("ollama_token")
    )
    private val apiModelMap = mapOf(
        ApiType.OPENAI to stringPreferencesKey("openai_model"),
        ApiType.GLM to stringPreferencesKey("glm_model"),
        ApiType.ANTHROPIC to stringPreferencesKey("anthropic_model"),
        ApiType.GOOGLE to stringPreferencesKey("google_model"),
        ApiType.GROQ to stringPreferencesKey("groq_model"),
        ApiType.OLLAMA to stringPreferencesKey("ollama_model")
    )
    private val apiTemperatureMap = mapOf(
        ApiType.OPENAI to floatPreferencesKey("openai_temperature"),
        ApiType.GLM to floatPreferencesKey("glm_temperature"),
        ApiType.ANTHROPIC to floatPreferencesKey("anthropic_temperature"),
        ApiType.GOOGLE to floatPreferencesKey("google_temperature"),
        ApiType.GROQ to floatPreferencesKey("groq_temperature"),
        ApiType.OLLAMA to floatPreferencesKey("ollama_temperature")
    )
    private val apiTopPMap = mapOf(
        ApiType.OPENAI to floatPreferencesKey("openai_top_p"),
        ApiType.GLM to floatPreferencesKey("glm_top_p"),
        ApiType.ANTHROPIC to floatPreferencesKey("anthropic_top_p"),
        ApiType.GOOGLE to floatPreferencesKey("google_top_p"),
        ApiType.GROQ to floatPreferencesKey("groq_top_p"),
        ApiType.OLLAMA to floatPreferencesKey("ollama_top_p")
    )
    private val apiSystemPromptMap = mapOf(
        ApiType.OPENAI to stringPreferencesKey("openai_system_prompt"),
        ApiType.GLM to stringPreferencesKey("glm_system_prompt"),
        ApiType.ANTHROPIC to stringPreferencesKey("anthropic_system_prompt"),
        ApiType.GOOGLE to stringPreferencesKey("google_system_prompt"),
        ApiType.GROQ to stringPreferencesKey("groq_system_prompt"),
        ApiType.OLLAMA to stringPreferencesKey("ollama_system_prompt")
    )
    private val dynamicThemeKey = intPreferencesKey("dynamic_mode")
    private val themeModeKey = intPreferencesKey("theme_mode")
    private val lastSelectedModelPlatformUidKey = stringPreferencesKey("last_selected_model_platform_uid")
    private val lastSelectedModelKey = stringPreferencesKey("last_selected_model")
    private val lastSelectedReasoningModeKey = stringPreferencesKey("last_selected_reasoning_mode")
    private val memoryEnabledKey = booleanPreferencesKey("memory_enabled")
    private val memoryModelPlatformUidKey = stringPreferencesKey("memory_model_platform_uid")
    private val memoryModelIdKey = stringPreferencesKey("memory_model_id")
    private val memoryMaintenanceNotificationsEnabledKey = booleanPreferencesKey("memory_maintenance_notifications_enabled")
    private val automaticStickerRepliesEnabledKey = booleanPreferencesKey("automatic_sticker_replies_enabled")
    private val toolCallingModeKey = stringPreferencesKey("tool_calling_mode")
    private val mcpAllowLowRiskOperationsKey = booleanPreferencesKey("mcp_allow_low_risk_operations")
    private val enabledToolNamesKey = stringSetPreferencesKey("enabled_tool_names")
    private val disabledToolNamesKey = stringSetPreferencesKey("disabled_tool_names")
    private val webSearchModeKey = stringPreferencesKey("web_search_mode")
    private val webSearchBackendKey = stringPreferencesKey("web_search_backend")
    private val webSearchSearxngBaseUrlKey = stringPreferencesKey("web_search_searxng_base_url")
    private val webSearchAnySearchApiKeyKey = stringPreferencesKey("web_search_anysearch_api_key")

    override suspend fun updateDynamicTheme(theme: DynamicTheme) {
        dataStore.edit { pref ->
            pref[dynamicThemeKey] = theme.ordinal
        }
    }

    override suspend fun updateThemeMode(themeMode: ThemeMode) {
        dataStore.edit { pref ->
            pref[themeModeKey] = themeMode.ordinal
        }
    }

    override suspend fun updateStatus(apiType: ApiType, status: Boolean) {
        dataStore.edit { pref ->
            pref[apiStatusMap[apiType]!!] = status
        }
    }

    override suspend fun updateAPIUrl(apiType: ApiType, url: String) {
        dataStore.edit { pref ->
            pref[apiUrlMap[apiType]!!] = url
        }
    }

    override suspend fun updateToken(apiType: ApiType, token: String) {
        dataStore.edit { pref ->
            pref[apiTokenMap[apiType]!!] = token
        }
    }

    override suspend fun updateModel(apiType: ApiType, model: String) {
        dataStore.edit { pref ->
            pref[apiModelMap[apiType]!!] = model
        }
    }

    override suspend fun updateTemperature(apiType: ApiType, temperature: Float) {
        dataStore.edit { pref ->
            pref[apiTemperatureMap[apiType]!!] = temperature
        }
    }

    override suspend fun updateTopP(apiType: ApiType, topP: Float) {
        dataStore.edit { pref ->
            pref[apiTopPMap[apiType]!!] = topP
        }
    }

    override suspend fun updateSystemPrompt(apiType: ApiType, prompt: String) {
        dataStore.edit { pref ->
            pref[apiSystemPromptMap[apiType]!!] = prompt
        }
    }

    override suspend fun updateLastSelectedModel(platformUid: String, model: String, reasoningMode: String) {
        dataStore.edit { pref ->
            pref[lastSelectedModelPlatformUidKey] = platformUid
            pref[lastSelectedModelKey] = model
            pref[lastSelectedReasoningModeKey] = reasoningMode
        }
    }

    override suspend fun updateMemoryEnabled(enabled: Boolean) {
        dataStore.edit { pref ->
            pref[memoryEnabledKey] = enabled
        }
    }

    override suspend fun updateMemoryModelPreference(preference: MemoryModelPreference) {
        dataStore.edit { pref ->
            when (preference) {
                MemoryModelPreference.Auto -> {
                    pref.remove(memoryModelPlatformUidKey)
                    pref.remove(memoryModelIdKey)
                }
                is MemoryModelPreference.Fixed -> {
                    pref[memoryModelPlatformUidKey] = preference.platformUid.trim()
                    pref[memoryModelIdKey] = preference.modelId.trim()
                }
                is MemoryModelPreference.Invalid -> error("Invalid memory model preference cannot be persisted")
            }
        }
    }

    override suspend fun updateMemoryMaintenanceNotificationsEnabled(enabled: Boolean) {
        dataStore.edit { pref ->
            pref[memoryMaintenanceNotificationsEnabledKey] = enabled
        }
    }

    override suspend fun updateAutomaticStickerRepliesEnabled(enabled: Boolean) {
        dataStore.edit { pref ->
            pref[automaticStickerRepliesEnabledKey] = enabled
        }
    }

    override suspend fun updateToolCallingMode(mode: String) {
        dataStore.edit { pref ->
            pref[toolCallingModeKey] = mode
        }
    }

    override suspend fun updateMcpAllowLowRiskOperations(enabled: Boolean) {
        dataStore.edit { pref -> pref[mcpAllowLowRiskOperationsKey] = enabled }
    }

    override suspend fun updateToolEnabled(toolName: String, enabled: Boolean) {
        dataStore.edit { pref ->
            val enabledToolNames = pref[enabledToolNamesKey].orEmpty().toMutableSet()
            val disabledToolNames = pref[disabledToolNamesKey].orEmpty().toMutableSet()
            if (enabled) {
                enabledToolNames.add(toolName)
                disabledToolNames.remove(toolName)
            } else {
                enabledToolNames.remove(toolName)
                disabledToolNames.add(toolName)
            }
            pref[enabledToolNamesKey] = enabledToolNames
            pref[disabledToolNamesKey] = disabledToolNames
        }
    }

    override suspend fun updateWebSearchMode(mode: String) {
        dataStore.edit { pref ->
            pref[webSearchModeKey] = mode
        }
    }

    override suspend fun updateWebSearchSearxngBaseUrl(baseUrl: String) {
        dataStore.edit { pref ->
            pref[webSearchSearxngBaseUrlKey] = baseUrl
        }
    }

    override suspend fun setContextWindowOverride(platformUid: String, tokens: Int?) {
        val key = contextWindowOverrideKey(platformUid)
        dataStore.edit { pref ->
            if (tokens == null || tokens <= 0) {
                pref.remove(key)
            } else {
                pref[key] = tokens
            }
        }
    }

    override suspend fun getContextWindowOverride(platformUid: String): Int? = dataStore.data.map { pref ->
        pref[contextWindowOverrideKey(platformUid)]?.takeIf { it > 0 }
    }.first()

    override suspend fun updateWebSearchBackend(backend: String) {
        dataStore.edit { pref ->
            pref[webSearchBackendKey] = backend
        }
    }

    override suspend fun updateWebSearchAnySearchApiKey(apiKey: String) {
        dataStore.edit { pref ->
            pref[webSearchAnySearchApiKeyKey] = apiKey
        }
    }

    override suspend fun getDynamicTheme(): DynamicTheme? {
        val mode = dataStore.data.map { pref ->
            pref[dynamicThemeKey]
        }.first() ?: return null

        return DynamicTheme.getByValue(mode)
    }

    override suspend fun getThemeMode(): ThemeMode? {
        val mode = dataStore.data.map { pref ->
            pref[themeModeKey]
        }.first() ?: return null

        return ThemeMode.getByValue(mode)
    }

    override suspend fun getStatus(apiType: ApiType): Boolean? = dataStore.data.map { pref ->
        pref[apiStatusMap[apiType]!!]
    }.first()

    override suspend fun getAPIUrl(apiType: ApiType): String? = dataStore.data.map { pref ->
        pref[apiUrlMap[apiType]!!]
    }.first()

    override suspend fun getToken(apiType: ApiType): String? = dataStore.data.map { pref ->
        pref[apiTokenMap[apiType]!!]
    }.first()

    override suspend fun getModel(apiType: ApiType): String? = dataStore.data.map { pref ->
        pref[apiModelMap[apiType]!!]
    }.first()

    override suspend fun getTemperature(apiType: ApiType): Float? = dataStore.data.map { pref ->
        pref[apiTemperatureMap[apiType]!!]
    }.first()

    override suspend fun getTopP(apiType: ApiType): Float? = dataStore.data.map { pref ->
        pref[apiTopPMap[apiType]!!]
    }.first()

    override suspend fun getSystemPrompt(apiType: ApiType): String? = dataStore.data.map { pref ->
        pref[apiSystemPromptMap[apiType]!!]
    }.first()

    override suspend fun getLastSelectedModelPlatformUid(): String? = dataStore.data.map { pref ->
        pref[lastSelectedModelPlatformUidKey]
    }.first()

    override suspend fun getLastSelectedModel(): String? = dataStore.data.map { pref ->
        pref[lastSelectedModelKey]
    }.first()

    override suspend fun getLastSelectedReasoningMode(): String? = dataStore.data.map { pref ->
        pref[lastSelectedReasoningModeKey]
    }.first()

    override suspend fun getMemoryEnabled(): Boolean? = dataStore.data.map { pref ->
        pref[memoryEnabledKey]
    }.first()

    override suspend fun getMemoryModelPreference(): MemoryModelPreference = dataStore.data.map { pref ->
        MemoryModelPreference.fromStored(
            platformUid = pref[memoryModelPlatformUidKey],
            modelId = pref[memoryModelIdKey]
        )
    }.first()

    override suspend fun getMemoryMaintenanceNotificationsEnabled(): Boolean? = dataStore.data.map { pref ->
        pref[memoryMaintenanceNotificationsEnabledKey]
    }.first()

    override suspend fun getAutomaticStickerRepliesEnabled(): Boolean? = dataStore.data.map { pref ->
        pref[automaticStickerRepliesEnabledKey]
    }.first()

    override suspend fun getToolCallingMode(): String? = dataStore.data.map { pref ->
        pref[toolCallingModeKey]
    }.first()

    override suspend fun getMcpAllowLowRiskOperations(): Boolean? = dataStore.data.map { pref ->
        pref[mcpAllowLowRiskOperationsKey]
    }.first()

    override suspend fun getEnabledToolNames(): Set<String> = dataStore.data.map { pref ->
        pref[enabledToolNamesKey].orEmpty()
    }.first()

    override suspend fun getDisabledToolNames(): Set<String> = dataStore.data.map { pref ->
        pref[disabledToolNamesKey].orEmpty()
    }.first()

    override suspend fun getWebSearchMode(): String? = dataStore.data.map { pref ->
        pref[webSearchModeKey]
    }.first()

    override suspend fun getWebSearchSearxngBaseUrl(): String? = dataStore.data.map { pref ->
        pref[webSearchSearxngBaseUrlKey]
    }.first()

    override suspend fun getWebSearchBackend(): String? = dataStore.data.map { pref ->
        pref[webSearchBackendKey]
    }.first()

    override suspend fun getWebSearchAnySearchApiKey(): String? = dataStore.data.map { pref ->
        pref[webSearchAnySearchApiKeyKey]
    }.first()

    private fun contextWindowOverrideKey(platformUid: String) =
        intPreferencesKey("context_window_override_$platformUid")
}
