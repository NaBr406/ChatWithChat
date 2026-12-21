package cn.nabr.chatwithchat.presentation.ui.setting

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import cn.nabr.chatwithchat.R
import cn.nabr.chatwithchat.data.cloud.AccountConnections
import cn.nabr.chatwithchat.data.cloud.ConnectionState
import cn.nabr.chatwithchat.data.mcp.MCP_TOOL_LIST_TRUNCATED
import cn.nabr.chatwithchat.data.mcp.MCP_TOOL_NAME_COLLISION
import cn.nabr.chatwithchat.data.mcp.McpServerCatalogEntry
import cn.nabr.chatwithchat.data.mcp.McpToolAnnotations
import cn.nabr.chatwithchat.data.mcp.McpToolDescriptor
import cn.nabr.chatwithchat.presentation.common.AppleRed
import cn.nabr.chatwithchat.presentation.common.HigActionDialog
import cn.nabr.chatwithchat.presentation.common.OverflowMenuButton
import cn.nabr.chatwithchat.presentation.common.OverflowMenuDivider
import cn.nabr.chatwithchat.presentation.common.OverflowMenuItem
import cn.nabr.chatwithchat.presentation.common.SettingsMaterialGroup
import cn.nabr.chatwithchat.presentation.common.SettingsTopAppBar
import cn.nabr.chatwithchat.presentation.common.settingsCanvasBackground
import cn.nabr.chatwithchat.presentation.common.settingsMaterialColors
import cn.nabr.chatwithchat.presentation.common.settingsSwitchColors
import cn.nabr.chatwithchat.presentation.common.settingsTextButtonColors
import cn.nabr.chatwithchat.presentation.ui.chat.MainCloudConversationHost

/**
 * MCP server management: one card per server, expanding to its tools.
 *
 * Server annotations remain labelled as claims. Rejected tools remain visible with the reason they
 * cannot be loaded.
 */
@Composable
fun McpServersScreen(
    viewModel: McpServersViewModel = hiltViewModel(),
    onNavigationClick: () -> Unit,
    onAddServerClick: (hosted: Boolean) -> Unit = {}
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var pendingDeleteServer by remember { mutableStateOf<McpServerCatalogEntry?>(null) }
    val connections = MainCloudConversationHost.forApplication(LocalContext.current).connections
    val cloudState = connections?.state?.collectAsStateWithLifecycle()?.value

    val messageText = message?.let { current -> mcpMessageText(current) }
    LaunchedEffect(messageText) {
        messageText?.let { text ->
            snackbarHostState.showSnackbar(text)
            viewModel.consumeMessage()
        }
    }

    val hasHostedMcp = connections != null && cloudState?.available == true

    McpServersContent(
        state = state,
        snackbarHostState = snackbarHostState,
        onNavigationClick = onNavigationClick,
        onAddClick = { onAddServerClick(false) },
        onToggleExpanded = viewModel::toggleExpanded,
        onServerEnabledChange = viewModel::setServerEnabled,
        onRefreshClick = viewModel::refresh,
        onDeleteClick = { entry -> pendingDeleteServer = entry },
        onToolEnabledChange = viewModel::setToolEnabled,
        hosted = if (hasHostedMcp) {
            {
                HostedMcpServers(
                    connections = connections,
                    state = cloudState,
                    local = state,
                    toggle = viewModel::setToolEnabled
                )
            }
        } else {
            null
        },
        onAllowLowRiskOperationsChange = viewModel::setAllowLowRiskOperations,
        topBarActions = {
            if (hasHostedMcp) {
                OverflowMenuButton(stringResource(R.string.options)) { dismiss ->
                    OverflowMenuItem(
                        label = R.string.mcp_cloud_add,
                        icon = Icons.Outlined.CloudUpload,
                        enabled = !cloudState.busy
                    ) {
                        dismiss()
                        onAddServerClick(true)
                    }
                    OverflowMenuDivider()
                    OverflowMenuItem(
                        label = if (cloudState.mayImport) R.string.mcp_host_import else R.string.mcp_cloud_reload,
                        icon = Icons.Outlined.Refresh,
                        enabled = !cloudState.busy
                    ) {
                        dismiss()
                        connections.discover()
                    }
                }
            }
        }
    )

    pendingDeleteServer?.let { entry ->
        HigActionDialog(
            title = stringResource(R.string.mcp_delete_confirm_title),
            message = stringResource(R.string.mcp_delete_confirmation, entry.server.displayName),
            primaryActionLabel = stringResource(R.string.delete),
            onPrimaryAction = {
                viewModel.deleteServer(entry.server.serverId)
                pendingDeleteServer = null
            },
            onDismissRequest = { pendingDeleteServer = null },
            secondaryActionLabel = stringResource(R.string.cancel),
            onSecondaryAction = { pendingDeleteServer = null },
            primaryActionColor = MaterialTheme.colorScheme.error
        )
    }
}

