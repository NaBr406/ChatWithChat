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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.MailOutline
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.nabr.chatwithchat.R
import cn.nabr.chatwithchat.presentation.common.HigActionDialog
import cn.nabr.chatwithchat.presentation.common.ProviderFieldShape
import cn.nabr.chatwithchat.presentation.common.SecretVisibilityToggle
import cn.nabr.chatwithchat.presentation.common.SettingsTopAppBar
import cn.nabr.chatwithchat.presentation.common.settingsCanvasBackground
import cn.nabr.chatwithchat.presentation.common.settingsMaterialColors
import cn.nabr.chatwithchat.presentation.common.settingsTextFieldColors
import cn.nabr.chatwithchat.presentation.ui.chat.MainCloudConversationHost
import cn.nabr.chatwithchat.presentation.ui.setting.CloudConsentCheckbox

@Composable
internal fun AccountSecurityScreen(
    onBack: () -> Unit,
    onOpenDevices: () -> Unit
) {
    val session = MainCloudConversationHost.forApplication(LocalContext.current)
    val state by session.state.collectAsStateWithLifecycle()
    var changingPassword by remember(state.accountEpoch) { mutableStateOf(false) }
    var passwordUpdated by remember(state.accountEpoch) { mutableStateOf(false) }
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

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .settingsCanvasBackground(),
        containerColor = Color.Transparent,
        contentColor = settingsMaterialColors().primaryLabel,
        topBar = {
            SettingsTopAppBar(
                title = stringResource(R.string.account_security),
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
            if (errorNote.isNotBlank()) {
                Spacer(modifier = Modifier.height(8.dp))
                AccountNoticeBanner(
                    message = errorNote,
                    actionLabel = stringResource(R.string.done),
                    tone = AccountNoticeTone.Error,
                    onClick = { errorNote = "" }
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            AccountGroupContainer {
                var needsDivider = false
                if (state.passwordChangeAvailable) {
                    AccountGroupRow(
                        title = stringResource(R.string.account_change_password),
                        leadingIcon = Icons.Outlined.Lock,
                        statusText = if (passwordUpdated) stringResource(R.string.account_password_updated) else null,
                        enabled = !state.busy,
                        onClick = {
                            passwordUpdated = false
                            changingPassword = true
                        }
                    )
                    needsDivider = true
                }
                if (state.devicesAvailable) {
                    if (needsDivider) AccountGroupDivider(hasLeadingIcon = true)
                    val deviceCountText = state.devices?.let {
                        stringResource(R.string.account_devices_count, it.size)
                    }
                    AccountGroupRow(
                        title = stringResource(R.string.cloud_devices),
                        leadingIcon = Icons.Outlined.Devices,
                        statusText = deviceCountText,
                        onClick = onOpenDevices
                    )
                    needsDivider = true
                }
                if (!state.accountEmail.isNullOrBlank()) {
                    if (needsDivider) AccountGroupDivider(hasLeadingIcon = true)
                    AccountGroupRow(
                        title = stringResource(R.string.cloud_email),
                        leadingIcon = Icons.Outlined.MailOutline,
                        statusText = state.accountEmail,
                        showChevron = false
                    )
                }
            }

            Spacer(modifier = Modifier.height(28.dp))
        }
    }

    if (changingPassword && state.passwordChangeAvailable) {
        var currentPassword by remember { mutableStateOf("") }
        var newPassword by remember { mutableStateOf("") }
        var confirmPassword by remember { mutableStateOf("") }
        var revokeOthers by remember { mutableStateOf(false) }
        var showPasswords by remember { mutableStateOf(false) }
        val mismatch = confirmPassword.isNotEmpty() && newPassword != confirmPassword
        val canSubmit = !state.busy &&
            currentPassword.isNotEmpty() &&
            newPassword.length in 12..128 &&
            confirmPassword == newPassword

        HigActionDialog(
            title = stringResource(R.string.account_change_password),
            message = null,
            primaryActionLabel = stringResource(R.string.save),
            isPrimaryActionEnabled = canSubmit,
            onPrimaryAction = {
                val cur = currentPassword
                val next = newPassword
                val revoke = revokeOthers
                changingPassword = false
                session.changePassword(cur, next, revoke) {
                    passwordUpdated = true
                }
            },
            secondaryActionLabel = stringResource(R.string.cancel),
            onSecondaryAction = { changingPassword = false },
            onDismissRequest = { changingPassword = false },
            maxWidth = 380.dp
        ) {
            Spacer(modifier = Modifier.height(12.dp))
            OutlinedTextField(
                value = currentPassword,
                onValueChange = { currentPassword = it.take(128) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text(stringResource(R.string.account_current_password)) },
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Password,
                    imeAction = ImeAction.Next
                ),
                visualTransformation = if (showPasswords) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = { SecretVisibilityToggle(showPasswords) { showPasswords = !showPasswords } },
                shape = ProviderFieldShape,
                colors = settingsTextFieldColors()
            )
            Spacer(modifier = Modifier.height(10.dp))
            OutlinedTextField(
                value = newPassword,
                onValueChange = { newPassword = it.take(128) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text(stringResource(R.string.account_new_password_label)) },
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Password,
                    imeAction = ImeAction.Next
                ),
                visualTransformation = if (showPasswords) VisualTransformation.None else PasswordVisualTransformation(),
                shape = ProviderFieldShape,
                colors = settingsTextFieldColors()
            )
            Spacer(modifier = Modifier.height(10.dp))
            OutlinedTextField(
                value = confirmPassword,
                onValueChange = { confirmPassword = it.take(128) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                isError = mismatch,
                label = { Text(stringResource(R.string.account_confirm_password)) },
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Password,
                    imeAction = ImeAction.Done
                ),
                visualTransformation = if (showPasswords) VisualTransformation.None else PasswordVisualTransformation(),
                supportingText = if (mismatch) {
                    { Text(stringResource(R.string.account_password_mismatch), color = MaterialTheme.colorScheme.error) }
                } else {
                    null
                },
                shape = ProviderFieldShape,
                colors = settingsTextFieldColors()
            )
            Spacer(modifier = Modifier.height(6.dp))
            CloudConsentCheckbox(
                checked = revokeOthers,
                label = stringResource(R.string.account_revoke_other_devices),
                onChange = { revokeOthers = it }
            )
        }
    }
}
