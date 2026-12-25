package cn.nabr.chatwithchat.presentation.ui.setting

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cn.nabr.chatwithchat.data.usage.ModelPricingCatalog
import cn.nabr.chatwithchat.data.usage.ModelPricingOverride
import cn.nabr.chatwithchat.data.usage.ModelPricingRate
import cn.nabr.chatwithchat.data.usage.UsageAggregator
import cn.nabr.chatwithchat.data.usage.UsageRange
import cn.nabr.chatwithchat.data.usage.UsageRepository
import cn.nabr.chatwithchat.data.usage.UsageScope
import cn.nabr.chatwithchat.data.usage.UsageSummary
import cn.nabr.chatwithchat.presentation.ui.chat.MainCloudConversationHost
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.Instant
import java.time.ZoneId
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class UsageStatisticsUiState(
    val selectedRange: UsageRange = UsageRange.SEVEN_DAYS,
    val selectedScope: UsageScope = UsageScope.ALL,
    val cloudConnected: Boolean = false,
    val cloudUsageAvailable: Boolean = false,
    val accountEmail: String? = null,
    val isInitialLoading: Boolean = true,
    val isRefreshing: Boolean = false,
    val isCloudFromCache: Boolean = false,
    val cloudLoadFailed: Boolean = false,
    val summary: UsageSummary = UsageSummary(UsageRange.SEVEN_DAYS),
    val cloudRevision: Int? = null,
    val catalogVersion: String = ModelPricingCatalog.CATALOG_VERSION,
    val builtinCatalog: List<ModelPricingRate> = ModelPricingCatalog.BUILTIN_RATES,
    val localOverrides: List<ModelPricingOverride> = emptyList(),
    val cloudOverrides: List<ModelPricingOverride> = emptyList(),
    val mutationBusy: Boolean = false,
    val feedbackEvent: UsageFeedbackEvent? = null
) {
    val effectiveScope: UsageScope
        get() = if (cloudConnected && cloudUsageAvailable) selectedScope else UsageScope.LOCAL

    val allCustomOverrides: List<ModelPricingOverride>
        get() {
            val map = LinkedHashMap<String, ModelPricingOverride>()
            for (item in localOverrides) map[item.modelKey.lowercase()] = item
            for (item in cloudOverrides) map.putIfAbsent(item.modelKey.lowercase(), item)
            return map.values.sortedBy { it.modelKey }
        }
}

enum class UsageFeedbackEvent {
    PRICING_SAVED,
    PRICING_DELETED,
    LOCAL_CLEARED,
    CLOUD_CLEARED,
    CLEAR_FAILED
}

