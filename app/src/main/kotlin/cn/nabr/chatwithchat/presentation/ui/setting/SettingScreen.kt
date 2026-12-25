package cn.nabr.chatwithchat.presentation.ui.setting

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.nabr.chatwithchat.R
import cn.nabr.chatwithchat.data.database.entity.PlatformV2
import cn.nabr.chatwithchat.data.model.ThemeMode
import cn.nabr.chatwithchat.data.tool.ChatTaskAction
import cn.nabr.chatwithchat.data.tool.ResolvedToolCatalogEntry
import cn.nabr.chatwithchat.data.tool.ToolCallingMode
import cn.nabr.chatwithchat.data.tool.ToolCatalogEntry
import cn.nabr.chatwithchat.data.websearch.WebSearchBackend
import cn.nabr.chatwithchat.data.websearch.WebSearchMode
import cn.nabr.chatwithchat.presentation.common.AppleBlue
import cn.nabr.chatwithchat.presentation.common.AppleCyan
import cn.nabr.chatwithchat.presentation.common.AppleGray
import cn.nabr.chatwithchat.presentation.common.AppleGreen
import cn.nabr.chatwithchat.presentation.common.AppleIndigo
import cn.nabr.chatwithchat.presentation.common.AppleOrange
import cn.nabr.chatwithchat.presentation.common.ApplePink
import cn.nabr.chatwithchat.presentation.common.ApplePurple
import cn.nabr.chatwithchat.presentation.common.AppleRed
import cn.nabr.chatwithchat.presentation.common.AppleTeal
import cn.nabr.chatwithchat.presentation.common.AppleYellow
import cn.nabr.chatwithchat.presentation.common.HigActionDialog
import cn.nabr.chatwithchat.presentation.common.LocalThemeViewModel
import cn.nabr.chatwithchat.presentation.common.LocalToolPermissionRequester
import cn.nabr.chatwithchat.presentation.common.SettingsHelpTooltipIcon
import cn.nabr.chatwithchat.presentation.common.SettingsMaterialGroup
import cn.nabr.chatwithchat.presentation.common.SettingsTopAppBar
import cn.nabr.chatwithchat.presentation.common.isSettingsDarkTheme
import cn.nabr.chatwithchat.presentation.common.settingsCanvasBackground
import cn.nabr.chatwithchat.presentation.common.settingsMaterialColors
import cn.nabr.chatwithchat.presentation.common.settingsSwitchColors
import cn.nabr.chatwithchat.presentation.common.settingsTextFieldColors
import cn.nabr.chatwithchat.presentation.ui.chat.MainCloudConversationHost

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingScreen(
    modifier: Modifier = Modifier,
    settingViewModel: SettingViewModelV2 = hiltViewModel(),
    onNavigationClick: () -> Unit,
    onAccount: () -> Unit,
    onNavigateToAddPlatform: () -> Unit,
    onNavigateToPlatformSetting: (String) -> Unit,
    onNavigateToModelManagement: () -> Unit,
    onNavigateToToolSettings: () -> Unit,
    onNavigateToUsageStatistics: () -> Unit = {},
    onNavigateToMemory: () -> Unit,
    onNavigateToStickerLibrary: () -> Unit,
    onNavigateToSkills: () -> Unit,
    onNavigateToScheduledTasks: () -> Unit,
    onNavigateToMcpServers: () -> Unit,
    onNavigateToAboutPage: () -> Unit
) {
    val cloud by MainCloudConversationHost.forApplication(LocalContext.current).state.collectAsStateWithLifecycle()
    val platformState by settingViewModel.platformState.collectAsStateWithLifecycle()
    val dialogState by settingViewModel.dialogState.collectAsStateWithLifecycle()
    val scrollState = rememberScrollState()
    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                settingViewModel.fetchPlatforms()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .settingsCanvasBackground(),
        topBar = {
            SettingsTopAppBar(
                title = stringResource(R.string.settings),
                onNavigationClick = onNavigationClick,
                actions = { ThemeModeToggleAction() }
            )
        },
        containerColor = Color.Transparent
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(scrollState)
                // Keep safe spacing inside the scroll content; the viewport reaches the system bars.
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
                .padding(horizontal = 16.dp)
        ) {
            SettingsSection(title = stringResource(R.string.cloud_account)) {
                SettingsRow(
                    title = cloud.accountEmail ?: stringResource(
                        when {
                            cloud.connected -> R.string.cloud_account_manage
                            cloud.profileInvalid -> R.string.cloud_connection
                            cloud.restorePending -> R.string.cloud_reconnect
                            else -> R.string.cloud_sign_in_or_register
                        }
                    ),
                    leadingIcon = Icons.Outlined.Person,
                    leadingIconTint = AppleBlue,
                    onClick = onAccount
                )
            }
            SettingsSection(title = stringResource(R.string.settings_section_models_providers)) {
                SettingsRow(
                    title = stringResource(R.string.add_platform),
                    leadingIcon = ImageVector.vectorResource(R.drawable.ic_settings_add),
                    leadingIconTint = AppleBlue,
                    onClick = onNavigateToAddPlatform
                )
                SettingsRow(
                    title = stringResource(R.string.model_management),
                    leadingIcon = ImageVector.vectorResource(R.drawable.ic_settings_tune),
                    leadingIconTint = AppleGray,
                    onClick = onNavigateToModelManagement
                )
                platformState.forEach { platform ->
                    PlatformItem(
                        platform = platform,
                        onItemClick = { onNavigateToPlatformSetting(platform.uid) }
                    )
                }
            }

            SettingsSection(title = stringResource(R.string.settings_section_personalization)) {
                SettingsRow(
                    title = stringResource(R.string.sticker_library),
                    leadingIcon = ImageVector.vectorResource(R.drawable.ic_settings_sticker),
                    leadingIconTint = AppleYellow,
                    onClick = onNavigateToStickerLibrary
                )
                SettingsRow(
                    title = stringResource(R.string.scheduled_tasks),
                    leadingIcon = ImageVector.vectorResource(R.drawable.ic_settings_scheduled),
                    leadingIconTint = AppleOrange,
                    onClick = onNavigateToScheduledTasks
                )
                SettingsRow(
                    title = stringResource(R.string.skills),
                    leadingIcon = ImageVector.vectorResource(R.drawable.ic_settings_skills),
                    leadingIconTint = ApplePurple,
                    onClick = onNavigateToSkills
                )
                SettingsRow(
                    title = stringResource(R.string.mcp_servers),
                    leadingIcon = ImageVector.vectorResource(R.drawable.ic_settings_mcp),
                    leadingIconTint = AppleTeal,
                    onClick = onNavigateToMcpServers
                )
            }

            SettingsSection(title = stringResource(R.string.settings_section_app)) {
                SettingsRow(
                    title = stringResource(R.string.tool_settings_title),
                    leadingIcon = ImageVector.vectorResource(R.drawable.ic_settings_tools),
                    leadingIconTint = AppleGray,
                    onClick = onNavigateToToolSettings
                )
                SettingsRow(
                    title = stringResource(R.string.usage_statistics_title),
                    leadingIcon = Icons.Outlined.BarChart,
                    leadingIconTint = AppleGreen,
                    onClick = onNavigateToUsageStatistics
                )
                SettingsRow(
                    title = stringResource(R.string.about),
                    leadingIcon = ImageVector.vectorResource(R.drawable.ic_settings_about),
                    leadingIconTint = AppleBlue,
                    onClick = onNavigateToAboutPage
                )
            }

            Spacer(modifier = Modifier.height(24.dp))

            if (dialogState.isDeleteDialogOpen) {
                DeletePlatformDialog(settingViewModel)
            }
        }
    }
}

