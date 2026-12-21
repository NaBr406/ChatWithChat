package cn.nabr.chatwithchat.presentation.ui.account

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.nabr.chatwithchat.R
import cn.nabr.chatwithchat.presentation.common.HigActionDialog
import cn.nabr.chatwithchat.presentation.common.ProviderFieldShape
import cn.nabr.chatwithchat.presentation.common.SettingsTopAppBar
import cn.nabr.chatwithchat.presentation.common.settingsCanvasBackground
import cn.nabr.chatwithchat.presentation.common.settingsMaterialColors
import cn.nabr.chatwithchat.presentation.common.settingsTextFieldColors
import cn.nabr.chatwithchat.presentation.ui.chat.MainCloudConversationHost

@Composable
internal fun AccountProfileScreen(onBack: () -> Unit) {
    val session = MainCloudConversationHost.forApplication(LocalContext.current)
    val state by session.state.collectAsStateWithLifecycle()
    var editingName by remember(state.accountEpoch) { mutableStateOf(false) }
    var lastNote by remember(state.accountEpoch) { mutableStateOf(state.note) }
    var errorNote by remember(state.accountEpoch) { mutableStateOf("") }

    LaunchedEffect(state.connected) {
        if (!state.connected) onBack()
    }
    LaunchedEffect(state.note, state.busy) {
        if (state.busy) errorNote = ""
        if (state.note != lastNote) errorNote = state.note
        lastNote = state.note
    }

    val displayName = state.resolvedDisplayName()

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .settingsCanvasBackground(),
        containerColor = Color.Transparent,
        contentColor = settingsMaterialColors().primaryLabel,
        topBar = {
            SettingsTopAppBar(
                title = stringResource(R.string.account_profile),
                onNavigationClick = onBack
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(padding)
                .consumeWindowInsets(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (state.avatarEditable) {
                    val failure = stringResource(R.string.account_avatar_save_failed)
                    val epoch = state.accountEpoch
                    key(epoch) {
                        AccountAvatarEditor(
                            state = state,
                            onSave = { session.updateAvatar(epoch, it, failure) },
                            onError = { errorNote = it }
                        )
                    }
                } else {
                    AccountAvatar(displayName = displayName, size = 76.dp)
                }
            }

            if (errorNote.isNotBlank()) {
                AccountNoticeBanner(
                    message = errorNote,
                    actionLabel = stringResource(R.string.done),
                    tone = AccountNoticeTone.Error,
                    onClick = { errorNote = "" }
                )
                Spacer(modifier = Modifier.height(AccountGroupSpacing))
            }

            AccountGroupContainer {
                AccountGroupRow(
                    title = stringResource(R.string.cloud_nickname),
                    statusText = state.accountName ?: stringResource(R.string.not_set),
                    showChevron = state.profileEditable,
                    enabled = !state.busy,
                    onClick = if (state.profileEditable) {
                        { editingName = true }
                    } else {
                        null
                    }
                )
                if (!state.accountEmail.isNullOrBlank()) {
                    AccountGroupDivider(hasLeadingIcon = false)
                    AccountGroupRow(
                        title = stringResource(R.string.cloud_email),
                        statusText = state.accountEmail,
                        showChevron = false
                    )
                }
            }

            Spacer(modifier = Modifier.height(28.dp))
        }
    }

    if (editingName && state.profileEditable) {
        var draft by remember(state.accountName) { mutableStateOf(state.accountName.orEmpty()) }
        val trimmed = draft.trim()
        val canSave = !state.busy &&
            trimmed.isNotEmpty() &&
            trimmed.length <= 80 &&
            trimmed.none(Char::isISOControl) &&
            trimmed != state.accountName

        HigActionDialog(
            title = stringResource(R.string.account_edit_name),
            message = null,
            primaryActionLabel = stringResource(R.string.save),
            isPrimaryActionEnabled = canSave,
            onPrimaryAction = {
                editingName = false
                session.updateDisplayName(trimmed)
            },
            secondaryActionLabel = stringResource(R.string.cancel),
            onSecondaryAction = { editingName = false },
            onDismissRequest = { editingName = false }
        ) {
            Spacer(modifier = Modifier.height(12.dp))
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it.take(80) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                placeholder = { Text(stringResource(R.string.account_name_placeholder)) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                shape = ProviderFieldShape,
                colors = settingsTextFieldColors()
            )
        }
    }
}
