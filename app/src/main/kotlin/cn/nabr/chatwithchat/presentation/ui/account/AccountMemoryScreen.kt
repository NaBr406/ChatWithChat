package cn.nabr.chatwithchat.presentation.ui.account

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.nabr.chatwithchat.R
import cn.nabr.chatwithchat.data.cloud.CloudAccountMemoryNote
import cn.nabr.chatwithchat.data.cloud.CloudAccountMemorySource
import cn.nabr.chatwithchat.data.cloud.CloudModelRef
import cn.nabr.chatwithchat.data.cloud.onDevice
import cn.nabr.chatwithchat.presentation.common.HigActionDialog
import cn.nabr.chatwithchat.presentation.common.SettingsTopAppBar
import cn.nabr.chatwithchat.presentation.common.isSettingsDarkTheme
import cn.nabr.chatwithchat.presentation.common.settingsButtonColors
import cn.nabr.chatwithchat.presentation.common.settingsCanvasBackground
import cn.nabr.chatwithchat.presentation.common.settingsDropdownMenuItemColors
import cn.nabr.chatwithchat.presentation.common.settingsInteractiveColor
import cn.nabr.chatwithchat.presentation.common.settingsMaterialColors
import cn.nabr.chatwithchat.presentation.common.settingsRadioButtonColors
import cn.nabr.chatwithchat.presentation.common.settingsTextButtonColors
import cn.nabr.chatwithchat.presentation.common.settingsTextFieldColors
import cn.nabr.chatwithchat.presentation.ui.chat.AccountRecallConfirmation
import cn.nabr.chatwithchat.presentation.ui.chat.MainCloudConversationHost
import cn.nabr.chatwithchat.presentation.ui.chat.MainCloudState
import cn.nabr.chatwithchat.presentation.ui.setting.CloudConsentCheckbox
import cn.nabr.chatwithchat.presentation.ui.setting.accountMemoryStatus
import java.util.Locale