/**
 * 顶栏右上角的明暗切换。点一次就把 [ThemeMode] 钉死在 LIGHT 或 DARK，从此不再跟随系统。
 *
 * 取反的依据是**当前实际渲染出来的**明暗，而不是存储的 [ThemeMode]：默认值是 SYSTEM，
 * 若按存储值取反（SYSTEM 视作浅色 -> 切到 DARK），在系统已经是深色时第一次点击等于原地不动，
 * 看起来就是按钮失灵。读 colorScheme 的亮度能同时覆盖 SYSTEM 和 Material You 两种来源。
 */
@Composable
private fun ThemeModeToggleAction() {
    val themeViewModel = LocalThemeViewModel.current
    val isDark = isSettingsDarkTheme()

    IconButton(
        onClick = {
            themeViewModel.updateThemeMode(if (isDark) ThemeMode.LIGHT else ThemeMode.DARK)
        }
    ) {
        Icon(
            imageVector = ImageVector.vectorResource(
                if (isDark) R.drawable.ic_settings_light_mode else R.drawable.ic_settings_dark_mode
            ),
            contentDescription = stringResource(
                if (isDark) R.string.switch_to_light_theme else R.string.switch_to_dark_theme
            )
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ToolSettingsScreen(
    modifier: Modifier = Modifier,
    settingViewModel: SettingViewModelV2 = hiltViewModel(),
    onNavigationClick: () -> Unit
) {
    val webSearchSettings by settingViewModel.webSearchSettings.collectAsStateWithLifecycle()
    val scrollState = rememberScrollState()
    val lifecycleOwner = LocalLifecycleOwner.current
    val toolPermissionRequester = LocalToolPermissionRequester.current
    var pendingPermissionTool by remember { mutableStateOf<ResolvedToolCatalogEntry?>(null) }

    LaunchedEffect(Unit) {
        settingViewModel.fetchWebSearchSettings()
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                settingViewModel.fetchWebSearchSettings()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .settingsCanvasBackground(),
        topBar = {
            SettingsTopAppBar(
                title = stringResource(R.string.tool_settings_title),
                onNavigationClick = onNavigationClick
            )
        },
        containerColor = Color.Transparent
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(scrollState)
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
                .padding(horizontal = 16.dp)
        ) {
            SettingsSection(title = stringResource(R.string.settings_section_tool_calling)) {
                ToolCallingModeItem(
                    mode = ToolCallingMode.Off,
                    selectedMode = webSearchSettings.toolCallingMode,
                    title = stringResource(R.string.tool_calling_mode_off),
                    onSelected = settingViewModel::updateToolCallingMode
                )
                ToolCallingModeItem(
                    mode = ToolCallingMode.Auto,
                    selectedMode = webSearchSettings.toolCallingMode,
                    title = stringResource(R.string.tool_calling_mode_auto),
                    onSelected = settingViewModel::updateToolCallingMode
                )
            }

            SettingsSection(title = stringResource(R.string.settings_section_callable_tools)) {
                webSearchSettings.tools.forEach { resolvedEntry ->
                    val entry = resolvedEntry.catalogEntry
                    val toolName = entry.definition.name
                    ToolEnabledItem(
                        toolName = toolName,
                        title = entry.settingsTitle(),
                        icon = entry.settingsIcon(),
                        enabled = resolvedEntry.isEnabled,
                        onEnabledChange = { _, enabled ->
                            when {
                                !enabled -> settingViewModel.updateToolEnabled(toolName, false)
                                entry.permissionRequirements.isEmpty() -> settingViewModel.updateToolEnabled(toolName, true)
                                else -> pendingPermissionTool = resolvedEntry
                            }
                        }
                    )
                }
            }

            SettingsSection(title = stringResource(R.string.settings_section_web_search)) {
                WebSearchModeItem(
                    mode = WebSearchMode.Off,
                    selectedMode = webSearchSettings.mode,
                    title = stringResource(R.string.web_search_mode_off),
                    onSelected = settingViewModel::updateWebSearchMode
                )
                WebSearchModeItem(
                    mode = WebSearchMode.Auto,
                    selectedMode = webSearchSettings.mode,
                    title = stringResource(R.string.web_search_mode_auto),
                    onSelected = settingViewModel::updateWebSearchMode
                )
            }

            SettingsSection(
                title = stringResource(R.string.settings_section_web_search_backend),
                helpText = stringResource(R.string.web_search_backend_help)
            ) {
                // 后端配好了但上面还是「关闭」的话，搜索工具根本不会上桌，而且一路上没有任何反馈。
                // 把这个状态摆在用户正在看的地方，别让它静默失败。
                if (webSearchSettings.mode == WebSearchMode.Off) {
                    WebSearchBackendInactiveNotice()
                }
                WebSearchBackendItem(
                    backend = WebSearchBackend.Searxng,
                    selectedBackend = webSearchSettings.backend,
                    title = stringResource(R.string.web_search_backend_searxng),
                    onSelected = settingViewModel::updateWebSearchBackend
                )
                WebSearchBackendItem(
                    backend = WebSearchBackend.AnySearch,
                    selectedBackend = webSearchSettings.backend,
                    title = stringResource(R.string.web_search_backend_anysearch),
                    onSelected = settingViewModel::updateWebSearchBackend
                )
                when (webSearchSettings.backend) {
                    WebSearchBackend.Searxng -> WebSearchBaseUrlItem(
                        baseUrl = webSearchSettings.searxngBaseUrl,
                        hasError = webSearchSettings.searxngBaseUrlError,
                        onBaseUrlChange = settingViewModel::updateWebSearchSearxngBaseUrl
                    )
                    WebSearchBackend.AnySearch -> AnySearchApiKeyItem(
                        apiKey = webSearchSettings.anySearchApiKey,
                        onApiKeyChange = settingViewModel::updateWebSearchAnySearchApiKey
                    )
                }
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }

    pendingPermissionTool?.let { resolvedEntry ->
        val entry = resolvedEntry.catalogEntry
        val title = entry.settingsTitle()
        HigActionDialog(
            title = stringResource(R.string.tool_permission_rationale_title, title),
            message = stringResource(R.string.tool_permission_rationale_description, title),
            primaryActionLabel = stringResource(R.string.grant_permission),
            onPrimaryAction = {
                pendingPermissionTool = null
                toolPermissionRequester.requestToolPermissions(entry.definition.name) { granted ->
                    if (granted) {
                        settingViewModel.updateToolEnabled(entry.definition.name, true)
                    }
                }
            },
            onDismissRequest = { pendingPermissionTool = null },
            secondaryActionLabel = stringResource(R.string.cancel),
            onSecondaryAction = { pendingPermissionTool = null }
        )
    }
}

@Composable
private fun ToolCatalogEntry.settingsTitle(): String = when (settings.presentationKey) {
    "web_search" -> stringResource(R.string.tool_web_search_title)
    "fetch_url" -> stringResource(R.string.tool_fetch_url_title)
    "current_datetime" -> stringResource(R.string.tool_current_datetime_title)
    "device_location" -> stringResource(R.string.tool_device_location_title)
    "add_schedule" -> stringResource(R.string.tool_add_schedule_title)
    "set_alarm" -> stringResource(R.string.tool_set_alarm_title)
    "ask_user_question" -> stringResource(R.string.tool_ask_user_question_title)
    ChatTaskAction.CREATE.toolName -> stringResource(R.string.tool_create_scheduled_task_title)
    ChatTaskAction.LIST.toolName -> stringResource(R.string.tool_list_scheduled_tasks_title)
    ChatTaskAction.UPDATE.toolName -> stringResource(R.string.tool_update_scheduled_task_title)
    else -> definition.name.replace('_', ' ').ifBlank { stringResource(R.string.tool_generic_title) }
}

@Composable
private fun ToolCatalogEntry.settingsIcon(): ImageVector = when (settings.iconKey) {
    "search" -> ImageVector.vectorResource(R.drawable.ic_settings_search)
    "language" -> ImageVector.vectorResource(R.drawable.ic_settings_language)
    "schedule" -> ImageVector.vectorResource(R.drawable.ic_settings_clock)
    "location" -> ImageVector.vectorResource(R.drawable.ic_settings_location)
    "event" -> ImageVector.vectorResource(R.drawable.ic_settings_event)
    "alarm" -> ImageVector.vectorResource(R.drawable.ic_settings_alarm)
    "help" -> ImageVector.vectorResource(R.drawable.ic_settings_help)
    else -> ImageVector.vectorResource(R.drawable.ic_settings_skills)
}

private val SETTINGS_ROW_MIN_HEIGHT = 48.dp

@Composable
internal fun SettingsSectionHeading(
    title: String,
    modifier: Modifier = Modifier,
    helpText: String? = null,
    topPadding: Dp = 28.dp,
    bottomPadding: Dp = 16.dp,
    horizontalPadding: Dp = 16.dp
) {
    val materialColors = settingsMaterialColors()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(
                start = horizontalPadding,
                top = topPadding,
                end = horizontalPadding,
                bottom = bottomPadding
            )
            .semantics { heading() },
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            modifier = Modifier.weight(1f, fill = false),
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = materialColors.secondaryLabel
        )
        if (helpText != null) {
            SettingsHelpTooltipIcon(helpText = helpText)
        }
    }
}

/**
 * A titled run of settings cards. Each row inside gets its own card instead of the group sharing one
 * card with hairline dividers, which is what keeps the list from reading as a dense iOS table.
 */
@Composable
internal fun SettingsSection(
    title: String,
    helpText: String? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    SettingsSectionHeading(title = title, helpText = helpText)
    Column(
        verticalArrangement = Arrangement.spacedBy(4.dp),
        content = content
    )
}

@Composable
internal fun SettingsRow(
    title: String,
    onClick: () -> Unit,
    leadingIcon: ImageVector? = null,
    leadingIconTint: Color? = null,
    toggleValue: Boolean? = null,
    enabled: Boolean = true,
    destructive: Boolean = false,
    titleTrailingContent: (@Composable () -> Unit)? = null,
    trailingContent: (@Composable () -> Unit)? = null
) {
    val materialColors = settingsMaterialColors()
    val interactionModifier = if (toggleValue == null) {
        Modifier.clickable(enabled = enabled, onClick = onClick)
    } else {
        Modifier.toggleable(
            value = toggleValue,
            enabled = enabled,
            role = Role.Switch,
            onValueChange = { onClick() }
        )
    }
    SettingsMaterialGroup {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .then(interactionModifier)
                .defaultMinSize(minHeight = SETTINGS_ROW_MIN_HEIGHT)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (leadingIcon != null) {
                Box(
                    modifier = Modifier.size(28.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = leadingIcon,
                        contentDescription = null,
                        modifier = Modifier.size(22.dp),
                        tint = leadingIconTint ?: materialColors.secondaryLabel
                    )
                }
                Spacer(modifier = Modifier.size(14.dp))
            }
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    modifier = Modifier.weight(1f, fill = false),
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = when {
                        !enabled -> materialColors.secondaryLabel
                        destructive -> MaterialTheme.colorScheme.error
                        else -> materialColors.primaryLabel
                    }
                )
                if (titleTrailingContent != null) {
                    Spacer(modifier = Modifier.size(6.dp))
                    titleTrailingContent()
                }
            }
            if (trailingContent != null) {
                Spacer(modifier = Modifier.size(8.dp))
                // The whole card is the touch target, so a switch does not need its own 48dp minimum;
                // without this, rows with a switch stand taller than every other card.
                CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 0.dp) {
                    trailingContent()
                }
            }
        }
    }
}

