package cn.nabr.chatwithchat.presentation.ui.migrate

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.nabr.chatwithchat.R
import cn.nabr.chatwithchat.data.cloud.LegacyGrant
import cn.nabr.chatwithchat.presentation.common.HigActionDialog
import cn.nabr.chatwithchat.presentation.common.SettingsMaterialGroup
import cn.nabr.chatwithchat.presentation.common.SettingsTopAppBar
import cn.nabr.chatwithchat.presentation.common.settingsButtonColors
import cn.nabr.chatwithchat.presentation.common.settingsCanvasBackground
import cn.nabr.chatwithchat.presentation.common.settingsCheckboxColors
import cn.nabr.chatwithchat.presentation.common.settingsMaterialColors
import cn.nabr.chatwithchat.presentation.common.settingsTextButtonColors

@Composable
internal fun LegacyMigrationScreen(onBack: () -> Unit, vm: LegacyMigrationViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val cloud by vm.session.state.collectAsStateWithLifecycle()
    val account = vm.session.migrationAccount(cloud.accountEpoch)
    val model = cloud.cloudModels.find { it.id == cloud.displayedCloudModelId }
    val memory = cloud.nativeMemory?.takeIf { it.enabled && !it.paused }
    val grant = if (model != null && memory != null) LegacyGrant(memory.revision, model.id, model.revision) else null
    val canRecall = grant != null && memory?.sourceRecall == true
    var selected by remember(cloud.accountEpoch, state.items, grant) { mutableStateOf(emptySet<String>()) }
    var recall by remember(cloud.accountEpoch, canRecall) { mutableStateOf(false) }
    var confirm by remember(cloud.accountEpoch, grant, state.items, account) { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { if (it != null) vm.load(it) }
    val colors = settingsMaterialColors()
    val chats = state.items.filter { it.chatId != null }
    val pickedChats = chats.count { it.source in selected }
    val pickedNotes = selected.size - pickedChats
    val ready = account != null && !cloud.busy && !state.loading && !state.running
    val useChats = recall && canRecall && pickedChats > 0
    Scaffold(
        modifier = Modifier.settingsCanvasBackground(),
        topBar = { SettingsTopAppBar(stringResource(R.string.legacy_title), onBack) },
        containerColor = Color.Transparent
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (account == null) {
                item { Text(stringResource(R.string.legacy_login), color = colors.primaryLabel) }
                return@LazyColumn
            }
            item {
                SettingsMaterialGroup {
                    Text(stringResource(R.string.legacy_summary, chats.size, state.items.size - chats.size, state.excluded),
                        Modifier.padding(16.dp), color = colors.primaryLabel, style = MaterialTheme.typography.titleSmall)
                    Text(stringResource(R.string.legacy_scope), Modifier.padding(horizontal = 16.dp),
                        color = colors.secondaryLabel, style = MaterialTheme.typography.bodyMedium)
                    TextButton(
                        enabled = ready,
                        colors = settingsTextButtonColors(),
                        onClick = { if (state.external) vm.load() else picker.launch(arrayOf("text/*", "application/octet-stream")) }
                    ) { Text(stringResource(if (state.external) R.string.legacy_local else R.string.legacy_file)) }
                    if (!canRecall) Text(stringResource(R.string.legacy_roles), Modifier.padding(16.dp), color = colors.secondaryLabel)
                    if (chats.isNotEmpty()) {
                        LegacyChoice(stringResource(R.string.legacy_select_chats), pickedChats == chats.size, ready) { on ->
                            val ids = chats.map { it.source }.toSet()
                            selected = if (on) selected + ids else selected - ids
                        }
                        if (canRecall) LegacyChoice(stringResource(R.string.legacy_recall), recall, ready) { recall = it }
                    }
                }
            }
            item {
                if (state.loading) Text(stringResource(R.string.legacy_loading), color = colors.primaryLabel)
                if (state.error) TextButton(enabled = ready, onClick = { vm.load() }, colors = settingsTextButtonColors()) {
                    Text(stringResource(R.string.legacy_read_error))
                }
                if (state.total > 0) Text(
                    stringResource(R.string.legacy_result, state.completed, state.total, state.imported, state.skipped, state.failed),
                    color = colors.primaryLabel
                )
                if (state.failed > 0) Text(stringResource(R.string.legacy_retry), color = colors.secondaryLabel)
                Button(
                    onClick = { confirm = true },
                    enabled = ready && selected.isNotEmpty(),
                    colors = settingsButtonColors(),
                    modifier = Modifier.fillMaxWidth()
                ) { Text(stringResource(R.string.legacy_upload, selected.size)) }
            }
            items(state.items, key = { it.source }) { item ->
                val label = if (item.chatId == null) stringResource(R.string.legacy_fact, item.label) else
                    stringResource(R.string.legacy_room, item.label.ifBlank { stringResource(R.string.legacy_chat) }, item.count)
                SettingsMaterialGroup {
                    LegacyChoice(label, item.source in selected, ready && (item.chatId != null || grant != null)) { on ->
                        selected = if (on) selected + item.source else selected - item.source
                    }
                }
            }
        }
    }
    if (confirm && account != null) {
        val destination = stringResource(R.string.legacy_destination, cloud.origin, account.takeLast(8), pickedChats, pickedNotes)
        val mode = stringResource(if (useChats) R.string.legacy_allow else R.string.legacy_archive)
        val notes = if (pickedNotes > 0) stringResource(R.string.legacy_use_notes) else ""
        HigActionDialog(
            title = stringResource(R.string.legacy_confirm),
            message = destination,
            detail = mode + notes + stringResource(R.string.legacy_keep),
            primaryActionLabel = stringResource(R.string.legacy_start),
            isPrimaryActionEnabled = ready && selected.isNotEmpty(),
            onPrimaryAction = {
                confirm = false
                vm.migrate(selected, LegacyConsent(cloud.accountEpoch, account, grant, useChats))
            },
            secondaryActionLabel = stringResource(android.R.string.cancel),
            onSecondaryAction = { confirm = false },
            onDismissRequest = { confirm = false }
        )
    }
}

@Composable
private fun LegacyChoice(label: String, checked: Boolean, enabled: Boolean, change: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .toggleable(checked, enabled, Role.Checkbox, onValueChange = change).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Checkbox(checked, onCheckedChange = null, enabled = enabled, colors = settingsCheckboxColors())
        Text(label, color = settingsMaterialColors().primaryLabel)
    }
}
