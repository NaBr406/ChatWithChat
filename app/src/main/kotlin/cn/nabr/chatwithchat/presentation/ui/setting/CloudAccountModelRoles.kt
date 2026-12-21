package cn.nabr.chatwithchat.presentation.ui.setting

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import cn.nabr.chatwithchat.R
import cn.nabr.chatwithchat.data.cloud.CloudModelRef
import cn.nabr.chatwithchat.data.cloud.onDevice
import cn.nabr.chatwithchat.presentation.common.HigActionDialog
import cn.nabr.chatwithchat.presentation.common.settingsCheckboxColors
import cn.nabr.chatwithchat.presentation.common.settingsDropdownMenuItemColors
import cn.nabr.chatwithchat.presentation.common.settingsMaterialColors
import cn.nabr.chatwithchat.presentation.common.settingsTextButtonColors
import cn.nabr.chatwithchat.presentation.ui.chat.MainCloudConversation
import cn.nabr.chatwithchat.presentation.ui.chat.MainCloudState

@Composable
internal fun CloudAccountModelRoles(session: MainCloudConversation, state: MainCloudState) {
    val epoch = state.accountEpoch
    val answer = state.answerRole
    var chooseAnswer by remember(epoch, answer) { mutableStateOf(false) }
    var showOutcome by remember(epoch) { mutableStateOf(false) }
    LaunchedEffect(epoch) { session.refreshCloudModels() }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        SettingsRow(
            title = stringResource(R.string.cloud_default_model),
            enabled = !state.busy && answer != null,
            onClick = { chooseAnswer = true },
            trailingContent = { ModelValue(state, answer?.modelConfigId, answer != null) }
        )
        if (state.cloudModelId != null && answer?.modelConfigId != null) {
            SettingsRow(
                title = stringResource(R.string.cloud_use_default),
                enabled = !state.busy,
                onClick = session::useAccountAnswerModel
            )
        }
        if (!state.busy && state.cloudModels.isEmpty()) Text(stringResource(R.string.cloud_models_empty), style = MaterialTheme.typography.bodyMedium)
        if (showOutcome && state.note.isNotBlank()) Text(state.note, style = MaterialTheme.typography.bodyMedium)
        TextButton(enabled = !state.busy, onClick = {
            showOutcome = true
            session.refreshCloudModels()
        }, colors = settingsTextButtonColors()) { Text(stringResource(R.string.cloud_refresh_models)) }
    }
    if (chooseAnswer && answer != null) {
        var choice by remember(epoch, answer) { mutableStateOf(state.cloudModels.firstOrNull { it.id == answer.modelConfigId }) }
        HigActionDialog(
            title = stringResource(R.string.cloud_default_model),
            message = stringResource(R.string.cloud_default_notice),
            primaryActionLabel = stringResource(R.string.save),
            onPrimaryAction = {
                chooseAnswer = false
                showOutcome = true
                session.setAccountAnswerModel(epoch, answer, choice)
            },
            onDismissRequest = { chooseAnswer = false },
            secondaryActionLabel = stringResource(R.string.cancel),
            onSecondaryAction = { chooseAnswer = false },
            isPrimaryActionEnabled = !state.busy && choice?.id != answer.modelConfigId,
            maxWidth = 380.dp
        ) {
            CloudRoleSelection(stringResource(R.string.cloud_model), choice, state.cloudModels.filterNot { it.onDevice }, true) { choice = it }
        }
    }
}

@Composable
private fun ModelValue(state: MainCloudState, id: String?, loaded: Boolean = true) {
    val model = state.cloudModels.firstOrNull { it.id == id }
    val fallback = if (loaded && id == null) R.string.not_set else R.string.cloud_unknown
    Text(
        text = model?.upstreamModel ?: stringResource(fallback),
        modifier = Modifier.widthIn(max = 144.dp),
        style = MaterialTheme.typography.labelMedium,
        color = settingsMaterialColors().secondaryLabel
    )
}

internal fun MainCloudState.accountMemoryStatus(): Int = when {
    "observer" in nativeMemoryRoles && nativeMemory == null -> R.string.cloud_unknown
    nativeMemory?.enabled == false -> R.string.cloud_off
    accountRecallAvailable && accountRecall == null -> R.string.cloud_unknown
    nativeMemory?.paused == true -> R.string.cloud_paused
    accountRecall?.enabled == true || nativeMemory?.enabled == true -> R.string.cloud_on
    else -> R.string.cloud_off
}

@Composable
internal fun CloudConsentCheckbox(checked: Boolean, label: String, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(checked, role = Role.Checkbox, onValueChange = onChange).heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Checkbox(checked = checked, onCheckedChange = null, colors = settingsCheckboxColors())
        Text(label, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun CloudRoleSelection(
    label: String,
    selected: CloudModelRef?,
    models: List<CloudModelRef>,
    optional: Boolean,
    onSelect: (CloudModelRef?) -> Unit
) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }, colors = settingsTextButtonColors()) {
            val value = selected?.upstreamModel ?: stringResource(if (optional) R.string.not_set else R.string.cloud_choose)
            Text(stringResource(R.string.cloud_role_value, label, value))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, modifier = Modifier.heightIn(max = 260.dp), tonalElevation = 0.dp) {
            if (optional) {
                DropdownMenuItem(text = { Text(stringResource(R.string.not_set)) }, colors = settingsDropdownMenuItemColors(), onClick = {
                    open = false
                    onSelect(null)
                })
            }
            models.forEach { model ->
                DropdownMenuItem(text = { Text("${model.upstreamModel} · ${model.label}") }, colors = settingsDropdownMenuItemColors(), onClick = {
                    open = false
                    onSelect(model)
                })
            }
        }
    }
}