@Composable
internal fun AdvancedSettingsRow(title: String, expanded: Boolean, onClick: () -> Unit) {
    SettingsRow(
        title = title,
        onClick = onClick,
        trailingContent = {
            Text(
                text = stringResource(if (expanded) R.string.collapse else R.string.expand),
                style = MaterialTheme.typography.labelMedium,
                color = settingsMaterialColors().secondaryLabel
            )
        }
    )
}

@Composable
private fun ToolCallingModeItem(
    mode: ToolCallingMode,
    selectedMode: ToolCallingMode,
    title: String,
    onSelected: (ToolCallingMode) -> Unit
) {
    SettingsRow(
        title = title,
        onClick = { onSelected(mode) },
        trailingContent = {
            SettingsSelectionCheckmark(selected = selectedMode == mode)
        }
    )
}

@Composable
private fun ToolEnabledItem(
    toolName: String,
    title: String,
    icon: ImageVector,
    enabled: Boolean,
    onEnabledChange: (String, Boolean) -> Unit
) {
    SettingsRow(
        title = title,
        onClick = { onEnabledChange(toolName, !enabled) },
        leadingIcon = icon,
        leadingIconTint = AppleIndigo,
        toggleValue = enabled,
        trailingContent = {
            Switch(
                checked = enabled,
                onCheckedChange = null,
                colors = settingsSwitchColors()
            )
        }
    )
}

