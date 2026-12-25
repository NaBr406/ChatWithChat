package cn.nabr.chatwithchat.presentation.ui.chat

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.CallSplit
import androidx.compose.material.icons.outlined.Compress
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FormatQuote
import androidx.compose.material.icons.outlined.IosShare
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import cn.nabr.chatwithchat.R
import cn.nabr.chatwithchat.data.cloud.CloudChatSourceRef
import cn.nabr.chatwithchat.data.cloud.validSourceQuestion
import cn.nabr.chatwithchat.data.database.entity.MessageStickerRef
import cn.nabr.chatwithchat.data.database.entity.MessageV2
import cn.nabr.chatwithchat.data.richcontent.AssistantContentProjection
import cn.nabr.chatwithchat.data.richcontent.openui.OpenUiEnvelope
import cn.nabr.chatwithchat.presentation.common.HigActionDialog
import cn.nabr.chatwithchat.presentation.common.OverflowMenu
import cn.nabr.chatwithchat.presentation.common.OverflowMenuButton
import cn.nabr.chatwithchat.presentation.common.OverflowMenuDivider
import cn.nabr.chatwithchat.presentation.common.OverflowMenuItem
import cn.nabr.chatwithchat.presentation.common.settingsMaterialColors
import cn.nabr.chatwithchat.presentation.common.settingsTextButtonColors
import java.io.IOException

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MainCloudConversationControls(vm: ChatViewModel, state: MainCloudState, onAccount: () -> Unit) {
    val session = vm.cloudConversation
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        when {
            state.threadLoading -> Unit
            state.isOfflineCached && state.conversation -> FlowRow(Modifier.fillMaxWidth()) {
                TextButton(colors = settingsTextButtonColors(), onClick = session::restoreSavedSession) { Text("重试连接") }
                TextButton(colors = settingsTextButtonColors(), onClick = onAccount) { Text(stringResource(R.string.cloud_account)) }
            }
            !state.connected && !state.busy -> TextButton(colors = settingsTextButtonColors(), onClick = onAccount) { Text(stringResource(R.string.cloud_sign_in_continue)) }
            state.createUnconfirmed && !state.busy -> TextButton(colors = settingsTextButtonColors(), onClick = session::refreshThreadList) {
                Text(stringResource(R.string.cloud_check_created))
            }
            state.unresolved && !state.busy -> FlowRow(Modifier.fillMaxWidth()) {
                TextButton(colors = settingsTextButtonColors(), onClick = { session.recover(false) }) { Text(stringResource(R.string.cloud_check_send)) }
                TextButton(colors = settingsTextButtonColors(), onClick = { session.recover(true) }) { Text(stringResource(R.string.cloud_check_retry)) }
                TextButton(colors = settingsTextButtonColors(), onClick = session::stop) { Text(stringResource(R.string.cloud_stop)) }
            }
            state.busy && !state.generating -> Unit
            !state.conversation -> Text(stringResource(R.string.cloud_choose_chat), style = MaterialTheme.typography.bodySmall, color = settingsMaterialColors().secondaryLabel)
            state.archived -> Text(
                stringResource(R.string.cloud_archived_read_only_description),
                modifier = Modifier.padding(vertical = 8.dp),
                style = MaterialTheme.typography.bodySmall,
                color = settingsMaterialColors().secondaryLabel
            )
            !state.snapshotFresh || state.deleteUnconfirmed || state.peerRunActive && state.peerStopTarget == null ->
                TextButton(colors = settingsTextButtonColors(), onClick = session::refreshOpenedThread) { Text(stringResource(R.string.cloud_refresh_chat)) }
            !state.cloudModelReady && state.cloudModels.isEmpty() -> TextButton(colors = settingsTextButtonColors(), onClick = session::refreshCloudModels) { Text(stringResource(R.string.cloud_refresh_models)) }
            state.temporary -> Text(stringResource(R.string.cloud_temporary_note), style = MaterialTheme.typography.bodySmall, color = settingsMaterialColors().secondaryLabel)
        }
        if (state.continuationOpen) {
            Column(Modifier.heightIn(max = 240.dp).verticalScroll(rememberScrollState())) {
                MainCloudContinuationPanel(state, session, !state.busy && state.snapshotFresh && !state.unresolved)
                state.composerContinuation?.let { grant ->
                    state.conversationId?.let { target ->
                        TextButton(
                            colors = settingsTextButtonColors(),
                            enabled = validSourceQuestion(vm.cloudQuestion.text.toString()),
                            onClick = { vm.askScopedContinuationFromComposer(target, grant) }
                        ) { Text(stringResource(R.string.cloud_continue_send)) }
                    }
                }
            }
        }
        if (state.skillSyncFailed && state.note.isBlank()) {
            Text(stringResource(R.string.skill_sync_changed), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
        if (state.note.isNotBlank()) Text(state.note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun CloudThreadMenu(
    state: MainCloudState,
    session: MainCloudConversation,
    canCompact: Boolean,
    onCompact: (CloudCompactTarget) -> Unit,
    onChatTitleItemClick: () -> Unit,
    onExportChatItemClick: () -> Unit
) {
    val compact = rememberCloudCompaction(state, canCompact, onCompact)
    var enableMemory by remember(state.conversationId, state.accountEpoch) { mutableStateOf<CloudMemoryEnableConfirmation?>(null) }
    val canExport = state.conversation && state.snapshotFresh && !state.busy && !state.deleteUnconfirmed
    val ready = canExport && !state.unresolved && !state.peerRunActive && !state.archived
    val hasContextGroup = state.contextCheckpoints || state.accountMemoryControls
    val hasMemoryGroup = state.memoryEnabled != null
    val hasCloudSections = hasContextGroup || hasMemoryGroup
    OverflowMenuButton(stringResource(R.string.options)) { dismiss ->
        OverflowMenuItem(
            label = R.string.update_chat_title,
            icon = Icons.Outlined.Edit,
            enabled = state.renameAvailable && ready
        ) {
            dismiss()
            onChatTitleItemClick()
        }
        if (!hasCloudSections) OverflowMenuDivider()
        OverflowMenuItem(
            label = R.string.export_chat,
            icon = Icons.Outlined.IosShare,
            enabled = canExport
        ) {
            dismiss()
            onExportChatItemClick()
        }
        if (hasContextGroup) {
            OverflowMenuDivider()
            if (state.contextCheckpoints) {
                OverflowMenuItem(
                    label = R.string.cloud_compact_context,
                    icon = Icons.Outlined.Compress,
                    enabled = compact != null
                ) {
                    dismiss()
                    compact?.invoke()
                }
            }
            if (state.accountMemoryControls) {
                OverflowMenuItem(
                    label = R.string.cloud_new_temporary,
                    icon = Icons.Outlined.Timer,
                    enabled = state.canStartCloud
                ) {
                    dismiss()
                    session.createTemporary()
                }
            }
        }
        state.memoryEnabled?.let { enabled ->
            OverflowMenuDivider()
            OverflowMenuItem(
                label = if (enabled) R.string.cloud_thread_memory_off else R.string.cloud_thread_memory_on,
                icon = ImageVector.vectorResource(R.drawable.ic_settings_memory),
                enabled = ready
            ) {
                dismiss()
                if (enabled) session.changeMemory(false) else enableMemory = session.prepareMemoryEnable()
            }
            if (enabled && state.allowsContinuation) {
                OverflowMenuItem(
                    label = R.string.cloud_continue_title,
                    icon = Icons.Outlined.Link,
                    enabled = ready
                ) {
                    dismiss()
                    session.loadContinuation()
                }
            }
        }
    }
    enableMemory?.let { confirmation ->
        HigActionDialog(
            title = stringResource(R.string.cloud_thread_memory_title),
            message = stringResource(R.string.cloud_thread_memory_notice),
            primaryActionLabel = stringResource(R.string.cloud_enable),
            isPrimaryActionEnabled = ready && state.memoryEnabled == false,
            onPrimaryAction = {
                enableMemory = null
                session.confirmMemoryEnable(confirmation)
            },
            onDismissRequest = { enableMemory = null },
            secondaryActionLabel = stringResource(R.string.cancel),
            onSecondaryAction = { enableMemory = null }
        )
    }
}

@Composable
internal fun CloudTurn(state: MainCloudState, index: Int, vm: ChatViewModel, onOpenUi: (OpenUiHostAction) -> Unit, onCopy: (String) -> Unit) {
    val run = state.runs.getOrNull(index)
    val input = run?.input ?: state.pendingInput ?: return
    val visualLifecycle = LocalChatVisualLifecycle.current
    val notifyCloudContentChanged: () -> Unit = remember(visualLifecycle) {
        { visualLifecycle?.notifyContentLayoutChanged() }
    }
    Column(Modifier.fillMaxWidth().graphicsLayer().padding(horizontal = 16.dp, vertical = 8.dp)) {
        if (run?.clientTurnId?.startsWith("legacy_note_") == true) {
            Text(stringResource(R.string.legacy_fact, input), style = MaterialTheme.typography.bodyMedium, color = settingsMaterialColors().secondaryLabel)
            return@Column
        }
        val canAct = state.canActOnCloudTurn
        val context = LocalContext.current
        fun share(content: String) {
            val intent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(android.content.Intent.EXTRA_TEXT, content)
            }
            runCatching { context.startActivity(android.content.Intent.createChooser(intent, null)) }
                .onFailure { vm.reportOpenUiActionFailure() }
        }
        key(state.accountEpoch, state.conversationId, run?.id) {
            BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                val bubble = Modifier.widthIn(max = minOf(maxWidth * 0.78f, 560.dp))
                var expanded by remember(canAct) { mutableStateOf(false) }
                val openMenu = { expanded = true }
                Column(horizontalAlignment = Alignment.End) {
                    if (run != null && canAct) {
                        val options = stringResource(R.string.options)
                        UserChatBubble(
                            modifier = bubble.semantics {
                                onLongClick(options) {
                                    openMenu()
                                    true
                                }
                            },
                            text = input,
                            onLongPress = openMenu
                        )
                    } else {
                        SelectionContainer { UserChatBubble(modifier = bubble, text = input, onLongPress = {}) }
                    }
                    if (run != null && run.attachments.isNotEmpty()) {
                        // A live run changes on every token. Only the attachment metadata starts a new load.
                        val attachments by produceState(run.attachments, vm, run.id, run.attachments) {
                            value = try {
                                vm.cloudConversation.attachments(run)
                            } catch (_: IOException) {
                                run.attachments
                            }
                        }
                        CloudMessageAttachments(
                            attachments = attachments,
                            client = vm.cloudConversation.attachmentClient(state.accountEpoch),
                            modifier = bubble.padding(top = if (input.isNotBlank()) 8.dp else 0.dp),
                            onLongPress = if (canAct) openMenu else null
                        )
                    }
                    if (run != null && canAct) {
                        OverflowMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                            OverflowMenuItem(R.string.copy_text, Icons.Outlined.ContentCopy) {
                                expanded = false
                                onCopy(input)
                            }
                            OverflowMenuItem(R.string.select_text, Icons.Outlined.TextFields) {
                                expanded = false
                                vm.openSelectTextSheet(input)
                            }
                            OverflowMenuItem(R.string.cloud_quote_message, Icons.Outlined.FormatQuote) {
                                expanded = false
                                vm.quoteCloudMessage(input)
                            }
                            OverflowMenuItem(R.string.cloud_share, Icons.Outlined.Share) {
                                expanded = false
                                share(input)
                            }
                            OverflowMenuItem(if (state.turnVersions) R.string.edit else R.string.cloud_edit_and_branch, Icons.Outlined.Edit) {
                                expanded = false
                                vm.editCloudTurn(run)
                            }
                            OverflowMenuItem(R.string.cloud_branch_here, Icons.AutoMirrored.Outlined.CallSplit) {
                                expanded = false
                                vm.branchCloudTurn(run)
                            }
                        }
                    }
                }
            }
        }
        if (run != null) {
            val streaming = run.isStreaming && (state.generating || state.peerRunActive && state.snapshotFresh)
            val progress = remember(run.id, run.toolEvents, run.isStreaming) { run.cloudToolProgress() }
            val sources = remember(run.id, run.toolEvents) { run.cloudSources() }
            var editing by remember(run.id) { mutableStateOf(false) }
            if (editing) {
                AssistantMessageEditDialog(
                    initialMessage = MessageV2(content = run.text, thoughts = run.reasoning, platformType = run.modelConfigId),
                    attachments = emptyList(),
                    isAttachmentImportInProgress = state.busy,
                    onFilesSelected = { _, _ -> },
                    onFileRemoved = {},
                    onDismissRequest = { editing = false },
                    allowAttachments = false,
                    onConfirmRequest = { message, thoughts ->
                        vm.cloudConversation.changeVersion(run, text = message.content, thoughts = thoughts)
                    }
                )
            }
            val versions = run.versions
            val stickerEvent = run.toolEvents.firstOrNull { it.sticker != null && it.name == "send_sticker" && it.status == "succeeded" }
            val stickerAssets = if (stickerEvent != null) hiltViewModel<StickerAssetViewModel>() else null
            val stickerRefs = if (stickerEvent != null && stickerAssets != null) {
                key(run.id, stickerEvent) {
                    produceState<List<MessageStickerRef>>(emptyList()) {
                        value = listOfNotNull(stickerAssets.cloudSticker(stickerEvent))
                    }.value
                }
            } else {
                emptyList()
            }
            val bubbleContent: @Composable () -> Unit = {
                OpponentChatBubble(
                    modifier = Modifier.padding(top = 12.dp),
                    text = run.text,
                    thoughts = run.reasoning,
                    sourceMetadata = sources,
                    stickerRefs = stickerRefs,
                    stickerAssetResolver = stickerAssets,
                    toolProgress = progress,
                    showToolCards = true,
                    contentIdentity = run.id,
                    onVisibleContentChanged = notifyCloudContentChanged,
                    isLoading = streaming,
                    isThinking = streaming && run.reasoning.isNotBlank() && run.text.isBlank(),
                    canRetry = canAct,
                    endStateLabel = when (run.status) {
                        "cancelled" -> stringResource(R.string.cloud_stopped)
                        "interrupted" -> stringResource(R.string.cloud_interrupted)
                        "failed" -> stringResource(R.string.cloud_failed)
                        else -> null
                    },
                    endStateWarning = run.status == "interrupted" || run.status == "failed",
                    canEdit = canAct && state.turnVersions && run.text.isNotBlank(),
                    onEditClick = { editing = true },
                    revisionIndexLabel = versions?.let { stringResource(R.string.revision_counter, it.position, it.total) },
                    canShowPreviousRevision = canAct && versions?.previous != null,
                    canShowNextRevision = canAct && versions?.next != null,
                    onShowPreviousRevision = { vm.showCloudVersion(run, versions?.previous) },
                    onShowNextRevision = { vm.showCloudVersion(run, versions?.next) },
                    interactionBinding = if (run.text.contains("<ui-")) vm.bindRichInteractionDocument(index, 0) else null,
                    onInteractionEvent = { identity, event -> vm.dispatchRichInteraction(identity, event) },
                    openUiBinding = if (OpenUiEnvelope.containsOpenUi(run.text)) vm.bindOpenUiDocument(index, 0) else null,
                    onOpenUiAction = onOpenUi,
                    additionalActions = if (run.text.isBlank()) {
                        null
                    } else {
                        (
                            {
                                OverflowMenuButton(stringResource(R.string.options)) { dismiss ->
                                    if (canAct) {
                                        OverflowMenuItem(R.string.cloud_quote_message, Icons.Outlined.FormatQuote) {
                                            dismiss()
                                            vm.quoteCloudMessage(AssistantContentProjection.toMarkdown(run.text))
                                        }
                                    }
                                    OverflowMenuItem(R.string.cloud_share, Icons.Outlined.Share) {
                                        dismiss()
                                        share(AssistantContentProjection.toMarkdown(run.text))
                                    }
                                }
                            }
                            )
                    },
                    canShowActions = !run.isStreaming,
                    renderRichContent = run.text.contains("<ui-"),
                    smoothStreaming = STREAMING_TEXT_SMOOTHING_ENABLED,
                    onCopyClick = if (run.text.isBlank()) null else ({ onCopy(AssistantContentProjection.toMarkdown(run.text)) }),
                    onSelectClick = if (run.text.isBlank()) null else ({ vm.openSelectTextSheet(AssistantContentProjection.toMarkdown(run.text)) }),
                    onRetryClick = { vm.retryCloudTurn(run) }
                )
            }
            if (streaming) {
                bubbleContent()
            } else {
                SelectionContainer { bubbleContent() }
            }
            run.usage?.let { usage ->
                val record = usage.asTokenRecord()
                if (record != null) {
                    TokenUsageRow(
                        usage = record,
                        reasoningTokens = usage.reasoning,
                        sessionUsages = remember(state.runs, run.modelConfigId) {
                            state.runs.filter { it.modelConfigId == run.modelConfigId }.mapNotNull { it.usage?.asTokenRecord() }
                        }
                    )
                } else {
                    val metrics = listOfNotNull(
                        usage.input?.let { "输入 $it" },
                        usage.output?.let { "输出 $it" },
                        usage.cached?.let { "缓存 $it" },
                        usage.reasoning?.let { "推理 $it" }
                    )
                    if (metrics.isNotEmpty()) Text(metrics.joinToString(" · ") + " token", style = MaterialTheme.typography.labelSmall)
                }
            }
            cloudRunMemoryLabel(run, state.memoryAvailable)?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
    }
}

@Composable
private fun MainCloudContinuationPanel(state: MainCloudState, session: MainCloudConversation, ready: Boolean) {
    var grant by remember(state.conversationId, state.profileRevision, state.connected) { mutableStateOf<CloudChatSourceRef?>(null) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.cloud_continue_title), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
        TextButton(enabled = ready, onClick = session::loadContinuation, colors = settingsTextButtonColors()) {
            Text(stringResource(R.string.cloud_refresh))
        }
        if (state.continuationOpen) {
            TextButton(onClick = {
                grant = null
                session.dismissContinuation()
            }, colors = settingsTextButtonColors()) {
                Text(stringResource(R.string.close))
            }
        }
    }
    if (!state.continuationOpen) return
    val selected = state.memorySelection
    val unnamed = stringResource(R.string.cloud_untitled)
    if (state.selectionKnown && selected != null) {
        val title = state.threads.firstOrNull { it.id == selected.sourceThreadId }?.title ?: unnamed
        Text(stringResource(R.string.cloud_granted_source, title), style = MaterialTheme.typography.bodyMedium)
        Text(stringResource(R.string.cloud_continue_hint), style = MaterialTheme.typography.bodySmall)
        TextButton(enabled = ready, onClick = session::revokeContinuation, colors = settingsTextButtonColors()) {
            Text(stringResource(R.string.cloud_revoke))
        }
        state.continuationAnswer?.takeIf { it.grantId == selected.grantId }?.let { reply ->
            Text(stringResource(R.string.cloud_temporary_answer), style = MaterialTheme.typography.titleSmall)
            Text(reply.answer)
            Text(stringResource(cloudContinuationCitationNotice(reply.source)), style = MaterialTheme.typography.bodySmall)
            continuationCitation(selected, reply)?.let { ref ->
                TextButton(enabled = ready, onClick = { session.inspectContinuationCitation(reply) }, colors = settingsTextButtonColors()) {
                    Text(stringResource(R.string.cloud_view_quote))
                }
                state.continuationQuote?.takeIf { it.source == ref }?.let { quote ->
                    Text(stringResource(R.string.cloud_user_quote), style = MaterialTheme.typography.titleSmall, color = settingsMaterialColors().secondaryLabel)
                    Text(quote.text)
                }
            }
        }
    } else {
        Text(stringResource(if (state.selectionKnown) R.string.cloud_no_grant else R.string.cloud_check_grant), style = MaterialTheme.typography.bodyMedium)
        TextButton(enabled = ready, onClick = session::discoverSources, colors = settingsTextButtonColors()) {
            Text(stringResource(R.string.cloud_find_source))
        }
        if (state.sourceRefs?.isEmpty() == true) Text(stringResource(R.string.cloud_no_sources))
        for (ref in state.sourceRefs.orEmpty()) {
            val title = state.threads.firstOrNull { it.id == ref.threadId }?.title ?: unnamed
            TextButton(enabled = ready, onClick = { session.inspectSource(ref) }, colors = settingsTextButtonColors()) {
                Text(stringResource(if (ref.role == "user") R.string.cloud_user_source else R.string.cloud_assistant_source, title))
            }
            state.sourceQuote?.takeIf { it.source == ref }?.let { quote ->
                Text(stringResource(R.string.cloud_quote), style = MaterialTheme.typography.titleSmall)
                Text(quote.text)
                TextButton(enabled = ready, onClick = { grant = ref }, colors = settingsTextButtonColors()) {
                    Text(stringResource(R.string.cloud_grant_source))
                }
            }
        }
    }
    grant?.let { ref ->
        val sourceName = state.threads.firstOrNull { it.id == ref.threadId }?.title ?: unnamed
        val destinationName = state.conversationTitle ?: stringResource(R.string.cloud_current_chat)
        AlertDialog(
            onDismissRequest = { grant = null },
            title = { Text(stringResource(R.string.cloud_grant_title), style = MaterialTheme.typography.titleMedium) },
            text = { Text(stringResource(R.string.cloud_grant_notice, sourceName, destinationName)) },
            confirmButton = {
                TextButton(
                    enabled = ready && state.sourceQuote?.source == ref,
                    onClick = {
                        grant = null
                        session.grantContinuation(ref)
                    },
                    colors = settingsTextButtonColors()
                ) { Text(stringResource(R.string.cloud_grant)) }
            },
            dismissButton = {
                TextButton(onClick = { grant = null }, colors = settingsTextButtonColors()) { Text(stringResource(R.string.cancel)) }
            },
            tonalElevation = 0.dp
        )
    }
}
