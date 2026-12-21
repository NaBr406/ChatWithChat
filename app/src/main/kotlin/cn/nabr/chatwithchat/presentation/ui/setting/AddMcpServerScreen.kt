package cn.nabr.chatwithchat.presentation.ui.setting

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.nabr.chatwithchat.R
import cn.nabr.chatwithchat.data.mcp.McpTransport
import cn.nabr.chatwithchat.presentation.common.SecretVisibilityToggle
import cn.nabr.chatwithchat.presentation.common.SettingsFieldTitle
import cn.nabr.chatwithchat.presentation.common.SettingsHelpTooltipIcon
import cn.nabr.chatwithchat.presentation.common.SettingsMaterialGroup
import cn.nabr.chatwithchat.presentation.common.SettingsTopAppBar
import cn.nabr.chatwithchat.presentation.common.settingsButtonColors
import cn.nabr.chatwithchat.presentation.common.settingsCanvasBackground
import cn.nabr.chatwithchat.presentation.common.settingsMaterialColors
import cn.nabr.chatwithchat.presentation.common.settingsSwitchColors
import cn.nabr.chatwithchat.presentation.common.settingsTextButtonColors
import cn.nabr.chatwithchat.presentation.common.settingsTextFieldColors
import cn.nabr.chatwithchat.presentation.ui.chat.MainCloudConversationHost
import java.util.UUID

private val FormFieldShape = RoundedCornerShape(10.dp)

