package cn.nabr.chatwithchat.presentation.ui.setting

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AttachMoney
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.nabr.chatwithchat.R
import cn.nabr.chatwithchat.data.usage.ModelPricingOverride
import cn.nabr.chatwithchat.data.usage.ModelPricingRate
import cn.nabr.chatwithchat.data.usage.PricingSource
import cn.nabr.chatwithchat.data.usage.UsageCategory
import cn.nabr.chatwithchat.data.usage.UsageCategoryBreakdown
import cn.nabr.chatwithchat.data.usage.UsageDailyPoint
import cn.nabr.chatwithchat.data.usage.UsageModelBreakdown
import cn.nabr.chatwithchat.data.usage.UsageRange
import cn.nabr.chatwithchat.data.usage.UsageScope
import cn.nabr.chatwithchat.data.usage.UsageTotals
import cn.nabr.chatwithchat.presentation.common.HigActionDialog
import cn.nabr.chatwithchat.presentation.common.OverflowMenuButton
import cn.nabr.chatwithchat.presentation.common.OverflowMenuDivider
import cn.nabr.chatwithchat.presentation.common.OverflowMenuItem
import cn.nabr.chatwithchat.presentation.common.SettingsHelpTooltipIcon
import cn.nabr.chatwithchat.presentation.common.SettingsMaterialGroup
import cn.nabr.chatwithchat.presentation.common.SettingsTopAppBar
import cn.nabr.chatwithchat.presentation.common.isSettingsDarkTheme
import cn.nabr.chatwithchat.presentation.common.settingsCanvasBackground
import cn.nabr.chatwithchat.presentation.common.settingsMaterialColors
import cn.nabr.chatwithchat.presentation.common.settingsTextButtonColors
import cn.nabr.chatwithchat.presentation.common.settingsTextFieldColors
import java.util.Locale
import kotlin.math.max

private val UsageWarningTextLight = Color(0xFF9A5B00)
private val UsageWarningTextDark = Color(0xFFFFB340)
private val UsageErrorTextLight = Color(0xFFC8231A)
private val UsageErrorTextDark = Color(0xFFFF6961)
private val UsageAccentBarLight = Color(0xFF0062CC)
private val UsageAccentBarDark = Color(0xFF4A90E2)
private val ValidPricingModelKeyRegex = Regex("^[A-Za-z0-9_.:/@-]{1,128}$")

private data class PricingEditorTarget(
    val modelKey: String,
    val inputPer1M: Double?,
    val outputPer1M: Double?,
    val cacheReadPer1M: Double?,
    val cacheWritePer1M: Double?,
    val hasCustomOverride: Boolean
)

