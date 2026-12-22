package cn.nabr.chatwithchat.presentation.ui.main

import android.util.Patterns
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.nabr.chatwithchat.R
import cn.nabr.chatwithchat.data.cloud.CloudRegistrationOffer
import cn.nabr.chatwithchat.presentation.common.HigActionDialog
import cn.nabr.chatwithchat.presentation.common.ProviderFieldShape
import cn.nabr.chatwithchat.presentation.common.SecretVisibilityToggle
import cn.nabr.chatwithchat.presentation.common.settingsButtonColors
import cn.nabr.chatwithchat.presentation.common.settingsCanvasBackground
import cn.nabr.chatwithchat.presentation.common.settingsMaterialColors
import cn.nabr.chatwithchat.presentation.common.settingsTextButtonColors
import cn.nabr.chatwithchat.presentation.common.settingsTextFieldColors
import cn.nabr.chatwithchat.presentation.ui.chat.MainCloudConversation
import cn.nabr.chatwithchat.presentation.ui.chat.MainCloudConversationHost
import cn.nabr.chatwithchat.presentation.ui.chat.MainCloudState

@Composable
internal fun FirstAccountScreen(onContinue: (Boolean) -> Unit) {
    val context = LocalContext.current.applicationContext
    val session = remember(context) { MainCloudConversationHost.forApplication(context) }
    val state by session.state.collectAsStateWithLifecycle()
    var confirmLogout by remember(state.accountEpoch) { mutableStateOf(false) }
    val skip = {
        session.selectDirect()
        onContinue(false)
    }
    BackHandler { if (!state.busy && !state.connected) skip() }
    LaunchedEffect(state.connected) {
        if (state.connected) onContinue(true)
    }
    Column(
        Modifier.fillMaxSize().settingsCanvasBackground().systemBarsPadding().imePadding(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.End) {
            TextButton(enabled = !state.busy && !state.connected, onClick = skip, colors = settingsTextButtonColors()) {
                Text(stringResource(R.string.cloud_skip))
            }
        }
        if (state.connected || state.restorePending && state.busy) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = settingsMaterialColors().primaryLabel)
            }
            return@Column
        }
        Column(
            modifier = Modifier.widthIn(max = 464.dp).fillMaxSize().verticalScroll(rememberScrollState())
                .padding(horizontal = 28.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically)
        ) {
            Image(
                painterResource(R.drawable.chatwithchat_logo_vector),
                contentDescription = null,
                modifier = Modifier.size(64.dp),
                colorFilter = ColorFilter.tint(settingsMaterialColors().primaryLabel)
            )
            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleMedium, color = settingsMaterialColors().primaryLabel)
            when {
                state.profileInvalid -> Text(stringResource(R.string.cloud_invalid_first), color = MaterialTheme.colorScheme.error)
                state.restorePending -> AccountRestoreActions(state, session::restoreSavedSession) { confirmLogout = true }
                else -> AccountLoginForm(state, session) {}
            }
        }
    }
    if (confirmLogout) AccountLogoutDialog(state, session) { confirmLogout = false }
}

@Composable
internal fun AccountRestoreActions(state: MainCloudState, retry: () -> Unit, logout: () -> Unit) {
    Text(
        text = if (state.note.isBlank()) stringResource(R.string.cloud_restore_failed) else state.note,
        style = MaterialTheme.typography.bodyMedium,
        color = settingsMaterialColors().primaryLabel
    )
    Button(onClick = retry, enabled = !state.busy, modifier = Modifier.fillMaxWidth(), colors = settingsButtonColors()) {
        Text(stringResource(R.string.cloud_reconnect))
    }
    TextButton(onClick = logout, enabled = !state.busy, colors = settingsTextButtonColors()) {
        Text(stringResource(R.string.cloud_sign_out))
    }
}

@Composable
internal fun AccountLogoutDialog(state: MainCloudState, session: MainCloudConversation, dismiss: () -> Unit) {
    HigActionDialog(
        title = stringResource(R.string.cloud_sign_out_title),
        message = stringResource(R.string.cloud_sign_out_notice),
        primaryActionLabel = stringResource(R.string.cloud_sign_out),
        primaryActionColor = MaterialTheme.colorScheme.error,
        isPrimaryActionEnabled = !state.busy,
        onPrimaryAction = { dismiss(); session.disconnect() },
        secondaryActionLabel = stringResource(R.string.cancel),
        onSecondaryAction = dismiss,
        onDismissRequest = dismiss
    )
}