@Composable
private fun WebSearchModeItem(
    mode: WebSearchMode,
    selectedMode: WebSearchMode,
    title: String,
    onSelected: (WebSearchMode) -> Unit
) {
    SettingsRow(
        title = title,
        onClick = { onSelected(mode) },
        trailingContent = {
            SettingsSelectionCheckmark(selected = selectedMode == mode)
        }
    )
}

@Composable
private fun WebSearchBackendItem(
    backend: WebSearchBackend,
    selectedBackend: WebSearchBackend,
    title: String,
    onSelected: (WebSearchBackend) -> Unit
) {
    SettingsRow(
        title = title,
        onClick = { onSelected(backend) },
        trailingContent = {
            SettingsSelectionCheckmark(selected = selectedBackend == backend)
        }
    )
}

@Composable
private fun WebSearchBackendInactiveNotice() {
    SettingsMaterialGroup {
        Text(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            text = stringResource(R.string.web_search_backend_inactive_notice),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error
        )
    }
}

@Composable
private fun WebSearchBaseUrlItem(
    baseUrl: String,
    hasError: Boolean,
    onBaseUrlChange: (String) -> Unit
) {
    SettingsMaterialGroup {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            OutlinedTextField(
                value = baseUrl,
                onValueChange = onBaseUrlChange,
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.searxng_base_url)) },
                placeholder = { Text(stringResource(R.string.searxng_base_url_hint)) },
                singleLine = true,
                isError = hasError,
                shape = RoundedCornerShape(10.dp),
                colors = settingsTextFieldColors(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                supportingText = if (hasError) {
                    { Text(stringResource(R.string.searxng_base_url_invalid)) }
                } else {
                    null
                }
            )
        }
    }
}

