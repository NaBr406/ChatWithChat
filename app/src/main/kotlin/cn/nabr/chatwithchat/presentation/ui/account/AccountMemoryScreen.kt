package cn.nabr.chatwithchat.presentation.ui.account

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.nabr.chatwithchat.R
import cn.nabr.chatwithchat.data.cloud.CloudModelRef
import cn.nabr.chatwithchat.data.cloud.onDevice
import cn.nabr.chatwithchat.presentation.common.HigActionDialog
import cn.nabr.chatwithchat.presentation.common.SettingsTopAppBar
import cn.nabr.chatwithchat.presentation.common.settingsButtonColors
import cn.nabr.chatwithchat.presentation.common.settingsCanvasBackground
import cn.nabr.chatwithchat.presentation.common.settingsDropdownMenuItemColors
import cn.nabr.chatwithchat.presentation.common.settingsInteractiveColor
import cn.nabr.chatwithchat.presentation.common.settingsMaterialColors
import cn.nabr.chatwithchat.presentation.common.settingsTextButtonColors
import cn.nabr.chatwithchat.presentation.ui.chat.AccountRecallConfirmation
import cn.nabr.chatwithchat.presentation.ui.chat.MainCloudConversationHost
import cn.nabr.chatwithchat.presentation.ui.chat.MainCloudState
import cn.nabr.chatwithchat.presentation.ui.setting.CloudConsentCheckbox
import cn.nabr.chatwithchat.presentation.ui.setting.accountMemoryStatus

