package cn.nabr.chatwithchat.presentation.ui.chat

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import cn.nabr.chatwithchat.R
import cn.nabr.chatwithchat.data.cloud.CloudModelRef
import cn.nabr.chatwithchat.data.cloud.onDevice
import cn.nabr.chatwithchat.presentation.common.HigActionDialog

internal data class CloudCompactTarget(
    val accountEpoch: Long,
    val threadId: String,
    val revision: Int,
    val model: CloudModelRef
)

internal fun MainCloudState.compactTarget(): CloudCompactTarget? {
    if (!contextCheckpoints || !selected || !connected || !conversation || !canActOnCloudTurn || deleteUnconfirmed) return null
    val thread = threads.singleOrNull { it.id == conversationId } ?: return null
    val model = cloudModels.singleOrNull { it.id == displayedCloudModelId } ?: return null
    if ((model.onDevice && !deviceCompaction) || thread.archived || runs.count { it.status == "succeeded" } < 2) return null
    return CloudCompactTarget(accountEpoch, thread.id, thread.revision, model)
}

@Composable
internal fun rememberCloudCompaction(
    state: MainCloudState,
    enabled: Boolean,
    onCompact: (CloudCompactTarget) -> Unit
): (() -> Unit)? {
    val target = if (enabled) state.compactTarget() else null
    var confirming by remember(target) { mutableStateOf(false) }
    if (target == null) return null
    if (confirming) {
        HigActionDialog(
            title = stringResource(R.string.cloud_compact_context),
            message = stringResource(R.string.cloud_compact_confirm, target.model.upstreamModel),
            primaryActionLabel = stringResource(R.string.cloud_compact_action),
            onPrimaryAction = {
                confirming = false
                onCompact(target)
            },
            onDismissRequest = { confirming = false },
            secondaryActionLabel = stringResource(R.string.cancel),
            onSecondaryAction = { confirming = false }
        )
    }
    return { confirming = true }
}