@Composable
fun UsageStatisticsScreen(
    modifier: Modifier = Modifier,
    viewModel: UsageStatisticsViewModel = hiltViewModel(),
    onNavigationClick: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val colors = settingsMaterialColors()
    val isDark = isSettingsDarkTheme()
    val warningTextColor = if (isDark) UsageWarningTextDark else UsageWarningTextLight
    val errorTextColor = if (isDark) UsageErrorTextDark else UsageErrorTextLight
    val snackbarHostState = remember { SnackbarHostState() }

    var showPricingCatalogDialog by remember { mutableStateOf(false) }
    var pricingEditorTarget by remember { mutableStateOf<PricingEditorTarget?>(null) }
    var showClearLocalDialog by remember { mutableStateOf(false) }
    var showClearCloudDialog by remember { mutableStateOf(false) }

    val savedMsg = stringResource(R.string.usage_pricing_saved)
    val deletedMsg = stringResource(R.string.usage_pricing_deleted)
    val clearedLocalMsg = stringResource(R.string.usage_cleared_local)
    val clearedCloudMsg = stringResource(R.string.usage_cleared_cloud)
    val clearFailedMsg = stringResource(R.string.usage_clear_failed)

    LaunchedEffect(state.feedbackEvent) {
        val message = when (state.feedbackEvent) {
            UsageFeedbackEvent.PRICING_SAVED -> savedMsg
            UsageFeedbackEvent.PRICING_DELETED -> deletedMsg
            UsageFeedbackEvent.LOCAL_CLEARED -> clearedLocalMsg
            UsageFeedbackEvent.CLOUD_CLEARED -> clearedCloudMsg
            UsageFeedbackEvent.CLEAR_FAILED -> clearFailedMsg
            null -> null
        }
        if (message != null) {
            viewModel.consumeFeedback()
            snackbarHostState.showSnackbar(message)
        }
    }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .settingsCanvasBackground(),
        topBar = {
            SettingsTopAppBar(
                title = stringResource(R.string.usage_statistics_title),
                onNavigationClick = onNavigationClick,
                actions = {
                    if (state.isRefreshing || state.mutationBusy) {
                        CircularProgressIndicator(
                            modifier = Modifier
                                .padding(end = 4.dp)
                                .size(16.dp),
                            strokeWidth = 2.dp,
                            color = colors.secondaryLabel
                        )
                    }
                    OverflowMenuButton(contentDescription = stringResource(R.string.usage_more_actions)) { dismiss ->
                        OverflowMenuItem(
                            label = R.string.usage_menu_refresh,
                            icon = Icons.Outlined.Refresh,
                            enabled = !state.isRefreshing,
                            onClick = {
                                dismiss()
                                viewModel.refresh()
                            }
                        )
                        OverflowMenuItem(
                            label = R.string.usage_menu_pricing,
                            icon = Icons.Outlined.AttachMoney,
                            onClick = {
                                dismiss()
                                showPricingCatalogDialog = true
                            }
                        )
                        OverflowMenuDivider()
                        if (state.cloudConnected && state.cloudUsageAvailable) {
                            OverflowMenuItem(
                                label = R.string.usage_menu_clear_cloud,
                                icon = Icons.Outlined.DeleteOutline,
                                isDestructive = true,
                                enabled = !state.mutationBusy,
                                onClick = {
                                    dismiss()
                                    showClearCloudDialog = true
                                }
                            )
                        }
                        OverflowMenuItem(
                            label = R.string.usage_menu_clear_local,
                            icon = Icons.Outlined.DeleteOutline,
                            isDestructive = true,
                            enabled = !state.mutationBusy,
                            onClick = {
                                dismiss()
                                showClearLocalDialog = true
                            }
                        )
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        containerColor = Color.Transparent
    ) { innerPadding ->
        if (state.isInitialLoading) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(28.dp),
                    strokeWidth = 2.5.dp,
                    color = colors.primaryLabel
                )
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(innerPadding)
                    .consumeWindowInsets(innerPadding)
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Spacer(modifier = Modifier.height(4.dp))

                RangeSelectorBar(
                    selectedRange = state.selectedRange,
                    onSelectRange = viewModel::selectRange
                )

                if (state.cloudConnected && state.cloudUsageAvailable) {
                    ScopeSelectorBar(
                        selectedScope = state.effectiveScope,
                        onSelectScope = viewModel::selectScope
                    )
                } else if (state.cloudConnected && !state.cloudUsageAvailable) {
                    InlineStatusBanner(
                        message = stringResource(R.string.usage_cloud_unsupported_notice),
                        textColor = colors.secondaryLabel
                    )
                }

                if (state.cloudLoadFailed) {
                    InlineStatusBanner(
                        message = stringResource(
                            if (state.isCloudFromCache) R.string.usage_cloud_cache_notice
                            else R.string.usage_cloud_load_failed
                        ),
                        textColor = if (state.isCloudFromCache) warningTextColor else errorTextColor,
                        actionLabel = stringResource(R.string.usage_retry),
                        onAction = viewModel::refresh
                    )
                }

                val summary = state.summary
                if (summary.totals.requestCount == 0) {
                    UsageEmptyStateCard()
                } else {
                    UsageOverviewCard(
                        totals = summary.totals,
                        warningTextColor = warningTextColor
                    )

                    if (summary.daily.isNotEmpty()) {
                        SettingsSectionHeading(
                            title = stringResource(R.string.usage_section_daily_trend),
                            topPadding = 16.dp,
                            bottomPadding = 8.dp,
                            horizontalPadding = 4.dp
                        )
                        DailyTrendCard(daily = summary.daily, isDark = isDark)
                    }

                    if (summary.byModel.isNotEmpty()) {
                        SettingsSectionHeading(
                            title = stringResource(R.string.usage_section_by_model),
                            topPadding = 16.dp,
                            bottomPadding = 8.dp,
                            horizontalPadding = 4.dp
                        )
                        val maxModelTokens = summary.byModel.maxOfOrNull { it.totalTokens }?.coerceAtLeast(1L) ?: 1L
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            summary.byModel.forEach { item ->
                                ModelBreakdownRow(
                                    item = item,
                                    maxTokens = maxModelTokens,
                                    isDark = isDark,
                                    warningTextColor = warningTextColor,
                                    onConfigurePrice = {
                                        val existingOverride = state.allCustomOverrides.firstOrNull {
                                            it.modelKey.equals(item.modelName, ignoreCase = true)
                                        }
                                        pricingEditorTarget = PricingEditorTarget(
                                            modelKey = existingOverride?.modelKey ?: item.modelName,
                                            inputPer1M = existingOverride?.inputPer1M ?: item.inputPer1M,
                                            outputPer1M = existingOverride?.outputPer1M ?: item.outputPer1M,
                                            cacheReadPer1M = existingOverride?.cacheReadPer1M ?: item.cacheReadPer1M,
                                            cacheWritePer1M = existingOverride?.cacheWritePer1M ?: item.cacheWritePer1M,
                                            hasCustomOverride = existingOverride != null
                                        )
                                    }
                                )
                            }
                        }
                    }

                    if (summary.byCategory.isNotEmpty()) {
                        SettingsSectionHeading(
                            title = stringResource(R.string.usage_section_by_category),
                            topPadding = 16.dp,
                            bottomPadding = 8.dp,
                            horizontalPadding = 4.dp
                        )
                        val maxCatTokens = summary.byCategory.maxOfOrNull { it.totalTokens }?.coerceAtLeast(1L) ?: 1L
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            summary.byCategory.forEach { item ->
                                CategoryBreakdownRow(
                                    item = item,
                                    maxTokens = maxCatTokens,
                                    isDark = isDark
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }

    if (showPricingCatalogDialog) {
        PricingCatalogDialog(
            catalogVersion = state.catalogVersion,
            builtinCatalog = state.builtinCatalog,
            customOverrides = state.allCustomOverrides,
            onDismiss = { showPricingCatalogDialog = false },
            onAddCustom = {
                showPricingCatalogDialog = false
                pricingEditorTarget = PricingEditorTarget(
                    modelKey = "",
                    inputPer1M = null,
                    outputPer1M = null,
                    cacheReadPer1M = null,
                    cacheWritePer1M = null,
                    hasCustomOverride = false
                )
            },
            onEditOverride = { override ->
                showPricingCatalogDialog = false
                pricingEditorTarget = PricingEditorTarget(
                    modelKey = override.modelKey,
                    inputPer1M = override.inputPer1M,
                    outputPer1M = override.outputPer1M,
                    cacheReadPer1M = override.cacheReadPer1M,
                    cacheWritePer1M = override.cacheWritePer1M,
                    hasCustomOverride = true
                )
            },
            onEditBuiltin = { rate ->
                showPricingCatalogDialog = false
                val existing = state.allCustomOverrides.firstOrNull {
                    it.modelKey.equals(rate.modelKey, ignoreCase = true)
                }
                pricingEditorTarget = PricingEditorTarget(
                    modelKey = rate.modelKey,
                    inputPer1M = existing?.inputPer1M ?: rate.inputPer1M,
                    outputPer1M = existing?.outputPer1M ?: rate.outputPer1M,
                    cacheReadPer1M = existing?.cacheReadPer1M ?: rate.cacheReadPer1M,
                    cacheWritePer1M = existing?.cacheWritePer1M ?: rate.cacheWritePer1M,
                    hasCustomOverride = existing != null
                )
            }
        )
    }

    pricingEditorTarget?.let { target ->
        ModelPricingEditorDialog(
            target = target,
            errorTextColor = errorTextColor,
            onDismiss = { pricingEditorTarget = null },
            onSave = { modelKey, input, output, cacheRead, cacheWrite ->
                pricingEditorTarget = null
                viewModel.savePricingOverride(modelKey, input, output, cacheRead, cacheWrite)
            },
            onDelete = { modelKey ->
                pricingEditorTarget = null
                viewModel.deletePricingOverride(modelKey)
            }
        )
    }

    if (showClearLocalDialog) {
        HigActionDialog(
            title = stringResource(R.string.usage_clear_local_title),
            message = stringResource(R.string.usage_clear_local_message),
            primaryActionLabel = stringResource(R.string.usage_clear_confirm),
            primaryActionColor = errorTextColor,
            onPrimaryAction = {
                showClearLocalDialog = false
                viewModel.clearLocalUsage()
            },
            onDismissRequest = { showClearLocalDialog = false },
            secondaryActionLabel = stringResource(R.string.cancel),
            onSecondaryAction = { showClearLocalDialog = false }
        )
    }

    if (showClearCloudDialog) {
        val message = state.accountEmail?.let { email ->
            stringResource(R.string.usage_clear_cloud_message, email)
        } ?: stringResource(R.string.usage_clear_cloud_message_generic)
        HigActionDialog(
            title = stringResource(R.string.usage_clear_cloud_title),
            message = message,
            primaryActionLabel = stringResource(R.string.usage_clear_confirm),
            primaryActionColor = errorTextColor,
            onPrimaryAction = {
                showClearCloudDialog = false
                viewModel.clearCloudUsage()
            },
            onDismissRequest = { showClearCloudDialog = false },
            secondaryActionLabel = stringResource(R.string.cancel),
            onSecondaryAction = { showClearCloudDialog = false }
        )
    }
}

@Composable
private fun RangeSelectorBar(
    selectedRange: UsageRange,
    onSelectRange: (UsageRange) -> Unit
) {
    val options = listOf(
        UsageRange.TODAY to stringResource(R.string.usage_range_today),
        UsageRange.SEVEN_DAYS to stringResource(R.string.usage_range_7d),
        UsageRange.THIRTY_DAYS to stringResource(R.string.usage_range_30d),
        UsageRange.ALL to stringResource(R.string.usage_range_all)
    )
    SegmentedPillBar(
        options = options,
        selected = selectedRange,
        onSelect = onSelectRange
    )
}

@Composable
private fun ScopeSelectorBar(
    selectedScope: UsageScope,
    onSelectScope: (UsageScope) -> Unit
) {
    val options = listOf(
        UsageScope.ALL to stringResource(R.string.usage_scope_all),
        UsageScope.CLOUD to stringResource(R.string.usage_scope_cloud),
        UsageScope.LOCAL to stringResource(R.string.usage_scope_local)
    )
    SegmentedPillBar(
        options = options,
        selected = selectedScope,
        onSelect = onSelectScope
    )
}

@Composable
private fun <T> SegmentedPillBar(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit
) {
    val colors = settingsMaterialColors()
    SettingsMaterialGroup(shape = RoundedCornerShape(12.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            options.forEach { (value, label) ->
                val isSelected = value == selected
                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 40.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onSelect(value) },
                    shape = RoundedCornerShape(10.dp),
                    color = if (isSelected) colors.primaryLabel else Color.Transparent,
                    tonalElevation = 0.dp
                ) {
                    Box(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (isSelected) colors.canvas else colors.secondaryLabel,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun InlineStatusBanner(
    message: String,
    textColor: Color,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    SettingsMaterialGroup {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = textColor,
                modifier = Modifier.weight(1f)
            )
            if (actionLabel != null && onAction != null) {
                TextButton(
                    onClick = onAction,
                    colors = settingsTextButtonColors()
                ) {
                    Text(actionLabel)
                }
            }
        }
    }
}

@Composable
private fun UsageEmptyStateCard() {
    val colors = settingsMaterialColors()
    SettingsMaterialGroup {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = stringResource(R.string.usage_empty_title),
                style = MaterialTheme.typography.titleMedium,
                color = colors.primaryLabel,
                textAlign = TextAlign.Center
            )
            Text(
                text = stringResource(R.string.usage_empty_message),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.secondaryLabel,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun UsageOverviewCard(
    totals: UsageTotals,
    warningTextColor: Color
) {
    val colors = settingsMaterialColors()
    SettingsMaterialGroup {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = stringResource(R.string.usage_estimated_cost),
                            style = MaterialTheme.typography.labelLarge,
                            color = colors.secondaryLabel
                        )
                        SettingsHelpTooltipIcon(
                            helpText = stringResource(R.string.usage_overview_help)
                        )
                    }
                    Text(
                        text = formatUsd(totals.estimatedCostUsd),
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.primaryLabel
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = stringResource(R.string.usage_total_tokens),
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.secondaryLabel
                    )
                    Text(
                        text = formatLargeTokenCount(totals.totalTokens),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.primaryLabel
                    )
                }
            }

            HorizontalDivider(color = colors.separator)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                OverviewMetricColumn(
                    label = stringResource(R.string.usage_input_tokens),
                    value = formatLargeTokenCount(totals.inputTokens),
                    modifier = Modifier.weight(1f)
                )
                OverviewMetricColumn(
                    label = stringResource(R.string.usage_output_tokens),
                    value = formatLargeTokenCount(totals.outputTokens),
                    modifier = Modifier.weight(1f)
                )
                OverviewMetricColumn(
                    label = stringResource(R.string.usage_request_count),
                    value = stringResource(R.string.usage_request_count_value, totals.requestCount),
                    modifier = Modifier.weight(1f)
                )
            }

            val hitRate = totals.cacheHitRate
            if (hitRate != null || totals.reasoningTokens > 0L) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    if (hitRate != null) {
                        OverviewMetricColumn(
                            label = stringResource(R.string.usage_cache_hit_rate),
                            value = formatPercent(hitRate),
                            modifier = Modifier.weight(1f)
                        )
                    }
                    if (totals.reasoningTokens > 0L) {
                        OverviewMetricColumn(
                            label = stringResource(R.string.usage_reasoning_tokens),
                            value = formatLargeTokenCount(totals.reasoningTokens),
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            if (totals.unpricedModelCount > 0) {
                Text(
                    text = stringResource(R.string.usage_unpriced_models_notice, totals.unpricedModelCount),
                    style = MaterialTheme.typography.bodySmall,
                    color = warningTextColor
                )
            }
        }
    }
}

@Composable
private fun OverviewMetricColumn(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    val colors = settingsMaterialColors()
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = colors.secondaryLabel,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.Medium,
            color = colors.primaryLabel,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun DailyTrendCard(
    daily: List<UsageDailyPoint>,
    isDark: Boolean
) {
    val colors = settingsMaterialColors()
    val visibleDays = remember(daily) { daily.takeLast(14) }
    var selectedIndex by remember(visibleDays) { mutableStateOf(visibleDays.lastIndex.coerceAtLeast(0)) }
    val selectedDay = visibleDays.getOrNull(selectedIndex) ?: return
    val maxTokens = remember(visibleDays) {
        visibleDays.maxOfOrNull { it.totalTokens }?.coerceAtLeast(1L) ?: 1L
    }
    val activeBarColor = if (isDark) UsageAccentBarDark else UsageAccentBarLight
    val idleBarColor = colors.controlFill

    SettingsMaterialGroup {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = selectedDay.date,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.primaryLabel
                )
                Text(
                    text = "${formatLargeTokenCount(selectedDay.totalTokens)} · ${formatUsd(selectedDay.estimatedCostUsd)}",
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.secondaryLabel
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(108.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.Bottom
            ) {
                visibleDays.forEachIndexed { index, point ->
                    val fraction = (point.totalTokens.toFloat() / maxTokens.toFloat()).coerceIn(0.06f, 1f)
                    val isSelected = index == selectedIndex
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxSize()
                            .clickable { selectedIndex = index },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Bottom
                    ) {
                        Canvas(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                        ) {
                            val barWidth = size.width.coerceAtMost(24.dp.toPx())
                            val barHeight = max(6.dp.toPx(), size.height * fraction)
                            val left = (size.width - barWidth) / 2f
                            drawRoundRect(
                                color = if (isSelected) activeBarColor else idleBarColor,
                                topLeft = Offset(left, size.height - barHeight),
                                size = Size(barWidth, barHeight),
                                cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                            )
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        val shortLabel = point.date.takeLast(2)
                        val showLabel = visibleDays.size <= 7 || index == 0 || index == visibleDays.lastIndex || isSelected
                        Text(
                            text = if (showLabel) shortLabel else "",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isSelected) colors.primaryLabel else colors.secondaryLabel,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ModelBreakdownRow(
    item: UsageModelBreakdown,
    maxTokens: Long,
    isDark: Boolean,
    warningTextColor: Color,
    onConfigurePrice: () -> Unit
) {
    val colors = settingsMaterialColors()
    var expanded by remember(item.modelName, item.isLocalFree) { mutableStateOf(false) }
    val barColor = if (isDark) UsageAccentBarDark else UsageAccentBarLight
    val ratio = (item.totalTokens.toFloat() / maxTokens.toFloat()).coerceIn(0.02f, 1f)

    SettingsMaterialGroup {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { expanded = !expanded }
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.modelName,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium,
                        color = colors.primaryLabel,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${stringResource(R.string.usage_request_count_value, item.requestCount)} · ${formatLargeTokenCount(item.totalTokens)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.secondaryLabel,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Column(horizontalAlignment = Alignment.End) {
                    val costLabel = when {
                        item.pricingSource == PricingSource.FREE_LOCAL -> stringResource(R.string.usage_free_local_label)
                        item.estimatedCostUsd != null -> formatUsd(item.estimatedCostUsd)
                        else -> stringResource(R.string.usage_unpriced_label)
                    }
                    Text(
                        text = costLabel,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = if (item.estimatedCostUsd == null && item.pricingSource == PricingSource.UNPRICED) {
                            warningTextColor
                        } else {
                            colors.primaryLabel
                        },
                        maxLines = 1
                    )
                }
                Spacer(modifier = Modifier.width(4.dp))
                Icon(
                    imageVector = Icons.Rounded.KeyboardArrowDown,
                    contentDescription = null,
                    modifier = Modifier
                        .size(18.dp)
                        .rotate(if (expanded) 180f else 0f),
                    tint = colors.secondaryLabel
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(colors.controlFill)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(ratio)
                        .height(4.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(barColor)
                )
            }

            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically(),
                exit = shrinkVertically()
            ) {
                Column(
                    modifier = Modifier.padding(top = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    DetailKeyValueRow(
                        label = stringResource(R.string.usage_input_tokens),
                        value = formatLargeTokenCount(item.inputTokens)
                    )
                    DetailKeyValueRow(
                        label = stringResource(R.string.usage_output_tokens),
                        value = formatLargeTokenCount(item.outputTokens)
                    )
                    if (item.cacheReadTokens > 0L) {
                        DetailKeyValueRow(
                            label = stringResource(R.string.usage_cache_read_tokens),
                            value = formatLargeTokenCount(item.cacheReadTokens)
                        )
                    }
                    if (item.cacheWriteTokens > 0L) {
                        DetailKeyValueRow(
                            label = stringResource(R.string.usage_cache_write_tokens),
                            value = formatLargeTokenCount(item.cacheWriteTokens)
                        )
                    }
                    if (item.reasoningTokens > 0L) {
                        DetailKeyValueRow(
                            label = stringResource(R.string.usage_reasoning_tokens),
                            value = formatLargeTokenCount(item.reasoningTokens)
                        )
                    }
                    if (item.inputPer1M != null && item.outputPer1M != null && item.pricingSource != PricingSource.FREE_LOCAL) {
                        DetailKeyValueRow(
                            label = pricingSourceLabel(item.pricingSource),
                            value = stringResource(
                                R.string.usage_pricing_rate_summary,
                                formatRate(item.inputPer1M),
                                formatRate(item.outputPer1M)
                            )
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TextButton(
                            onClick = onConfigurePrice,
                            colors = settingsTextButtonColors()
                        ) {
                            Text(
                                text = stringResource(
                                    if (item.pricingSource == PricingSource.UNPRICED) {
                                        R.string.usage_set_price
                                    } else {
                                        R.string.usage_edit_price
                                    }
                                )
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CategoryBreakdownRow(
    item: UsageCategoryBreakdown,
    maxTokens: Long,
    isDark: Boolean
) {
    val colors = settingsMaterialColors()
    val barColor = if (isDark) UsageAccentBarDark else UsageAccentBarLight
    val ratio = (item.totalTokens.toFloat() / maxTokens.toFloat()).coerceIn(0.02f, 1f)
    SettingsMaterialGroup {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = categoryLabel(item.category),
                        style = MaterialTheme.typography.bodyLarge,
                        color = colors.primaryLabel,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${stringResource(R.string.usage_request_count_value, item.requestCount)} · ${formatLargeTokenCount(item.totalTokens)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.secondaryLabel
                    )
                }
                Text(
                    text = formatUsd(item.estimatedCostUsd),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = colors.primaryLabel
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(colors.controlFill)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(ratio)
                        .height(4.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(barColor)
                )
            }
        }
    }
}

@Composable
private fun DetailKeyValueRow(label: String, value: String) {
    val colors = settingsMaterialColors()
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = colors.secondaryLabel
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            color = colors.primaryLabel
        )
    }
}

@Composable
private fun PricingCatalogDialog(
    catalogVersion: String,
    builtinCatalog: List<ModelPricingRate>,
    customOverrides: List<ModelPricingOverride>,
    onDismiss: () -> Unit,
    onAddCustom: () -> Unit,
    onEditOverride: (ModelPricingOverride) -> Unit,
    onEditBuiltin: (ModelPricingRate) -> Unit
) {
    val colors = settingsMaterialColors()
    HigActionDialog(
        title = stringResource(R.string.usage_pricing_dialog_title),
        message = stringResource(R.string.usage_pricing_dialog_catalog_version, catalogVersion),
        primaryActionLabel = stringResource(R.string.usage_pricing_add_custom),
        onPrimaryAction = onAddCustom,
        secondaryActionLabel = stringResource(R.string.usage_close),
        onSecondaryAction = onDismiss,
        onDismissRequest = onDismiss
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (customOverrides.isNotEmpty()) {
                Text(
                    text = stringResource(R.string.usage_pricing_custom_section),
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.secondaryLabel
                )
                customOverrides.forEach { override ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onEditOverride(override) }
                            .padding(vertical = 8.dp, horizontal = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = override.modelKey,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = colors.primaryLabel,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "$${formatRate(override.inputPer1M)} / $${formatRate(override.outputPer1M)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.secondaryLabel
                        )
                    }
                }
                HorizontalDivider(color = colors.separator)
            }

            Text(
                text = stringResource(R.string.usage_pricing_builtin_section),
                style = MaterialTheme.typography.labelLarge,
                color = colors.secondaryLabel
            )
            builtinCatalog.forEach { rate ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onEditBuiltin(rate) }
                        .padding(vertical = 6.dp, horizontal = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = rate.displayName,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.primaryLabel,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "$${formatRate(rate.inputPer1M)} / $${formatRate(rate.outputPer1M)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.secondaryLabel
                    )
                }
            }
        }
    }
}

@Composable
private fun ModelPricingEditorDialog(
    target: PricingEditorTarget,
    errorTextColor: Color,
    onDismiss: () -> Unit,
    onSave: (String, Double, Double, Double?, Double?) -> Unit,
    onDelete: (String) -> Unit
) {
    var modelKey by remember(target) { mutableStateOf(target.modelKey) }
    var inputText by remember(target) { mutableStateOf(target.inputPer1M?.let(::formatRate).orEmpty()) }
    var outputText by remember(target) { mutableStateOf(target.outputPer1M?.let(::formatRate).orEmpty()) }
    var cacheReadText by remember(target) { mutableStateOf(target.cacheReadPer1M?.let(::formatRate).orEmpty()) }
    var cacheWriteText by remember(target) { mutableStateOf(target.cacheWritePer1M?.let(::formatRate).orEmpty()) }
    var showError by remember(target) { mutableStateOf(false) }

    HigActionDialog(
        title = stringResource(R.string.usage_pricing_edit_title),
        message = null,
        primaryActionLabel = stringResource(R.string.save),
        onPrimaryAction = {
            val cleanModel = modelKey.trim().lowercase()
            val inputVal = inputText.trim().toDoubleOrNull()
            val outputVal = outputText.trim().toDoubleOrNull()
            val cacheReadVal = cacheReadText.trim().takeIf { it.isNotEmpty() }?.toDoubleOrNull()
            val cacheWriteVal = cacheWriteText.trim().takeIf { it.isNotEmpty() }?.toDoubleOrNull()
            val validRate: (Double?) -> Boolean = { it != null && it.isFinite() && it in 0.0..10_000.0 }
            val validCacheRead = cacheReadText.isBlank() || validRate(cacheReadVal)
            val validCacheWrite = cacheWriteText.isBlank() || validRate(cacheWriteVal)
            if (!ValidPricingModelKeyRegex.matches(cleanModel) || !validRate(inputVal) ||
                !validRate(outputVal) || !validCacheRead || !validCacheWrite
            ) {
                showError = true
            } else {
                onSave(cleanModel, inputVal!!, outputVal!!, cacheReadVal, cacheWriteVal)
            }
        },
        secondaryActionLabel = stringResource(R.string.cancel),
        onSecondaryAction = onDismiss,
        onDismissRequest = onDismiss
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = modelKey,
                onValueChange = {
                    modelKey = it
                    showError = false
                },
                label = { Text(stringResource(R.string.usage_pricing_field_model)) },
                placeholder = { Text(stringResource(R.string.usage_pricing_field_model_hint)) },
                singleLine = true,
                shape = RoundedCornerShape(10.dp),
                colors = settingsTextFieldColors(),
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = inputText,
                onValueChange = {
                    inputText = it
                    showError = false
                },
                label = { Text(stringResource(R.string.usage_pricing_field_input)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                shape = RoundedCornerShape(10.dp),
                colors = settingsTextFieldColors(),
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = outputText,
                onValueChange = {
                    outputText = it
                    showError = false
                },
                label = { Text(stringResource(R.string.usage_pricing_field_output)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                shape = RoundedCornerShape(10.dp),
                colors = settingsTextFieldColors(),
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = cacheReadText,
                onValueChange = {
                    cacheReadText = it
                    showError = false
                },
                label = { Text(stringResource(R.string.usage_pricing_field_cache_read)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                shape = RoundedCornerShape(10.dp),
                colors = settingsTextFieldColors(),
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = cacheWriteText,
                onValueChange = {
                    cacheWriteText = it
                    showError = false
                },
                label = { Text(stringResource(R.string.usage_pricing_field_cache_write)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                shape = RoundedCornerShape(10.dp),
                colors = settingsTextFieldColors(),
                modifier = Modifier.fillMaxWidth()
            )
            if (showError) {
                Text(
                    text = stringResource(R.string.usage_pricing_invalid_input),
                    style = MaterialTheme.typography.bodySmall,
                    color = errorTextColor
                )
            }
            if (target.hasCustomOverride && target.modelKey.isNotBlank()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(
                        onClick = { onDelete(target.modelKey) },
                        colors = settingsTextButtonColors()
                    ) {
                        Text(
                            text = stringResource(R.string.usage_pricing_remove_override),
                            color = errorTextColor
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun categoryLabel(category: UsageCategory): String = stringResource(
    when (category) {
        UsageCategory.CHAT -> R.string.usage_category_chat
        UsageCategory.TOOL -> R.string.usage_category_tool
        UsageCategory.COMPACTION -> R.string.usage_category_compaction
        UsageCategory.MEMORY -> R.string.usage_category_memory
        UsageCategory.SCHEDULED -> R.string.usage_category_scheduled
        UsageCategory.TITLE -> R.string.usage_category_title
        UsageCategory.RECOMMENDATION -> R.string.usage_category_recommendation
    }
)

@Composable
private fun pricingSourceLabel(source: PricingSource): String = stringResource(
    when (source) {
        PricingSource.CUSTOM -> R.string.usage_pricing_source_custom
        PricingSource.CLOUD_CATALOG -> R.string.usage_pricing_source_cloud
        PricingSource.BUILTIN_CATALOG -> R.string.usage_pricing_source_builtin
        PricingSource.FREE_LOCAL -> R.string.usage_free_local_label
        PricingSource.UNPRICED -> R.string.usage_unpriced_label
    }
)

private fun formatLargeTokenCount(tokens: Long): String = when {
    tokens >= 1_000_000L -> String.format(Locale.US, "%.2fM", tokens / 1_000_000.0)
    tokens >= 10_000L -> String.format(Locale.US, "%.1fk", tokens / 1_000.0)
    tokens >= 1_000L -> String.format(Locale.US, "%.2fk", tokens / 1_000.0)
    else -> tokens.toString()
}

private fun formatUsd(usd: Double): String = when {
    usd == 0.0 -> "$0.00"
    usd < 0.01 -> String.format(Locale.US, "$%.4f", usd)
    else -> String.format(Locale.US, "$%.2f", usd)
}

private fun formatRate(rate: Double): String {
    val formatted = String.format(Locale.US, "%.4f", rate)
    return formatted.trimEnd('0').trimEnd('.')
}

private fun formatPercent(ratio: Double): String =
    String.format(Locale.US, "%.1f%%", (ratio * 100.0).coerceIn(0.0, 100.0))