/** Stateless body, split out so the list, status lines, and rejection reasons can be tested directly. */
@Composable
internal fun McpServersContent(
    state: McpServersUiState,
    snackbarHostState: SnackbarHostState,
    onNavigationClick: () -> Unit,
    onAddClick: () -> Unit,
    onToggleExpanded: (String) -> Unit,
    onServerEnabledChange: (String, Boolean) -> Unit,
    onRefreshClick: (String) -> Unit,
    onDeleteClick: (McpServerCatalogEntry) -> Unit,
    onToolEnabledChange: (String, Boolean) -> Unit,
    hosted: (@Composable () -> Unit)? = null,
    onAllowLowRiskOperationsChange: (Boolean) -> Unit = {},
    topBarActions: @Composable RowScope.() -> Unit = {}
) {
    val backdrop = rememberLayerBackdrop()
    val materialColors = settingsMaterialColors()

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            SettingsTopAppBar(
                title = stringResource(R.string.mcp_servers),
                onNavigationClick = onNavigationClick,
                actions = topBarActions
            )
        },
        floatingActionButton = {
            if (!state.isAddingServer) {
                SettingsGlassFab(
                    backdrop = backdrop,
                    label = stringResource(R.string.mcp_add_server),
                    icon = {
                        Icon(
                            imageVector = ImageVector.vectorResource(R.drawable.ic_settings_add),
                            contentDescription = null
                        )
                    },
                    onClick = onAddClick
                )
            }
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        containerColor = Color.Transparent
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .layerBackdrop(backdrop)
                .settingsCanvasBackground()
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .consumeWindowInsets(innerPadding),
                contentPadding = PaddingValues(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 88.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (hosted != null) {
                    item(key = "hosted-mcp") { hosted() }
                }
                item(key = "low-risk-approval") {
                    McpLowRiskPreference(state.allowLowRiskOperations, onAllowLowRiskOperationsChange)
                }
                when {
                    state.isLoading -> {
                        item(key = "loading") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 48.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(24.dp),
                                    strokeWidth = 2.dp,
                                    color = materialColors.primaryLabel
                                )
                            }
                        }
                    }

                    state.catalog.isEmpty() -> {
                        item(key = "empty") {
                            McpEmptyState(showHelp = hosted == null)
                        }
                    }

                    else -> {
                        items(state.catalog, key = { entry -> entry.server.serverId }) { entry ->
                            McpServerCard(
                                entry = entry,
                                isExpanded = entry.server.serverId in state.expandedServerIds,
                                isBusy = entry.server.serverId in state.busyServerIds,
                                isToolEnabled = state::isToolEnabled,
                                onToggleExpanded = { onToggleExpanded(entry.server.serverId) },
                                onEnabledChange = { enabled ->
                                    onServerEnabledChange(entry.server.serverId, enabled)
                                },
                                onRefreshClick = { onRefreshClick(entry.server.serverId) },
                                onDeleteClick = { onDeleteClick(entry) },
                                onToolEnabledChange = onToolEnabledChange
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun McpLowRiskPreference(enabled: Boolean, onChange: (Boolean) -> Unit) {
    SettingsRow(
        title = stringResource(R.string.mcp_allow_low_risk),
        onClick = { onChange(!enabled) },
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
private fun McpEmptyState(showHelp: Boolean) {
    val materialColors = settingsMaterialColors()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = ImageVector.vectorResource(R.drawable.ic_settings_mcp),
            contentDescription = null,
            modifier = Modifier.size(32.dp),
            tint = materialColors.secondaryLabel
        )
        Text(
            text = stringResource(R.string.mcp_empty_title),
            style = MaterialTheme.typography.titleMedium,
            color = materialColors.primaryLabel,
            textAlign = TextAlign.Center
        )
        if (showHelp) {
            Text(
                text = stringResource(R.string.mcp_empty_description),
                style = MaterialTheme.typography.bodyMedium,
                color = materialColors.secondaryLabel,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun McpServerCard(
    entry: McpServerCatalogEntry,
    isExpanded: Boolean,
    isBusy: Boolean,
    isToolEnabled: (McpToolDescriptor) -> Boolean,
    onToggleExpanded: () -> Unit,
    onEnabledChange: (Boolean) -> Unit,
    onRefreshClick: () -> Unit,
    onDeleteClick: () -> Unit,
    onToolEnabledChange: (String, Boolean) -> Unit
) {
    val materialColors = settingsMaterialColors()
    val server = entry.server
    SettingsMaterialGroup {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggleExpanded)
                    .padding(start = 16.dp, top = 12.dp, end = 12.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = server.displayName,
                        style = MaterialTheme.typography.bodyLarge,
                        color = materialColors.primaryLabel,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = server.url,
                        style = MaterialTheme.typography.bodySmall,
                        color = materialColors.secondaryLabel,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = entry.statusLine(),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (server.lastSyncError == null) {
                            materialColors.secondaryLabel
                        } else {
                            MaterialTheme.colorScheme.error
                        },
                        maxLines = 2
                    )
                }
                if (isBusy) {
                    Box(
                        modifier = Modifier.size(48.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = materialColors.primaryLabel
                        )
                    }
                } else {
                    IconButton(onClick = onRefreshClick) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = stringResource(R.string.mcp_refresh_tools),
                            tint = materialColors.secondaryLabel
                        )
                    }
                }
                Switch(
                    checked = server.enabled,
                    onCheckedChange = onEnabledChange,
                    colors = settingsSwitchColors()
                )
            }

            if (isExpanded) {
                HorizontalDivider(color = materialColors.separator)
                entry.usableTools.forEach { tool ->
                    McpToolRow(
                        tool = tool,
                        isEnabled = isToolEnabled(tool),
                        isServerEnabled = server.enabled,
                        onEnabledChange = { enabled -> onToolEnabledChange(tool.namespacedName, enabled) }
                    )
                }
                if (entry.usableTools.isEmpty()) {
                    Text(
                        modifier = Modifier.padding(16.dp),
                        text = stringResource(R.string.mcp_no_tools),
                        style = MaterialTheme.typography.bodySmall,
                        color = materialColors.secondaryLabel
                    )
                }
                entry.rejectedTools.takeIf { rejected -> rejected.isNotEmpty() }?.let { rejected ->
                    HorizontalDivider(color = materialColors.separator)
                    Text(
                        modifier = Modifier.padding(start = 16.dp, top = 12.dp, end = 16.dp),
                        text = stringResource(R.string.mcp_incompatible_tools, rejected.size),
                        style = MaterialTheme.typography.bodySmall,
                        color = materialColors.secondaryLabel
                    )
                    rejected.forEach { tool ->
                        Text(
                            modifier = Modifier.padding(start = 16.dp, top = 4.dp, end = 16.dp, bottom = 4.dp),
                            text = "${tool.toolName} — ${rejectionText(tool.rejectionCode)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = materialColors.secondaryLabel
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                }
                HorizontalDivider(color = materialColors.separator)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .clickable(onClick = onDeleteClick)
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Delete,
                        contentDescription = null,
                        tint = AppleRed
                    )
                    Text(
                        text = stringResource(R.string.mcp_delete_server),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        }
    }
}

@Composable
private fun McpToolRow(
    tool: McpToolDescriptor,
    isEnabled: Boolean,
    isServerEnabled: Boolean,
    onEnabledChange: (Boolean) -> Unit
) {
    val materialColors = settingsMaterialColors()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .toggleable(
                value = isEnabled,
                enabled = isServerEnabled,
                role = Role.Switch,
                onValueChange = onEnabledChange
            )
            .padding(start = 16.dp, top = 10.dp, end = 16.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = tool.annotations.title?.takeIf { title -> title.isNotBlank() } ?: tool.toolName,
                style = MaterialTheme.typography.bodyMedium,
                color = if (isServerEnabled) materialColors.primaryLabel else materialColors.secondaryLabel,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = tool.description.ifBlank { tool.toolName },
                style = MaterialTheme.typography.bodySmall,
                color = materialColors.secondaryLabel,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            tool.annotations.claimSummary()?.let { claim ->
                Text(
                    text = stringResource(R.string.mcp_server_claims, claim),
                    style = MaterialTheme.typography.bodySmall,
                    color = materialColors.secondaryLabel,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 0.dp) {
            Switch(
                checked = isEnabled,
                enabled = isServerEnabled,
                onCheckedChange = null,
                colors = settingsSwitchColors()
            )
        }
    }
}

@Composable
private fun McpServerCatalogEntry.statusLine(): String {
    val error = server.lastSyncError
    return when {
        error == MCP_TOOL_LIST_TRUNCATED ->
            stringResource(R.string.mcp_status_truncated, usableTools.size)
        error != null -> stringResource(R.string.mcp_status_error, rejectionText(error))
        server.lastSyncedAt == null -> stringResource(R.string.mcp_status_never_synced)
        else -> stringResource(R.string.mcp_status_synced, usableTools.size, rejectedTools.size)
    }
}

/** Server-declared hints, worded so they read as claims rather than as guarantees. */
@Composable
private fun McpToolAnnotations.claimSummary(): String? = listOfNotNull(
    stringResource(R.string.mcp_claim_read_only).takeIf { readOnlyHint == true },
    stringResource(R.string.mcp_claim_destructive).takeIf { destructiveHint == true },
    stringResource(R.string.mcp_claim_open_world).takeIf { openWorldHint == true }
).takeIf { claims -> claims.isNotEmpty() }?.joinToString(separator = " · ")

@Composable
internal fun rejectionText(code: String?): String = when (code) {
    null -> ""
    MCP_TOOL_NAME_COLLISION -> stringResource(R.string.mcp_reason_name_collision)
    MCP_TOOL_LIST_TRUNCATED -> stringResource(R.string.mcp_reason_truncated)
    "schema_unsupported_composition" -> stringResource(R.string.mcp_reason_unsupported_composition)
    "schema_reference_unsupported" -> stringResource(R.string.mcp_reason_schema_reference)
    "schema_unsupported_type" -> stringResource(R.string.mcp_reason_unsupported_type)
    "schema_tuple_items_unsupported" -> stringResource(R.string.mcp_reason_tuple_items)
    "schema_array_items_missing" -> stringResource(R.string.mcp_reason_array_items_missing)
    "schema_non_string_enum" -> stringResource(R.string.mcp_reason_non_string_enum)
    "schema_const_unsupported" -> stringResource(R.string.mcp_reason_const)
    "schema_too_deep", "schema_too_large" -> stringResource(R.string.mcp_reason_schema_too_large)
    "schema_required_property_missing" -> stringResource(R.string.mcp_reason_required_missing)
    "schema_property_name_invalid" -> stringResource(R.string.mcp_reason_property_name)
    "mcp_invalid_url", "mcp_invalid_url_scheme" -> stringResource(R.string.mcp_reason_invalid_url)
    "mcp_url_credentials_rejected" -> stringResource(R.string.mcp_reason_url_credentials)
    "mcp_private_address_rejected" -> stringResource(R.string.mcp_reason_private_address)
    "mcp_connect_failed" -> stringResource(R.string.mcp_reason_connect_failed)
    else -> stringResource(R.string.mcp_reason_request_failed)
}

@Composable
internal fun mcpMessageText(message: McpUiMessage): String = when (message) {
    is McpUiMessage.ServerAdded -> stringResource(R.string.mcp_message_server_added, message.displayName)
    McpUiMessage.ServerDeleted -> stringResource(R.string.mcp_message_server_deleted)
    is McpUiMessage.Synced -> if (message.truncated) {
        stringResource(R.string.mcp_message_synced_truncated, message.usableToolCount)
    } else {
        stringResource(
            R.string.mcp_message_synced,
            message.usableToolCount,
            message.rejectedToolCount
        )
    }
    is McpUiMessage.Failed -> rejectionText(message.reasonCode)
    is McpUiMessage.UrlRejected -> rejectionText(message.rejection.code)
    is McpUiMessage.ProbeSucceeded -> if (message.advertisesTools) {
        stringResource(R.string.mcp_message_probe_ok, message.serverName)
    } else {
        stringResource(R.string.mcp_message_probe_no_tools, message.serverName)
    }
}

@Composable
private fun HostedMcpServers(
    connections: AccountConnections,
    state: ConnectionState,
    local: McpServersUiState,
    toggle: (String, Boolean) -> Unit
) {
    var expanded by remember { mutableStateOf<String?>(null) }
    var deleting by remember(state.catalog) { mutableStateOf<McpServerCatalogEntry?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SettingsSectionHeading(
            title = stringResource(R.string.mcp_hosted),
            topPadding = 12.dp,
            bottomPadding = 4.dp
        )
        if (state.failed) {
            SettingsMaterialGroup {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, top = 8.dp, end = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        modifier = Modifier.weight(1f),
                        text = stringResource(R.string.mcp_host_error),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                    TextButton(
                        onClick = connections::discover,
                        enabled = !state.busy,
                        colors = settingsTextButtonColors()
                    ) {
                        Text(stringResource(R.string.retry))
                    }
                }
            }
        }
        state.catalog.forEach { entry ->
            val id = entry.server.serverId
            McpServerCard(
                entry = entry,
                isExpanded = expanded == id,
                isBusy = state.busy,
                isToolEnabled = local::isToolEnabled,
                onToggleExpanded = { expanded = if (expanded == id) null else id },
                onEnabledChange = { connections.update(id, if (it) "enable" else "disable") },
                onRefreshClick = { if (entry.server.enabled) connections.update(id, "refresh") else connections.discover() },
                onDeleteClick = { deleting = entry },
                onToolEnabledChange = toggle
            )
        }
        SettingsSectionHeading(
            title = stringResource(R.string.mcp_on_device),
            topPadding = 20.dp,
            bottomPadding = 4.dp
        )
    }
    deleting?.let { entry ->
        HigActionDialog(
            title = stringResource(R.string.mcp_delete_confirm_title),
            message = stringResource(R.string.mcp_host_delete, entry.server.displayName),
            primaryActionLabel = stringResource(R.string.delete),
            onPrimaryAction = {
                deleting = null
                connections.update(entry.server.serverId, "delete")
            },
            onDismissRequest = { deleting = null },
            secondaryActionLabel = stringResource(R.string.cancel),
            onSecondaryAction = { deleting = null },
            primaryActionColor = MaterialTheme.colorScheme.error
        )
    }
}