@Composable
private fun AnySearchApiKeyItem(
    apiKey: String,
    onApiKeyChange: (String) -> Unit
) {
    SettingsMaterialGroup {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            OutlinedTextField(
                value = apiKey,
                onValueChange = onApiKeyChange,
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.anysearch_api_key)) },
                placeholder = { Text(stringResource(R.string.anysearch_api_key_hint)) },
                singleLine = true,
                shape = RoundedCornerShape(10.dp),
                colors = settingsTextFieldColors(),
                visualTransformation = PasswordVisualTransformation()
            )
        }
    }
}

@Composable
internal fun SettingsSelectionCheckmark(selected: Boolean) {
    Box(
        modifier = Modifier.size(24.dp),
        contentAlignment = Alignment.Center
    ) {
        if (selected) {
            Icon(
                imageVector = Icons.Outlined.Check,
                contentDescription = null,
                modifier = Modifier.size(22.dp),
                tint = settingsMaterialColors().primaryLabel
            )
        }
    }
}

@Composable
private fun PlatformItem(
    platform: PlatformV2,
    onItemClick: () -> Unit
) {
    val materialColors = settingsMaterialColors()
    SettingsRow(
        title = platform.name,
        leadingIcon = ImageVector.vectorResource(R.drawable.ic_settings_cloud),
        leadingIconTint = AppleCyan,
        onClick = onItemClick,
        titleTrailingContent = {
            PlatformStatusIcon(enabled = platform.enabled)
        },
        trailingContent = {
            Text(
                text = platform.resolvedApiProtocol.displayName,
                maxLines = 1,
                style = MaterialTheme.typography.bodyMedium,
                color = materialColors.secondaryLabel
            )
        }
    )
}

