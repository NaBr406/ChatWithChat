package cn.nabr.chatwithchat.presentation.ui.setting

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.nabr.chatwithchat.R
import cn.nabr.chatwithchat.data.cloud.prepareCloudModel
import cn.nabr.chatwithchat.data.cloud.deviceEndpoint
import cn.nabr.chatwithchat.data.cloud.deviceBinding
import cn.nabr.chatwithchat.data.database.entity.PlatformModelV2
import cn.nabr.chatwithchat.data.database.entity.PlatformV2
import cn.nabr.chatwithchat.presentation.common.HigActionDialog
import cn.nabr.chatwithchat.presentation.common.SettingsHelpTooltipIcon
import cn.nabr.chatwithchat.presentation.common.settingsDropdownMenuItemColors
import cn.nabr.chatwithchat.presentation.common.settingsSwitchColors
import cn.nabr.chatwithchat.presentation.ui.chat.CloudModelUploadConsent
import cn.nabr.chatwithchat.presentation.ui.chat.MainCloudConversationHost

/** The original platform/model editor remains the only source of device API keys. */
@Composable
internal fun CloudModelSyncSettings(platform: PlatformV2, models: List<PlatformModelV2>, reload: () -> Unit) {
    val context = LocalContext.current
    val session = remember(context.applicationContext) { MainCloudConversationHost.forApplication(context) }
    val status by session.state.collectAsStateWithLifecycle()
    if (!status.connected || !status.byok) return

    var selecting by remember(platform.uid, status.profileRevision, status.accountEpoch) { mutableStateOf(false) }
    var consent by remember(platform, status.profileRevision, status.accountEpoch) { mutableStateOf<CloudModelUploadConsent?>(null) }
    var requested by remember(platform.uid, status.profileRevision, status.accountEpoch) { mutableStateOf(false) }
    val autoSyncEnabled = platform.uid !in status.autoSyncOptOutPlatformUids
    var automatic by remember(consent, autoSyncEnabled) { mutableStateOf(autoSyncEnabled) }
    val initialNote = remember(platform.uid, status.accountEpoch) { status.note }
    val endpoint = platform.deviceEndpoint()
    if (status.deviceInference && endpoint != null) {
        var choice by remember(platform, status.accountEpoch) { mutableStateOf<String?>(null) }
        val binding = platform.deviceBinding()
        val paired = binding in status.autoSyncPlatformUids
        Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            SettingsRow(title = stringResource(R.string.account_use_ollama), enabled = !status.busy, onClick = { selecting = true })
            DropdownMenu(expanded = selecting, onDismissRequest = { selecting = false }, tonalElevation = 0.dp) {
                (listOf(platform.model) + models.filter { it.enabled }.map { it.modelId }).filter(String::isNotBlank).distinct().forEach { name ->
                    DropdownMenuItem(text = { Text(name) }, onClick = { selecting = false; choice = name }, colors = settingsDropdownMenuItemColors())
                }
            }
            if (paired && binding != null) SettingsRow(title = stringResource(R.string.account_unpair_ollama), enabled = !status.busy, onClick = { requested = true; session.stopModelAutoSync(binding) })
            if (requested && status.note.isNotBlank()) Text(status.note, style = MaterialTheme.typography.bodyMedium)
        }
        choice?.let { model ->
            HigActionDialog(
                title = model,
                message = stringResource(R.string.account_ollama_notice, platform.apiUrl),
                primaryActionLabel = stringResource(R.string.confirm),
                onPrimaryAction = { requested = true; choice = null; session.pairOllama(platform, model, status.accountEpoch) },
                secondaryActionLabel = stringResource(R.string.cancel),
                onSecondaryAction = { choice = null },
                onDismissRequest = { choice = null }
            )
        }
        return
    }
    val available = (listOf(platform.model) + models.filter { it.enabled }.map { it.modelId })
        .filter(String::isNotBlank).distinct().mapNotNull { model -> prepareCloudModel(platform, model, status.byokProtocols, status.supportsByokHeaders, status.supportsFullOpenAiUrl) }
    Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (available.isNotEmpty() || !autoSyncEnabled) {
            SettingsRow(
                title = stringResource(R.string.cloud_auto_sync),
                enabled = !status.busy,
                toggleValue = autoSyncEnabled,
                onClick = {
                    requested = true
                    session.setPlatformAutoSyncEnabled(platform.uid, !autoSyncEnabled)
                },
                trailingContent = {
                    Switch(checked = autoSyncEnabled, enabled = !status.busy, onCheckedChange = null, colors = settingsSwitchColors())
                }
            )
        }
        SettingsRow(
            title = stringResource(if (available.isEmpty()) R.string.cloud_device_only else R.string.cloud_sync_model),
            enabled = !status.busy && available.isNotEmpty(),
            titleTrailingContent = {
                SettingsHelpTooltipIcon(stringResource(if (available.isEmpty()) R.string.cloud_sync_unavailable else R.string.cloud_sync_help))
            },
            onClick = {
                reload()
                requested = false
                selecting = true
            }
        )
        DropdownMenu(expanded = selecting, onDismissRequest = { selecting = false }, tonalElevation = 0.dp) {
            available.forEach { model ->
                DropdownMenuItem(
                    text = { Text(model.upstreamModel) },
                    enabled = !status.busy,
                    colors = settingsDropdownMenuItemColors(),
                    onClick = {
                        consent = session.prepareModelUpload(platform, model.upstreamModel)
                        selecting = false
                    }
                )
            }
        }
        if ((requested || autoSyncEnabled && status.note != initialNote) && status.note.isNotBlank()) Text(status.note, style = MaterialTheme.typography.bodyMedium)
    }
    consent?.let { confirmation ->
        HigActionDialog(
            title = stringResource(R.string.cloud_sync_title),
            message = stringResource(
                R.string.cloud_sync_notice,
                confirmation.origin,
                confirmation.plan.upstreamModel,
                confirmation.plan.baseUrl,
                confirmation.plan.protocol
            ),
            primaryActionLabel = stringResource(R.string.cloud_sync),
            onPrimaryAction = {
                consent = null
                requested = true
                session.uploadModel(confirmation, platform, automatic)
            },
            onDismissRequest = { consent = null },
            secondaryActionLabel = stringResource(R.string.cancel),
            onSecondaryAction = { consent = null },
            isPrimaryActionEnabled = !status.busy,
            maxWidth = 400.dp
        ) {
            Spacer(Modifier.height(8.dp))
            CloudConsentCheckbox(automatic, stringResource(R.string.cloud_auto_sync_notice)) { automatic = it }
        }
    }
}