@Composable
fun AddMcpServerScreen(
    hosted: Boolean,
    viewModel: McpServersViewModel,
    onNavigationClick: () -> Unit
) {
    val localState by viewModel.uiState.collectAsStateWithLifecycle()
    val draftProbe by viewModel.draftProbe.collectAsStateWithLifecycle()
    val connections = MainCloudConversationHost.forApplication(LocalContext.current).connections
    val cloudState = connections?.state?.collectAsStateWithLifecycle()?.value
    val cloudSourceId = remember(cloudState?.generation) { UUID.randomUUID().toString() }

    var displayName by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var token by remember { mutableStateOf("") }
    var tokenVisible by remember { mutableStateOf(false) }
    var transport by remember { mutableStateOf(McpTransport.STREAMABLE_HTTP) }
    var allowPrivateNetwork by remember { mutableStateOf(false) }
    var showAdvanced by remember { mutableStateOf(false) }

    val isBusy = if (hosted) cloudState?.busy == true else localState.isAddingServer
    val canSave = if (hosted) {
        connections != null &&
            cloudState?.available == true &&
            displayName.isNotBlank() &&
            url.isNotBlank() &&
            !isBusy
    } else {
        url.isNotBlank() && !isBusy
    }
    val materialColors = settingsMaterialColors()

    DisposableEffect(Unit) {
        onDispose { viewModel.clearDraftProbe() }
    }

    val statusMessage = if (hosted) {
        if (cloudState?.failed == true) stringResource(R.string.mcp_host_error) else null
    } else {
        draftProbe?.let { probe -> mcpMessageText(probe) }
    }
    val statusIsError = if (hosted) {
        cloudState?.failed == true
    } else {
        draftProbe is McpUiMessage.Failed || draftProbe is McpUiMessage.UrlRejected
    }

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .settingsCanvasBackground(),
        topBar = {
            SettingsTopAppBar(
                title = stringResource(if (hosted) R.string.mcp_cloud_add else R.string.mcp_add_server),
                onNavigationClick = onNavigationClick,
                navigationEnabled = !isBusy
            )
        },
        containerColor = Color.Transparent
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
                .imePadding()
                .padding(horizontal = 16.dp)
        ) {
            Spacer(modifier = Modifier.height(12.dp))

            SettingsMaterialGroup {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Column {
                        SettingsFieldTitle(title = stringResource(R.string.mcp_field_name))
                        OutlinedTextField(
                            modifier = Modifier.fillMaxWidth(),
                            value = displayName,
                            onValueChange = { displayName = it },
                            enabled = !isBusy,
                            singleLine = true,
                            shape = FormFieldShape,
                            colors = settingsTextFieldColors()
                        )
                    }

                    Column {
                        SettingsFieldTitle(
                            title = stringResource(R.string.mcp_field_url),
                            helpText = stringResource(
                                if (hosted) R.string.mcp_cloud_add_info else R.string.mcp_add_server_description
                            )
                        )
                        OutlinedTextField(
                            modifier = Modifier.fillMaxWidth(),
                            value = url,
                            onValueChange = { value ->
                                url = value
                                if (!hosted) viewModel.clearDraftProbe()
                            },
                            placeholder = { Text(stringResource(R.string.mcp_url_placeholder)) },
                            enabled = !isBusy,
                            singleLine = true,
                            shape = FormFieldShape,
                            colors = settingsTextFieldColors(),
                            keyboardOptions = KeyboardOptions(
                                autoCorrectEnabled = false,
                                keyboardType = KeyboardType.Uri
                            )
                        )
                    }

                    Column {
                        SettingsFieldTitle(title = stringResource(R.string.mcp_field_token))
                        OutlinedTextField(
                            modifier = Modifier.fillMaxWidth(),
                            value = token,
                            onValueChange = { value ->
                                token = value
                                if (!hosted) viewModel.clearDraftProbe()
                            },
                            enabled = !isBusy,
                            singleLine = true,
                            shape = FormFieldShape,
                            colors = settingsTextFieldColors(),
                            visualTransformation = if (tokenVisible) {
                                VisualTransformation.None
                            } else {
                                PasswordVisualTransformation()
                            },
                            trailingIcon = {
                                SecretVisibilityToggle(
                                    visible = tokenVisible,
                                    onToggle = { tokenVisible = !tokenVisible }
                                )
                            },
                            keyboardOptions = KeyboardOptions(
                                autoCorrectEnabled = false,
                                keyboardType = KeyboardType.Password
                            )
                        )
                    }
                }
            }

            if (!hosted) {
                Spacer(modifier = Modifier.height(12.dp))
                AdvancedSettingsRow(
                    title = stringResource(R.string.mcp_advanced_settings),
                    expanded = showAdvanced,
                    onClick = { showAdvanced = !showAdvanced }
                )

                if (showAdvanced) {
                    SettingsSectionHeading(
                        title = stringResource(R.string.mcp_field_transport),
                        topPadding = 16.dp,
                        bottomPadding = 8.dp
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        SettingsRow(
                            title = stringResource(R.string.mcp_transport_streamable_http),
                            enabled = !isBusy,
                            onClick = {
                                transport = McpTransport.STREAMABLE_HTTP
                                viewModel.clearDraftProbe()
                            },
                            trailingContent = {
                                SettingsSelectionCheckmark(selected = transport == McpTransport.STREAMABLE_HTTP)
                            }
                        )
                        SettingsRow(
                            title = stringResource(R.string.mcp_transport_sse),
                            enabled = !isBusy,
                            onClick = {
                                transport = McpTransport.SSE
                                viewModel.clearDraftProbe()
                            },
                            trailingContent = {
                                SettingsSelectionCheckmark(selected = transport == McpTransport.SSE)
                            }
                        )
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                    SettingsRow(
                        title = stringResource(R.string.mcp_field_allow_private),
                        enabled = !isBusy,
                        toggleValue = allowPrivateNetwork,
                        onClick = {
                            allowPrivateNetwork = !allowPrivateNetwork
                            viewModel.clearDraftProbe()
                        },
                        titleTrailingContent = {
                            SettingsHelpTooltipIcon(
                                helpText = stringResource(R.string.mcp_field_allow_private_description)
                            )
                        },
                        trailingContent = {
                            Switch(
                                checked = allowPrivateNetwork,
                                enabled = !isBusy,
                                onCheckedChange = null,
                                colors = settingsSwitchColors()
                            )
                        }
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))
                TextButton(
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                    enabled = url.isNotBlank() && !isBusy,
                    colors = settingsTextButtonColors(),
                    onClick = {
                        viewModel.probeDraft(displayName, url, token, transport, allowPrivateNetwork)
                    }
                ) {
                    if (isBusy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = materialColors.primaryLabel
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                    Text(stringResource(R.string.mcp_test_connection))
                }
            }

            statusMessage?.let { text ->
                Spacer(modifier = Modifier.height(8.dp))
                SettingsMaterialGroup {
                    Text(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        text = text,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (statusIsError) {
                            MaterialTheme.colorScheme.error
                        } else {
                            materialColors.secondaryLabel
                        }
                    )
                }
            }

            Spacer(modifier = Modifier.height(24.dp))

            Button(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp),
                enabled = canSave,
                shape = FormFieldShape,
                colors = settingsButtonColors(),
                onClick = {
                    if (hosted) {
                        val generation = cloudState?.generation ?: return@Button
                        connections.addHosted(generation, cloudSourceId, displayName, url, token) {
                            onNavigationClick()
                        }
                    } else {
                        viewModel.addServer(
                            displayName = displayName,
                            url = url,
                            authToken = token,
                            transport = transport,
                            allowPrivateNetwork = allowPrivateNetwork,
                            onSaved = onNavigationClick
                        )
                    }
                }
            ) {
                if (isBusy && hosted) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = materialColors.canvas
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                }
                Text(stringResource(R.string.save))
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}