/** Enabled / disabled as a glyph instead of a second line of text, so every platform row stays one line. */
@Composable
private fun PlatformStatusIcon(enabled: Boolean) {
    val materialColors = settingsMaterialColors()
    Icon(
        imageVector = ImageVector.vectorResource(
            if (enabled) R.drawable.ic_status_enabled else R.drawable.ic_status_disabled
        ),
        contentDescription = stringResource(if (enabled) R.string.enabled else R.string.disabled),
        tint = if (enabled) AppleGreen else materialColors.tertiaryLabel,
        modifier = Modifier.size(16.dp)
    )
}

@Composable
fun MemoryEnabledItem(
    memoryEnabled: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    SettingsRow(
        title = stringResource(R.string.memory_enabled_title),
        onClick = { onCheckedChange(!memoryEnabled) },
        leadingIcon = ImageVector.vectorResource(R.drawable.ic_settings_memory),
        leadingIconTint = ApplePink,
        trailingContent = {
            Switch(
                checked = memoryEnabled,
                onCheckedChange = onCheckedChange,
                colors = settingsSwitchColors()
            )
        }
    )
}

@Composable
fun MemoryMaintenanceNotificationsItem(
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    SettingsRow(
        title = stringResource(R.string.memory_maintenance_notifications_title),
        onClick = { onCheckedChange(!enabled) },
        leadingIcon = ImageVector.vectorResource(R.drawable.ic_settings_notifications),
        leadingIconTint = AppleRed,
        trailingContent = {
            Switch(
                checked = enabled,
                onCheckedChange = onCheckedChange,
                colors = settingsSwitchColors()
            )
        }
    )
}

@Composable
fun DeletePlatformDialog(
    settingViewModel: SettingViewModelV2 = hiltViewModel()
) {
    HigActionDialog(
        title = stringResource(R.string.delete_platform),
        message = stringResource(R.string.delete_platform_confirmation),
        primaryActionLabel = stringResource(R.string.delete),
        primaryActionColor = MaterialTheme.colorScheme.error,
        onPrimaryAction = settingViewModel::confirmDelete,
        onDismissRequest = settingViewModel::closeDeleteDialog,
        secondaryActionLabel = stringResource(R.string.cancel),
        onSecondaryAction = settingViewModel::closeDeleteDialog
    )
}