@HiltViewModel
class UsageStatisticsViewModel @Inject constructor(
    private val usageRepository: UsageRepository,
    @param:ApplicationContext private val appContext: Context
) : ViewModel() {

    private val _uiState = MutableStateFlow(UsageStatisticsUiState())
    val uiState: StateFlow<UsageStatisticsUiState> = _uiState.asStateFlow()

    private val cloudSession by lazy { MainCloudConversationHost.forApplication(appContext) }
    private var refreshJob: Job? = null

    init {
        viewModelScope.launch {
            cloudSession.state
                .map { Triple(it.connected, it.accountUsageAvailable, it.accountEmail) }
                .distinctUntilChanged()
                .collectLatest { (connected, available, email) ->
                    _uiState.update { current ->
                        current.copy(
                            cloudConnected = connected,
                            cloudUsageAvailable = available,
                            accountEmail = email
                        )
                    }
                    refresh()
                }
        }
    }

    fun selectRange(range: UsageRange) {
        if (_uiState.value.selectedRange == range) return
        _uiState.update { it.copy(selectedRange = range) }
        refresh()
    }

    fun selectScope(scope: UsageScope) {
        if (_uiState.value.selectedScope == scope) return
        _uiState.update { it.copy(selectedScope = scope) }
        refresh()
    }

    fun consumeFeedback() {
        _uiState.update { it.copy(feedbackEvent = null) }
    }

    fun refresh() {
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            val snapshot = _uiState.value
            val range = snapshot.selectedRange
            val useCloud = snapshot.cloudConnected && snapshot.cloudUsageAvailable
            val scope = if (useCloud) snapshot.selectedScope else UsageScope.LOCAL
            val zoneId = ZoneId.systemDefault()
            val tzOffsetMinutes = zoneId.rules.getOffset(Instant.now()).totalSeconds / 60

            _uiState.update { it.copy(isRefreshing = true, cloudLoadFailed = false) }

            // 1. Hydrate local data and cached cloud snapshot immediately so there is no white flash.
            val cachedPair = if (useCloud) {
                cloudSession.readCachedCloudUsage(range, tzOffsetMinutes)
            } else {
                null to null
            }
            val cachedCloudSummary = cachedPair.first
            val cachedPricing = cachedPair.second

            val localOverrides = withContext(Dispatchers.IO) { usageRepository.getLocalPricingOverrides() }
            val localSummary = withContext(Dispatchers.IO) {
                usageRepository.getLocalSummary(
                    range = range,
                    cloudCatalog = cachedPricing?.builtinCatalog,
                    cloudOverrides = cachedPricing?.overrides.orEmpty(),
                    zoneId = zoneId
                )
            }

            if (!useCloud || scope == UsageScope.LOCAL) {
                _uiState.update {
                    it.copy(
                        isInitialLoading = false,
                        isRefreshing = false,
                        isCloudFromCache = false,
                        cloudLoadFailed = false,
                        summary = localSummary,
                        localOverrides = localOverrides,
                        cloudOverrides = cachedPricing?.overrides.orEmpty(),
                        builtinCatalog = cachedPricing?.builtinCatalog?.takeIf { list -> list.isNotEmpty() }
                            ?: ModelPricingCatalog.BUILTIN_RATES,
                        catalogVersion = cachedPricing?.catalogVersion?.takeIf { v -> v.isNotBlank() }
                            ?: ModelPricingCatalog.CATALOG_VERSION
                    )
                }
                if (!useCloud) return@launch
            } else if (cachedCloudSummary != null) {
                val initialDisplayed = combineForScope(scope, cachedCloudSummary, localSummary)
                _uiState.update {
                    it.copy(
                        isInitialLoading = false,
                        isCloudFromCache = true,
                        summary = initialDisplayed,
                        cloudRevision = cachedCloudSummary.revision,
                        localOverrides = localOverrides,
                        cloudOverrides = cachedPricing?.overrides.orEmpty(),
                        builtinCatalog = cachedPricing?.builtinCatalog?.takeIf { list -> list.isNotEmpty() }
                            ?: ModelPricingCatalog.BUILTIN_RATES,
                        catalogVersion = cachedPricing?.catalogVersion?.takeIf { v -> v.isNotBlank() }
                            ?: ModelPricingCatalog.CATALOG_VERSION
                    )
                }
            }

            // 2. Fetch live cloud summary and pricing when signed in & supported.
            val liveResult = cloudSession.fetchCloudUsage(range, tzOffsetMinutes)
            liveResult.onSuccess { (liveCloudSummary, livePricing) ->
                val recomputedLocal = withContext(Dispatchers.IO) {
                    usageRepository.getLocalSummary(
                        range = range,
                        cloudCatalog = livePricing.builtinCatalog,
                        cloudOverrides = livePricing.overrides,
                        zoneId = zoneId
                    )
                }
                val displayed = combineForScope(scope, liveCloudSummary, recomputedLocal)
                _uiState.update {
                    it.copy(
                        isInitialLoading = false,
                        isRefreshing = false,
                        isCloudFromCache = false,
                        cloudLoadFailed = false,
                        summary = displayed,
                        cloudRevision = liveCloudSummary.revision,
                        localOverrides = localOverrides,
                        cloudOverrides = livePricing.overrides,
                        builtinCatalog = livePricing.builtinCatalog.ifEmpty { ModelPricingCatalog.BUILTIN_RATES },
                        catalogVersion = livePricing.catalogVersion.ifBlank { ModelPricingCatalog.CATALOG_VERSION }
                    )
                }
            }.onFailure {
                val fallbackSummary = when {
                    scope == UsageScope.LOCAL -> localSummary
                    cachedCloudSummary != null -> combineForScope(scope, cachedCloudSummary, localSummary)
                    scope == UsageScope.ALL -> localSummary
                    else -> UsageSummary(range = range)
                }
                _uiState.update {
                    it.copy(
                        isInitialLoading = false,
                        isRefreshing = false,
                        isCloudFromCache = cachedCloudSummary != null && scope != UsageScope.LOCAL,
                        cloudLoadFailed = scope != UsageScope.LOCAL,
                        summary = fallbackSummary,
                        localOverrides = localOverrides
                    )
                }
            }
        }
    }

    fun savePricingOverride(
        modelKey: String,
        inputPer1M: Double,
        outputPer1M: Double,
        cacheReadPer1M: Double?,
        cacheWritePer1M: Double?
    ) {
        viewModelScope.launch {
            _uiState.update { it.copy(mutationBusy = true) }
            withContext(Dispatchers.IO) {
                usageRepository.upsertLocalPricingOverride(
                    modelKey = modelKey,
                    inputPer1M = inputPer1M,
                    outputPer1M = outputPer1M,
                    cacheReadPer1M = cacheReadPer1M,
                    cacheWritePer1M = cacheWritePer1M
                )
            }
            val current = _uiState.value
            if (current.cloudConnected && current.cloudUsageAvailable) {
                cloudSession.saveCloudPricingOverride(
                    modelKey = modelKey,
                    inputPer1M = inputPer1M,
                    outputPer1M = outputPer1M,
                    cacheReadPer1M = cacheReadPer1M,
                    cacheWritePer1M = cacheWritePer1M
                )
            }
            _uiState.update { it.copy(mutationBusy = false, feedbackEvent = UsageFeedbackEvent.PRICING_SAVED) }
            refresh()
        }
    }

    fun deletePricingOverride(modelKey: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(mutationBusy = true) }
            withContext(Dispatchers.IO) {
                usageRepository.deleteLocalPricingOverride(modelKey)
            }
            val current = _uiState.value
            if (current.cloudConnected && current.cloudUsageAvailable) {
                cloudSession.deleteCloudPricingOverride(modelKey)
            }
            _uiState.update { it.copy(mutationBusy = false, feedbackEvent = UsageFeedbackEvent.PRICING_DELETED) }
            refresh()
        }
    }

    fun clearLocalUsage() {
        viewModelScope.launch {
            _uiState.update { it.copy(mutationBusy = true) }
            val ok = runCatching {
                withContext(Dispatchers.IO) { usageRepository.clearLocalUsage() }
            }.isSuccess
            _uiState.update {
                it.copy(
                    mutationBusy = false,
                    feedbackEvent = if (ok) UsageFeedbackEvent.LOCAL_CLEARED else UsageFeedbackEvent.CLEAR_FAILED
                )
            }
            refresh()
        }
    }

    fun clearCloudUsage() {
        viewModelScope.launch {
            _uiState.update { it.copy(mutationBusy = true) }
            val result = cloudSession.clearCloudUsage(_uiState.value.cloudRevision)
            _uiState.update {
                it.copy(
                    mutationBusy = false,
                    cloudRevision = result.getOrNull()?.revision ?: it.cloudRevision,
                    feedbackEvent = if (result.isSuccess) {
                        UsageFeedbackEvent.CLOUD_CLEARED
                    } else {
                        UsageFeedbackEvent.CLEAR_FAILED
                    }
                )
            }
            refresh()
        }
    }

    private fun combineForScope(
        scope: UsageScope,
        cloudSummary: UsageSummary,
        localSummary: UsageSummary
    ): UsageSummary = when (scope) {
        UsageScope.ALL -> UsageAggregator.mergeSummaries(cloudSummary, localSummary)
        UsageScope.CLOUD -> cloudSummary
        UsageScope.LOCAL -> localSummary
    }
}