@Composable
internal fun AccountMemoryScreen(onBack: () -> Unit) {
    val session = MainCloudConversationHost.forApplication(LocalContext.current)
    val state by session.state.collectAsStateWithLifecycle()
    val epoch = state.accountEpoch
    val memory = state.nativeMemory
    val recall = state.accountRecall
    val native = "observer" in state.nativeMemoryRoles
    val canClear = state.accountMemoryControls && state.accountRecallAvailable
    val refresh = if (state.accountRecallAvailable) session::refreshAccountRecall else session::refreshCloudModels
    val unknown = state.accountMemoryStatus() == R.string.cloud_unknown

    var pauseConfirm by remember(epoch, memory, recall) { mutableStateOf<AccountRecallConfirmation?>(null) }
    var enableConfirm by remember(epoch, memory, recall) { mutableStateOf<AccountRecallConfirmation?>(null) }
    var clearConfirm by remember(epoch, memory, recall) { mutableStateOf<AccountRecallConfirmation?>(null) }
    var configureNative by remember(epoch, memory) { mutableStateOf(false) }
    var showManageDialog by remember(epoch, memory) { mutableStateOf(false) }
    var lastNote by remember(epoch) { mutableStateOf(state.note) }
    var errorNote by remember(epoch) { mutableStateOf("") }

    LaunchedEffect(state.connected) {
        if (!state.connected) onBack()
    }
    LaunchedEffect(epoch) {
        if (state.connected) refresh()
    }
    LaunchedEffect(state.note, state.busy) {
        if (state.busy) errorNote = ""
        if (state.note != lastNote) errorNote = state.note
        lastNote = state.note
    }

    val colors = settingsMaterialColors()
    val isMemoryActive = when {
        native && memory?.enabled == false -> false
        state.accountRecallAvailable && recall != null -> recall.enabled
        native && memory != null -> memory.enabled && !memory.paused
        else -> false
    }
    val canToggleMemory = when {
        unknown -> false
        native && memory?.enabled == false -> state.cloudModels.any { !it.onDevice }
        state.accountRecallAvailable && recall != null -> true
        else -> false
    }

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .settingsCanvasBackground(),
        containerColor = Color.Transparent,
        contentColor = colors.primaryLabel,
        topBar = {
            SettingsTopAppBar(
                title = stringResource(R.string.cloud_account_memory),
                onNavigationClick = onBack,
                actions = {
                    AccountTopBarRefreshAction(
                        busy = state.busy,
                        onRefresh = refresh
                    )
                }
            )
        }
    ) { padding ->
        when {
            unknown && state.busy -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(24.dp),
                        strokeWidth = 2.5.dp,
                        color = colors.primaryLabel
                    )
                }
            }
            unknown -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .padding(horizontal = 32.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = errorNote.ifBlank { stringResource(R.string.cloud_memory_unknown) },
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.secondaryLabel,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Button(
                        onClick = refresh,
                        enabled = !state.busy,
                        shape = AccountButtonShape,
                        colors = settingsButtonColors(),
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text(stringResource(R.string.retry))
                    }
                }
            }
            else -> {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(padding)
                        .consumeWindowInsets(padding)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp)
                ) {
                    if (errorNote.isNotBlank()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        AccountNoticeBanner(
                            message = errorNote,
                            actionLabel = stringResource(R.string.done),
                            tone = AccountNoticeTone.Error,
                            onClick = { errorNote = "" }
                        )
                    } else if (native && memory?.enabled == false && state.cloudModels.none { !it.onDevice }) {
                        Spacer(modifier = Modifier.height(8.dp))
                        AccountNoticeBanner(
                            message = stringResource(R.string.cloud_models_empty),
                            actionLabel = stringResource(R.string.cloud_refresh),
                            tone = AccountNoticeTone.Warning,
                            onClick = refresh
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    AccountGroupContainer {
                        AccountSwitchRow(
                            title = stringResource(R.string.cloud_account_memory),
                            leadingIcon = Icons.Outlined.Psychology,
                            checked = isMemoryActive,
                            enabled = !state.busy && canToggleMemory,
                            onCheckedChange = { wantEnable ->
                                if (native && memory?.enabled == false) {
                                    if (wantEnable) configureNative = true
                                } else if (state.accountRecallAvailable && recall != null) {
                                    session.accountRecallConfirmation()?.let { confirmation ->
                                        if (confirmation.previous.enabled) {
                                            pauseConfirm = confirmation
                                        } else {
                                            enableConfirm = confirmation
                                        }
                                    }
                                }
                            }
                        )

                        if (state.accountMemoryControls && native && memory?.enabled == true) {
                            AccountGroupDivider(hasLeadingIcon = true)
                            AccountGroupRow(
                                title = stringResource(R.string.account_memory_cross_session),
                                leadingIcon = Icons.Outlined.Forum,
                                statusText = stringResource(
                                    if (memory.sourceRecall) R.string.cloud_on else R.string.cloud_off
                                ),
                                showChevron = false
                            )
                        }

                        if (native) {
                            AccountGroupDivider(hasLeadingIcon = true)
                            val manageStatus = if (memory?.enabled == true) {
                                state.cloudModels.firstOrNull { it.id == memory.observerModelConfigId }?.upstreamModel
                            } else {
                                stringResource(R.string.account_memory_not_configured)
                            }
                            AccountGroupRow(
                                title = stringResource(R.string.account_memory_manage),
                                leadingIcon = Icons.Outlined.Tune,
                                statusText = manageStatus,
                                enabled = !state.busy && (memory?.enabled == true || state.cloudModels.any { !it.onDevice }),
                                onClick = {
                                    if (memory?.enabled == true) {
                                        showManageDialog = true
                                    } else {
                                        configureNative = true
                                    }
                                }
                            )
                        }

                        AccountGroupDivider(hasLeadingIcon = true)
                        AccountGroupRow(
                            title = stringResource(R.string.account_memory_refresh),
                            leadingIcon = Icons.Outlined.Refresh,
                            showChevron = false,
                            enabled = !state.busy,
                            onClick = refresh
                        )
                    }

                    if ((!native || memory?.enabled == true) && (canClear || native)) {
                        Spacer(modifier = Modifier.height(AccountGroupSpacing))
                        AccountDestructiveCard(
                            text = stringResource(R.string.account_memory_clear),
                            enabled = !state.busy,
                            onClick = {
                                if (canClear) {
                                    clearConfirm = session.accountRecallConfirmation()
                                } else {
                                    configureNative = true
                                }
                            }
                        )
                    }

                    Spacer(modifier = Modifier.height(28.dp))
                }
            }
        }
    }

    pauseConfirm?.let { confirmation ->
        HigActionDialog(
            title = stringResource(R.string.account_memory_pause_title),
            message = stringResource(R.string.account_memory_pause_notice),
            primaryActionLabel = stringResource(R.string.account_memory_pause),
            isPrimaryActionEnabled = !state.busy,
            onPrimaryAction = {
                pauseConfirm = null
                session.changeAccountRecall(confirmation)
            },
            secondaryActionLabel = stringResource(R.string.cancel),
            onSecondaryAction = { pauseConfirm = null },
            onDismissRequest = { pauseConfirm = null }
        )
    }

    enableConfirm?.let { confirmation ->
        HigActionDialog(
            title = stringResource(if (memory?.paused == true) R.string.cloud_resume_title else R.string.cloud_enable_title),
            message = stringResource(
                when {
                    memory?.paused == true -> R.string.cloud_resume_notice
                    state.accountMemoryControls -> R.string.cloud_enable_recall_notice
                    else -> R.string.cloud_enable_notice
                }
            ),
            primaryActionLabel = stringResource(if (memory?.paused == true) R.string.cloud_resume else R.string.cloud_enable),
            isPrimaryActionEnabled = !state.busy,
            onPrimaryAction = {
                enableConfirm = null
                session.changeAccountRecall(confirmation)
            },
            secondaryActionLabel = stringResource(R.string.cancel),
            onSecondaryAction = { enableConfirm = null },
            onDismissRequest = { enableConfirm = null }
        )
    }

    clearConfirm?.let { confirmation ->
        HigActionDialog(
            title = stringResource(R.string.cloud_clear_title),
            message = stringResource(R.string.cloud_clear_notice),
            primaryActionLabel = stringResource(R.string.cloud_clear),
            primaryActionColor = MaterialTheme.colorScheme.error,
            isPrimaryActionEnabled = !state.busy,
            onPrimaryAction = {
                clearConfirm = null
                session.changeAccountRecall(confirmation, clear = true)
            },
            secondaryActionLabel = stringResource(R.string.cancel),
            onSecondaryAction = { clearConfirm = null },
            onDismissRequest = { clearConfirm = null }
        )
    }

    if (showManageDialog && memory?.enabled == true) {
        HigActionDialog(
            title = stringResource(R.string.account_memory_model_info_title),
            message = if (state.accountMemoryControls) {
                stringResource(if (memory.sourceRecall) R.string.cloud_allow_quotes else R.string.cloud_preferences_only)
            } else {
                null
            },
            primaryActionLabel = stringResource(R.string.done),
            onPrimaryAction = { showManageDialog = false },
            onDismissRequest = { showManageDialog = false },
            maxWidth = 360.dp
        ) {
            Spacer(modifier = Modifier.height(12.dp))
            MemoryModelInfoRow(
                label = stringResource(R.string.cloud_memory_extract),
                value = state.resolveModelName(memory.observerModelConfigId)
            )
            if ("reflector" in state.nativeMemoryRoles) {
                Spacer(modifier = Modifier.height(8.dp))
                MemoryModelInfoRow(
                    label = stringResource(R.string.cloud_memory_organize),
                    value = state.resolveModelName(memory.reflectorModelConfigId)
                )
            }
        }
    }

    if (configureNative && memory != null) {
        var sourceRecall by remember(epoch, memory) { mutableStateOf(false) }
        var observer by remember(epoch, memory) { mutableStateOf<CloudModelRef?>(null) }
        var reflector by remember(epoch, memory) { mutableStateOf<CloudModelRef?>(null) }
        val remoteModels = remember(state.cloudModels) { state.cloudModels.filterNot { it.onDevice } }

        HigActionDialog(
            title = stringResource(if (memory.enabled) R.string.cloud_clear_title else R.string.cloud_enable_title),
            message = if (memory.enabled) {
                stringResource(R.string.cloud_clear_notice)
            } else {
                stringResource(R.string.cloud_setup_notice, state.origin)
            },
            primaryActionLabel = stringResource(if (memory.enabled) R.string.cloud_clear else R.string.cloud_enable),
            primaryActionColor = if (memory.enabled) MaterialTheme.colorScheme.error else settingsInteractiveColor(),
            isPrimaryActionEnabled = !state.busy && (memory.enabled || observer != null),
            onPrimaryAction = {
                configureNative = false
                session.setNativeMemory(epoch, memory, observer, reflector, sourceRecall)
            },
            secondaryActionLabel = stringResource(R.string.cancel),
            onSecondaryAction = { configureNative = false },
            onDismissRequest = { configureNative = false },
            maxWidth = 400.dp
        ) {
            if (!memory.enabled) {
                Spacer(modifier = Modifier.height(8.dp))
                if (state.accountMemoryControls) {
                    CloudConsentCheckbox(
                        checked = sourceRecall,
                        label = stringResource(R.string.cloud_quote_permission),
                        onChange = { sourceRecall = it }
                    )
                    Text(
                        text = stringResource(R.string.cloud_quote_scope),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.secondaryLabel
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                }
                MemoryModelDropdown(
                    label = stringResource(R.string.cloud_memory_extract),
                    selected = observer,
                    models = remoteModels,
                    optional = false,
                    onSelect = { observer = it }
                )
                observer?.let {
                    Text(
                        text = it.baseUrl,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.secondaryLabel,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if ("reflector" in state.nativeMemoryRoles) {
                    MemoryModelDropdown(
                        label = stringResource(R.string.cloud_memory_organize),
                        selected = reflector,
                        models = remoteModels,
                        optional = true,
                        onSelect = { reflector = it }
                    )
                    reflector?.let {
                        Text(
                            text = it.baseUrl,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.secondaryLabel,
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
private fun MainCloudState.resolveModelName(id: String?): String {
    if (id == null) return stringResource(R.string.not_set)
    return cloudModels.firstOrNull { it.id == id }?.upstreamModel ?: stringResource(R.string.cloud_unknown)
}

@Composable
private fun MemoryModelInfoRow(
    label: String,
    value: String
) {
    val colors = settingsMaterialColors()
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            modifier = Modifier.weight(1f),
            fontSize = 14.sp,
            color = colors.secondaryLabel
        )
        Text(
            text = value,
            modifier = Modifier.widthIn(max = 168.dp),
            fontSize = 14.sp,
            color = colors.primaryLabel,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun MemoryModelDropdown(
    label: String,
    selected: CloudModelRef?,
    models: List<CloudModelRef>,
    optional: Boolean,
    onSelect: (CloudModelRef?) -> Unit
) {
    val colors = settingsMaterialColors()
    var open by remember { mutableStateOf(false) }
    Box(modifier = Modifier.fillMaxWidth()) {
        TextButton(
            onClick = { open = true },
            colors = settingsTextButtonColors()
        ) {
            val value = selected?.upstreamModel ?: stringResource(if (optional) R.string.not_set else R.string.cloud_choose)
            Text(
                text = stringResource(R.string.cloud_role_value, label, value),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        DropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
            modifier = Modifier.heightIn(max = 260.dp),
            shape = RoundedCornerShape(16.dp),
            containerColor = colors.grouped,
            tonalElevation = 0.dp,
            shadowElevation = 8.dp,
            border = BorderStroke(0.5.dp, colors.separatorStrong)
        ) {
            if (optional) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.not_set)) },
                    colors = settingsDropdownMenuItemColors(),
                    onClick = {
                        open = false
                        onSelect(null)
                    }
                )
            }
            models.forEach { model ->
                DropdownMenuItem(
                    text = {
                        Text(
                            text = "${model.upstreamModel} · ${model.label}",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    colors = settingsDropdownMenuItemColors(),
                    onClick = {
                        open = false
                        onSelect(model)
                    }
                )
            }
        }
    }
}