@Composable
internal fun AccountMemoryScreen(onBack: () -> Unit) {
    val session = MainCloudConversationHost.forApplication(LocalContext.current)
    val state by session.state.collectAsStateWithLifecycle()
    val epoch = state.accountEpoch
    val memory = state.nativeMemory
    val recall = state.accountRecall
    val native = "observer" in state.nativeMemoryRoles
    val overviewAvailable = state.accountMemoryOverviewAvailable
    val canClear = state.accountMemoryControls && state.accountRecallAvailable
    val refresh = {
        if (state.accountRecallAvailable) session.refreshAccountRecall() else session.refreshCloudModels()
        if (state.accountMemoryOverviewAvailable) session.loadAccountMemorySummary()
    }
    val unknown = state.accountMemoryStatus() == R.string.cloud_unknown
    val overviewLanguage = remember {
        if (Locale.getDefault().language.equals("en", ignoreCase = true)) "en" else "zh"
    }

    var pauseConfirm by remember(epoch, memory, recall) { mutableStateOf<AccountRecallConfirmation?>(null) }
    var enableConfirm by remember(epoch, memory, recall) { mutableStateOf<AccountRecallConfirmation?>(null) }
    var clearConfirm by remember(epoch, memory, recall) { mutableStateOf<AccountRecallConfirmation?>(null) }
    var clearIncludeNotes by remember(epoch, clearConfirm) { mutableStateOf(false) }
    var configureNative by remember(epoch, memory) { mutableStateOf(false) }
    var showManageDialog by remember(epoch, memory) { mutableStateOf(false) }
    var showAddNoteDialog by remember(epoch) { mutableStateOf(false) }
    var editingNote by remember(epoch) { mutableStateOf<CloudAccountMemoryNote?>(null) }
    var deletingNote by remember(epoch) { mutableStateOf<CloudAccountMemoryNote?>(null) }
    var removingSource by remember(epoch) { mutableStateOf<CloudAccountMemorySource?>(null) }
    var sourcesExpanded by remember(epoch) { mutableStateOf(false) }
    var lastNote by remember(epoch) { mutableStateOf(state.note) }
    var errorNote by remember(epoch) { mutableStateOf("") }

    LaunchedEffect(state.connected) {
        if (!state.connected) onBack()
    }
    LaunchedEffect(epoch, state.accountMemoryOverviewAvailable) {
        if (state.connected) {
            if (state.accountRecallAvailable) session.refreshAccountRecall() else session.refreshCloudModels()
            if (state.accountMemoryOverviewAvailable) session.loadAccountMemorySummary()
        }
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
    val summary = state.memorySummary
    val notes = summary?.notes.orEmpty()
    val sources = summary?.sources.orEmpty()
    val displayError = state.memoryError.ifBlank { errorNote }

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
                        busy = state.busy || state.memorySummaryLoading,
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
                        text = displayError.ifBlank { stringResource(R.string.cloud_memory_unknown) },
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
                    if (displayError.isNotBlank()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        AccountNoticeBanner(
                            message = displayError,
                            actionLabel = stringResource(R.string.done),
                            tone = AccountNoticeTone.Error,
                            onClick = {
                                errorNote = ""
                                session.clearAccountMemoryError()
                            }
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
                            enabled = !state.busy && !state.memorySummaryLoading,
                            onClick = refresh
                        )
                    }

                    if (overviewAvailable) {
                        Spacer(modifier = Modifier.height(AccountGroupSpacing))
                        AccountMemoryOverviewCard(
                            state = state,
                            isMemoryPaused = memory?.enabled == true && memory.paused,
                            onGenerate = { session.generateAccountMemoryOverview(overviewLanguage) }
                        )

                        Spacer(modifier = Modifier.height(AccountGroupSpacing))
                        AccountMemoryNotesCard(
                            notes = notes,
                            busy = state.memoryMutationBusy,
                            onAddClick = { showAddNoteDialog = true },
                            onEditClick = { editingNote = it },
                            onDeleteClick = { deletingNote = it }
                        )

                        Spacer(modifier = Modifier.height(AccountGroupSpacing))
                        AccountMemorySourcesCard(
                            sources = sources,
                            hasLegacyProfile = summary?.hasLegacyProfile == true,
                            expanded = sourcesExpanded,
                            busy = state.memoryMutationBusy,
                            onToggleExpand = { sourcesExpanded = !sourcesExpanded },
                            onRemoveClick = { removingSource = it }
                        )
                    }

                    if ((!native || memory?.enabled == true) && (canClear || native)) {
                        Spacer(modifier = Modifier.height(AccountGroupSpacing))
                        AccountDestructiveCard(
                            text = stringResource(R.string.account_memory_clear),
                            enabled = !state.busy,
                            onClick = {
                                if (canClear) {
                                    clearIncludeNotes = false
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
                val includeNotes = clearIncludeNotes
                clearConfirm = null
                session.changeAccountRecall(confirmation, clear = true, includeNotes = includeNotes)
            },
            secondaryActionLabel = stringResource(R.string.cancel),
            onSecondaryAction = { clearConfirm = null },
            onDismissRequest = { clearConfirm = null }
        ) {
            if (overviewAvailable && notes.isNotEmpty()) {
                Spacer(modifier = Modifier.height(8.dp))
                CloudConsentCheckbox(
                    checked = clearIncludeNotes,
                    label = stringResource(R.string.account_memory_clear_include_notes),
                    onChange = { clearIncludeNotes = it }
                )
            }
        }
    }

    if (showAddNoteDialog) {
        AccountMemoryNoteEditorDialog(
            title = stringResource(R.string.account_memory_note_add_title),
            initialKind = "fact",
            initialContent = "",
            busy = state.memoryMutationBusy,
            onDismiss = { showAddNoteDialog = false },
            onSave = { kind, content ->
                showAddNoteDialog = false
                session.createAccountMemoryNote(kind, content)
            }
        )
    }

    editingNote?.let { target ->
        AccountMemoryNoteEditorDialog(
            title = stringResource(R.string.account_memory_note_edit_title),
            initialKind = target.kind,
            initialContent = target.content,
            busy = state.memoryMutationBusy,
            onDismiss = { editingNote = null },
            onSave = { kind, content ->
                editingNote = null
                session.updateAccountMemoryNote(target, kind, content)
            }
        )
    }

    deletingNote?.let { target ->
        HigActionDialog(
            title = stringResource(R.string.account_memory_note_delete_title),
            message = stringResource(R.string.account_memory_note_delete_notice),
            primaryActionLabel = stringResource(R.string.delete),
            primaryActionColor = MaterialTheme.colorScheme.error,
            isPrimaryActionEnabled = !state.memoryMutationBusy,
            onPrimaryAction = {
                deletingNote = null
                session.deleteAccountMemoryNote(target)
            },
            secondaryActionLabel = stringResource(R.string.cancel),
            onSecondaryAction = { deletingNote = null },
            onDismissRequest = { deletingNote = null }
        )
    }

    removingSource?.let { target ->
        HigActionDialog(
            title = stringResource(R.string.account_memory_source_remove_title),
            message = stringResource(R.string.account_memory_source_remove_notice, target.title),
            primaryActionLabel = stringResource(R.string.account_memory_source_remove),
            primaryActionColor = MaterialTheme.colorScheme.error,
            isPrimaryActionEnabled = !state.memoryMutationBusy,
            onPrimaryAction = {
                removingSource = null
                session.removeAccountMemorySource(target.threadId)
            },
            secondaryActionLabel = stringResource(R.string.cancel),
            onSecondaryAction = { removingSource = null },
            onDismissRequest = { removingSource = null }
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
private fun AccountMemoryOverviewCard(
    state: MainCloudState,
    isMemoryPaused: Boolean,
    onGenerate: () -> Unit
) {
    val colors = settingsMaterialColors()
    val warningTextColor = if (isSettingsDarkTheme()) Color(0xFFFFB340) else Color(0xFF9A5B00)
    val summary = state.memorySummary
    val overview = state.memoryOverview
    val canGenerate = summary?.canGenerateOverview == true
    val stale = state.memoryOverviewStale
    val generating = state.memoryOverviewGenerating
    val actionLabel = when {
        overview == null -> stringResource(R.string.account_memory_overview_generate)
        stale -> stringResource(R.string.account_memory_overview_update)
        else -> stringResource(R.string.account_memory_overview_regenerate)
    }

    AccountGroupContainer {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 52.dp)
                .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Outlined.AutoAwesome,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
                tint = colors.primaryLabel
            )
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = stringResource(R.string.account_memory_overview_title),
                modifier = Modifier.weight(1f),
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
                color = colors.primaryLabel
            )
            if (generating) {
                Box(
                    modifier = Modifier.padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = colors.primaryLabel
                    )
                }
            } else if (canGenerate) {
                TextButton(
                    onClick = onGenerate,
                    enabled = !state.busy && !state.memoryMutationBusy,
                    colors = settingsTextButtonColors()
                ) {
                    Text(text = actionLabel, fontSize = 14.sp)
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, bottom = 16.dp)
        ) {
            if (isMemoryPaused) {
                Text(
                    text = stringResource(R.string.account_memory_overview_paused_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = warningTextColor
                )
                Spacer(modifier = Modifier.height(6.dp))
            }

            when {
                generating -> {
                    Text(
                        text = stringResource(R.string.account_memory_overview_generating),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.secondaryLabel
                    )
                }
                overview != null && (overview.overview.isNotBlank() || overview.sections.isNotEmpty()) -> {
                    if (stale || state.memoryOverviewFromCache) {
                        Text(
                            text = stringResource(
                                if (stale) {
                                    R.string.account_memory_overview_stale
                                } else {
                                    R.string.account_memory_overview_cached
                                }
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (stale) warningTextColor else colors.secondaryLabel
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                    }
                    if (overview.overview.isNotBlank()) {
                        Text(
                            text = overview.overview,
                            style = MaterialTheme.typography.bodyMedium,
                            lineHeight = 22.sp,
                            color = colors.primaryLabel
                        )
                    }
                    overview.sections.forEach { section ->
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = section.title,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.secondaryLabel
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        section.items.forEach { item ->
                            Text(
                                text = "• $item",
                                style = MaterialTheme.typography.bodyMedium,
                                lineHeight = 21.sp,
                                color = colors.primaryLabel,
                                modifier = Modifier.padding(vertical = 2.dp)
                            )
                        }
                    }
                }
                canGenerate -> {
                    Text(
                        text = stringResource(R.string.account_memory_overview_ready_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.secondaryLabel
                    )
                }
                else -> {
                    Text(
                        text = stringResource(R.string.account_memory_overview_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.secondaryLabel
                    )
                }
            }
        }
    }
}

@Composable
private fun AccountMemoryNotesCard(
    notes: List<CloudAccountMemoryNote>,
    busy: Boolean,
    onAddClick: () -> Unit,
    onEditClick: (CloudAccountMemoryNote) -> Unit,
    onDeleteClick: (CloudAccountMemoryNote) -> Unit
) {
    val colors = settingsMaterialColors()
    AccountGroupContainer {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 52.dp)
                .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Outlined.EditNote,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
                tint = colors.primaryLabel
            )
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = stringResource(R.string.account_memory_notes_title),
                modifier = Modifier.weight(1f),
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
                color = colors.primaryLabel
            )
            TextButton(
                onClick = onAddClick,
                enabled = !busy,
                colors = settingsTextButtonColors()
            ) {
                Icon(
                    imageVector = Icons.Outlined.Add,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(text = stringResource(R.string.account_memory_notes_add), fontSize = 14.sp)
            }
        }

        if (notes.isEmpty()) {
            Text(
                text = stringResource(R.string.account_memory_notes_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.secondaryLabel,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp)
            )
        } else {
            notes.forEachIndexed { index, note ->
                if (index > 0) AccountGroupDivider(hasLeadingIcon = false)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = !busy, role = Role.Button) { onEditClick(note) }
                        .defaultMinSize(minHeight = 52.dp)
                        .padding(start = 16.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(
                                if (note.kind == "correction") {
                                    R.string.account_memory_note_kind_correction
                                } else {
                                    R.string.account_memory_note_kind_fact
                                }
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.secondaryLabel
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = note.content,
                            style = MaterialTheme.typography.bodyMedium,
                            lineHeight = 20.sp,
                            color = colors.primaryLabel
                        )
                    }
                    IconButton(
                        onClick = { onDeleteClick(note) },
                        enabled = !busy
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.DeleteOutline,
                            contentDescription = stringResource(R.string.delete),
                            modifier = Modifier.size(20.dp),
                            tint = colors.secondaryLabel
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AccountMemorySourcesCard(
    sources: List<CloudAccountMemorySource>,
    hasLegacyProfile: Boolean,
    expanded: Boolean,
    busy: Boolean,
    onToggleExpand: () -> Unit,
    onRemoveClick: (CloudAccountMemorySource) -> Unit
) {
    val colors = settingsMaterialColors()
    val statusText = if (sources.isEmpty()) {
        stringResource(R.string.account_memory_sources_empty)
    } else {
        stringResource(R.string.account_memory_sources_count, sources.size)
    }

    AccountGroupContainer {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(enabled = sources.isNotEmpty() || hasLegacyProfile, role = Role.Button, onClick = onToggleExpand)
                .defaultMinSize(minHeight = AccountRowMinHeight)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(modifier = Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Outlined.History,
                    contentDescription = null,
                    modifier = Modifier.size(22.dp),
                    tint = colors.primaryLabel
                )
            }
            Spacer(modifier = Modifier.width(14.dp))
            Text(
                text = stringResource(R.string.account_memory_sources_title),
                modifier = Modifier.weight(1f),
                fontSize = 16.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = colors.primaryLabel
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = statusText,
                fontSize = 14.sp,
                color = colors.secondaryLabel,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (sources.isNotEmpty() || hasLegacyProfile) {
                Spacer(modifier = Modifier.width(4.dp))
                Icon(
                    imageVector = if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    tint = colors.tertiaryLabel
                )
            }
        }

        if (expanded && (sources.isNotEmpty() || hasLegacyProfile)) {
            if (hasLegacyProfile) {
                AccountGroupDivider(hasLeadingIcon = false)
                Text(
                    text = stringResource(R.string.account_memory_source_legacy),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.secondaryLabel,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                )
            }
            sources.forEach { source ->
                AccountGroupDivider(hasLeadingIcon = false)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 52.dp)
                        .padding(start = 16.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = source.title,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = colors.primaryLabel
                        )
                        if (source.excerpt.isNotBlank()) {
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = source.excerpt,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                color = colors.secondaryLabel
                            )
                        }
                    }
                    IconButton(
                        onClick = { onRemoveClick(source) },
                        enabled = !busy
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.DeleteOutline,
                            contentDescription = stringResource(R.string.account_memory_source_remove),
                            modifier = Modifier.size(20.dp),
                            tint = colors.secondaryLabel
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AccountMemoryNoteEditorDialog(
    title: String,
    initialKind: String,
    initialContent: String,
    busy: Boolean,
    onDismiss: () -> Unit,
    onSave: (String, String) -> Unit
) {
    val colors = settingsMaterialColors()
    var kind by remember(initialKind) { mutableStateOf(if (initialKind == "correction") "correction" else "fact") }
    var content by remember(initialContent) { mutableStateOf(initialContent) }

    HigActionDialog(
        title = title,
        message = null,
        primaryActionLabel = stringResource(R.string.save),
        isPrimaryActionEnabled = !busy && content.isNotBlank(),
        onPrimaryAction = { onSave(kind, content.trim()) },
        secondaryActionLabel = stringResource(R.string.cancel),
        onSecondaryAction = onDismiss,
        onDismissRequest = onDismiss,
        maxWidth = 400.dp
    ) {
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            MemoryNoteKindOption(
                label = stringResource(R.string.account_memory_note_kind_fact),
                selected = kind == "fact",
                onClick = { kind = "fact" },
                modifier = Modifier.weight(1f)
            )
            MemoryNoteKindOption(
                label = stringResource(R.string.account_memory_note_kind_correction),
                selected = kind == "correction",
                onClick = { kind = "correction" },
                modifier = Modifier.weight(1f)
            )
        }
        Spacer(modifier = Modifier.height(10.dp))
        OutlinedTextField(
            value = content,
            onValueChange = { if (it.length <= 2000) content = it },
            placeholder = {
                Text(
                    text = stringResource(R.string.account_memory_note_placeholder),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.tertiaryLabel
                )
            },
            minLines = 3,
            maxLines = 6,
            shape = RoundedCornerShape(10.dp),
            colors = settingsTextFieldColors(),
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun MemoryNoteKindOption(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = settingsMaterialColors()
    Surface(
        modifier = modifier
            .defaultMinSize(minHeight = 44.dp)
            .clickable(role = Role.RadioButton, onClick = onClick),
        shape = RoundedCornerShape(10.dp),
        color = colors.field,
        border = BorderStroke(0.5.dp, if (selected) colors.primaryLabel else colors.separatorStrong),
        tonalElevation = 0.dp
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            RadioButton(
                selected = selected,
                onClick = null,
                colors = settingsRadioButtonColors()
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = colors.primaryLabel,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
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