@Composable
internal fun AccountLoginForm(state: MainCloudState, session: MainCloudConversation, onSubmitting: () -> Unit) {
    var registering by rememberSaveable(state.profileRevision) { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var invitation by remember { mutableStateOf("") }
    var visible by remember { mutableStateOf(false) }
    val invite = registering && state.registrationOffer == CloudRegistrationOffer.Invite
    val valid = Patterns.EMAIL_ADDRESS.matcher(email.trim()).matches() && password.isNotEmpty() &&
        (!registering || (name.isNotBlank() && password.length >= 12 && state.registrationOffer != null &&
            (!invite || invitation.matches(Regex("[A-Za-z0-9_-]{32,128}")))))
    if (state.restoredProfile || state.privateTrust) {
        Text(state.origin, style = MaterialTheme.typography.bodySmall, color = settingsMaterialColors().secondaryLabel)
    }
    if (registering) {
        OutlinedTextField(
            value = name,
            onValueChange = { name = it.take(80) },
            modifier = Modifier.fillMaxWidth(),
            enabled = !state.busy,
            label = { Text(stringResource(R.string.cloud_nickname)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
            colors = settingsTextFieldColors(),
            shape = ProviderFieldShape
        )
    }
    OutlinedTextField(
        value = email,
        onValueChange = { email = it.take(254) },
        modifier = Modifier.fillMaxWidth(),
        enabled = !state.busy,
        label = { Text(stringResource(R.string.cloud_email)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
        colors = settingsTextFieldColors(),
        shape = ProviderFieldShape
    )
    OutlinedTextField(
        value = password,
        onValueChange = { password = it.take(128) },
        modifier = Modifier.fillMaxWidth(),
        enabled = !state.busy,
        label = { Text(stringResource(if (registering) R.string.cloud_new_password else R.string.cloud_password)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = if (invite) ImeAction.Next else ImeAction.Done),
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        trailingIcon = { SecretVisibilityToggle(visible) { visible = !visible } },
        colors = settingsTextFieldColors(),
        shape = ProviderFieldShape
    )
    if (invite) {
        OutlinedTextField(
            value = invitation,
            onValueChange = { invitation = it.trim().take(128) },
            modifier = Modifier.fillMaxWidth(),
            enabled = !state.busy,
            label = { Text(stringResource(R.string.cloud_invite)) },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            colors = settingsTextFieldColors(),
            shape = ProviderFieldShape
        )
    }
    if (registering && !state.busy && state.registrationOffer == null) {
        Text(stringResource(R.string.cloud_register_unavailable), color = MaterialTheme.colorScheme.error)
        TextButton(onClick = session::discoverAccountOptions, colors = settingsTextButtonColors()) {
            Text(stringResource(R.string.retry))
        }
    } else if (state.note.isNotBlank()) {
        Text(state.note, style = MaterialTheme.typography.bodyMedium, color = settingsMaterialColors().primaryLabel)
    }
    Text(stringResource(R.string.legacy_login_notice), style = MaterialTheme.typography.bodyMedium, color = settingsMaterialColors().primaryLabel)
    Button(
        enabled = valid && !state.busy,
        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
        colors = settingsButtonColors(),
        onClick = {
            onSubmitting()
            session.selectCloud(restore = false)
            if (registering) {
                session.register(name, email.trim(), password, invitation.takeIf { invite })
            } else {
                session.connect(email.trim(), password)
            }
            password = ""
            invitation = ""
            visible = false
        }
    ) {
        Text(stringResource(when {
            state.busy -> R.string.cloud_wait
            registering -> R.string.cloud_register
            else -> R.string.cloud_sign_in
        }))
    }
    TextButton(
        enabled = !state.busy,
        modifier = Modifier.fillMaxWidth(),
        colors = settingsTextButtonColors(),
        onClick = {
            registering = !registering
            password = ""
            invitation = ""
            visible = false
            session.explain("")
            if (registering) session.discoverAccountOptions()
        }
    ) { Text(stringResource(if (registering) R.string.cloud_existing_account else R.string.cloud_new_account)) }
}
