package cn.nabr.chatwithchat.presentation.ui.setting

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Article
import androidx.compose.material.icons.automirrored.outlined.Label
import androidx.compose.material.icons.automirrored.outlined.ShowChart
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Thermostat
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.nabr.chatwithchat.R
import cn.nabr.chatwithchat.presentation.common.OverflowMenuButton
import cn.nabr.chatwithchat.presentation.common.OverflowMenuDivider
import cn.nabr.chatwithchat.presentation.common.OverflowMenuItem
import cn.nabr.chatwithchat.presentation.common.ProviderProtocolSelector
import cn.nabr.chatwithchat.presentation.common.ProviderToolStrategySelector
import cn.nabr.chatwithchat.presentation.common.SettingItem
import cn.nabr.chatwithchat.presentation.common.SettingsMaterialGroup
import cn.nabr.chatwithchat.presentation.common.SettingsTopAppBar
import cn.nabr.chatwithchat.presentation.common.settingsCanvasBackground
import cn.nabr.chatwithchat.presentation.common.settingsSwitchColors
import cn.nabr.chatwithchat.util.formatPlatformTimeout

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlatformSettingScreen(
    modifier: Modifier = Modifier,
    settingViewModel: PlatformSettingViewModel = hiltViewModel(),
    onNavigationClick: () -> Unit,
    onNavigateToContextStrategy: (platformUid: String) -> Unit,
    onNavigateToHeaders: (platformUid: String) -> Unit
) {
    val scrollState = rememberScrollState()
    val platform by settingViewModel.platformState.collectAsStateWithLifecycle()
    val dialogState by settingViewModel.dialogState.collectAsStateWithLifecycle()
    val isDeleted by settingViewModel.isDeleted.collectAsStateWithLifecycle()
    val cloudImportModels by settingViewModel.cloudImportModels.collectAsStateWithLifecycle()

    LaunchedEffect(isDeleted) {
        if (isDeleted) {
            onNavigationClick()
        }
    }

    platform?.let { platformData ->
        Scaffold(
            modifier = modifier.settingsCanvasBackground(),
            topBar = {
                PlatformTopAppBar(
                    title = platformData.name,
                    onNavigationClick = onNavigationClick,
                    onDeleteClick = settingViewModel::openDeleteDialog,
                    onNavigateToHeaders = { onNavigateToHeaders(platformData.uid) }
                )
            },
            containerColor = Color.Transparent
        ) { innerPadding ->
            Column(
                Modifier
                    .padding(innerPadding)
                    .verticalScroll(scrollState)
            ) {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    SettingsRow(
                        title = stringResource(R.string.enable_api),
                        toggleValue = platformData.enabled,
                        onClick = { settingViewModel.toggleEnabled() },
                        trailingContent = {
                            Switch(checked = platformData.enabled, onCheckedChange = null, colors = settingsSwitchColors())
                        }
                    )
                }
                CloudModelSyncSettings(platformData, cloudImportModels, settingViewModel::reloadCloudImportModels)
                SettingsMaterialGroup(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        ProviderProtocolSelector(
                            protocol = platformData.resolvedApiProtocol,
                            onChange = { settingViewModel.updatePlatform(platformData.copy(apiProtocol = it), syncToCloud = true) }
                        )
                    }
                    SettingItem(
                        modifier = Modifier.heightIn(min = 64.dp),
                        title = stringResource(R.string.platform_name),
                        description = platformData.name,
                        enabled = platformData.enabled,
                        onItemClick = settingViewModel::openPlatformNameDialog,
                        showTrailingIcon = true,
                        showLeadingIcon = true,
                        showDivider = true,
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.Label,
                                contentDescription = stringResource(R.string.platform_name_icon)
                            )
                        }
                    )
                    SettingItem(
                        modifier = Modifier.heightIn(min = 64.dp),
                        title = stringResource(R.string.api_url),
                        description = platformData.apiUrl,
                        enabled = platformData.enabled,
                        onItemClick = settingViewModel::openApiUrlDialog,
                        showTrailingIcon = true,
                        showLeadingIcon = true,
                        showDivider = true,
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Outlined.Link,
                                contentDescription = stringResource(R.string.url_icon)
                            )
                        }
                    )
                    SettingItem(
                        modifier = Modifier.heightIn(min = 64.dp),
                        title = stringResource(R.string.api_key),
                        description = if (platformData.token.isNullOrEmpty()) {
                            stringResource(R.string.token_not_set)
                        } else {
                            stringResource(R.string.provider_key_set)
                        },
                        enabled = platformData.enabled,
                        onItemClick = settingViewModel::openApiTokenDialog,
                        showTrailingIcon = true,
                        showLeadingIcon = true,
                        showDivider = true,
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Outlined.Key,
                                contentDescription = stringResource(R.string.key_icon)
                            )
                        }
                    )
                    val notSetText = stringResource(R.string.not_set)
                    SettingItem(
                        modifier = Modifier.heightIn(min = 64.dp),
                        title = stringResource(R.string.temperature),
                        description = platformData.temperature?.toString() ?: notSetText,
                        enabled = platformData.enabled,
                        onItemClick = settingViewModel::openTemperatureDialog,
                        showTrailingIcon = true,
                        showLeadingIcon = true,
                        showDivider = true,
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Outlined.Thermostat,
                                contentDescription = stringResource(R.string.temperature_icon)
                            )
                        }
                    )
                    SettingItem(
                        modifier = Modifier.heightIn(min = 64.dp),
                        title = stringResource(R.string.top_p),
                        description = platformData.topP?.toString() ?: notSetText,
                        enabled = platformData.enabled,
                        onItemClick = settingViewModel::openTopPDialog,
                        showTrailingIcon = true,
                        showLeadingIcon = true,
                        showDivider = true,
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.ShowChart,
                                contentDescription = stringResource(R.string.top_p_icon)
                            )
                        }
                    )
                    SettingItem(
                        modifier = Modifier.heightIn(min = 64.dp),
                        title = stringResource(R.string.system_prompt),
                        description = platformData.systemPrompt,
                        enabled = platformData.enabled,
                        onItemClick = settingViewModel::openSystemPromptDialog,
                        showTrailingIcon = true,
                        showLeadingIcon = true,
                        showDivider = true,
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.Article,
                                contentDescription = stringResource(R.string.system_prompt_icon)
                            )
                        }
                    )
                    SettingItem(
                        modifier = Modifier.heightIn(min = 64.dp),
                        title = stringResource(R.string.timeout),
                        description = formatPlatformTimeout(platformData.timeout, stringResource(R.string.off)),
                        enabled = platformData.enabled,
                        onItemClick = settingViewModel::openTimeoutDialog,
                        showTrailingIcon = true,
                        showLeadingIcon = true,
                        showDivider = true,
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Outlined.Timer,
                                contentDescription = stringResource(R.string.timeout_icon)
                            )
                        }
                    )

                }

                var advanced by rememberSaveable(platformData.uid) { mutableStateOf(false) }
                Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    AdvancedSettingsRow(stringResource(R.string.provider_advanced), advanced) { advanced = !advanced }
                    if (advanced) {
                        SettingsMaterialGroup {
                            Column(Modifier.padding(16.dp)) {
                                ProviderToolStrategySelector(
                                    strategy = platformData.toolCallStrategy,
                                    onChange = { settingViewModel.updatePlatform(platformData.copy(toolCallStrategy = it)) }
                                )
                            }
                        }
                    }
                }

                PlatformNameDialog(dialogState, platformData.name, settingViewModel)
                APIUrlDialog(dialogState, platformData.apiUrl, settingViewModel, platformData.isFullApiUrl)
                APIKeyDialog(dialogState, settingViewModel)
                TemperatureDialog(dialogState, platformData.temperature, settingViewModel)
                TopPDialog(dialogState, platformData.topP, settingViewModel)
                SystemPromptDialog(dialogState, platformData.systemPrompt ?: "", settingViewModel)
                TimeoutDialog(dialogState, platformData.timeout, settingViewModel)
                DeletePlatformDialog(dialogState, settingViewModel)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlatformTopAppBar(
    title: String,
    onNavigationClick: () -> Unit,
    onDeleteClick: () -> Unit,
    onNavigateToHeaders: () -> Unit
) {
    SettingsTopAppBar(
        title = title,
        onNavigationClick = onNavigationClick,
        actions = {
            OverflowMenuButton(stringResource(R.string.more_options)) { dismiss ->
                OverflowMenuItem(R.string.simulated_request_headers, Icons.Outlined.Code) {
                    dismiss()
                    onNavigateToHeaders()
                }
                OverflowMenuDivider()
                OverflowMenuItem(R.string.delete_platform, Icons.Outlined.DeleteOutline, isDestructive = true) {
                    dismiss()
                    onDeleteClick()
                }
            }
        }
    )
}
