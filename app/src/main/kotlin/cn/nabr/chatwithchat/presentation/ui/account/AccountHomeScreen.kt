package cn.nabr.chatwithchat.presentation.ui.account

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.CloudSync
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material3.Icon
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.nabr.chatwithchat.R
import cn.nabr.chatwithchat.presentation.common.HigActionDialog
import cn.nabr.chatwithchat.presentation.common.SettingsTopAppBar
import cn.nabr.chatwithchat.presentation.common.settingsCanvasBackground
import cn.nabr.chatwithchat.presentation.common.settingsMaterialColors
import cn.nabr.chatwithchat.presentation.common.settingsTextButtonColors
import cn.nabr.chatwithchat.presentation.ui.chat.MainCloudConversation
import cn.nabr.chatwithchat.presentation.ui.chat.MainCloudConversationHost
import cn.nabr.chatwithchat.presentation.ui.chat.MainCloudState
import cn.nabr.chatwithchat.presentation.ui.main.AccountLoginForm
import cn.nabr.chatwithchat.presentation.ui.main.AccountLogoutDialog
import cn.nabr.chatwithchat.presentation.ui.main.AccountRestoreActions
import cn.nabr.chatwithchat.presentation.ui.setting.accountMemoryStatus

@Composable
internal fun AccountHomeScreen(
    onBack: () -> Unit,
    onSignedIn: () -> Unit,
    onOpenProfile: () -> Unit,
    onOpenDevices: () -> Unit,
    onOpenSecurity: () -> Unit,
    onOpenSync: () -> Unit,
    onOpenMemory: () -> Unit,
    onOpenConnection: () -> Unit
) {
    val session = MainCloudConversationHost.forApplication(LocalContext.current)
    val state by session.state.collectAsStateWithLifecycle()
    AccountHomeScreenContent(
        state = state,
        session = session,
        onBack = onBack,
        onSignedIn = onSignedIn,
        onOpenProfile = onOpenProfile,
        onOpenDevices = onOpenDevices,
        onOpenSecurity = onOpenSecurity,
        onOpenSync = onOpenSync,
        onOpenMemory = onOpenMemory,
        onOpenConnection = onOpenConnection
    )
}

@Composable
internal fun AccountHomeScreenContent(
    state: MainCloudState,
    session: MainCloudConversation,
    onBack: () -> Unit,
    onSignedIn: () -> Unit,
    onOpenProfile: () -> Unit,
    onOpenDevices: () -> Unit,
    onOpenSecurity: () -> Unit,
    onOpenSync: () -> Unit,
    onOpenMemory: () -> Unit,
    onOpenConnection: () -> Unit
) {
    var loginRequested by remember(state.profileRevision) { mutableStateOf(false) }
    var confirmLogout by remember(state.accountEpoch) { mutableStateOf(false) }
    var confirmSwitch by remember(state.accountEpoch) { mutableStateOf(false) }
    var switchAccount by remember(state.accountEpoch) { mutableStateOf(false) }
    var showMigrationDetail by remember(state.accountEpoch) { mutableStateOf(false) }
    var showErrorDetail by remember(state.accountEpoch) { mutableStateOf(false) }

    // Notes are shared across chat and settings. Ignore any note already present on entry.
    var lastNote by remember(state.accountEpoch) { mutableStateOf(state.note) }
    var pageError by remember(state.accountEpoch) { mutableStateOf("") }
    LaunchedEffect(state.note, state.busy) {
        if (state.busy) pageError = ""
        if (state.note != lastNote) pageError = state.note
        lastNote = state.note
    }

    LaunchedEffect(state.connected, loginRequested) {
        if (loginRequested && state.connected) {
            loginRequested = false
            onSignedIn()
        }
    }

    LaunchedEffect(state.accountEpoch, state.connected, state.avatarEditable) {
        if (state.connected && state.avatarEditable) session.refreshAvatar()
    }

    LaunchedEffect(state.connected, state.accountEpoch, state.devicesAvailable) {
        if (state.connected && state.devicesAvailable && state.devices == null) {
            session.prefetchDevices()
        }
    }

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .settingsCanvasBackground(),
        containerColor = Color.Transparent,
        contentColor = settingsMaterialColors().primaryLabel,
        topBar = {
            SettingsTopAppBar(
                title = stringResource(R.string.cloud_account),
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
            if (state.connected) {
                SignedInAccountHomeBody(
                    state = state,
                    pageError = pageError,
                    onOpenProfile = onOpenProfile,
                    onOpenDevices = onOpenDevices,
                    onOpenSecurity = onOpenSecurity,
                    onSwitchAccount = { confirmSwitch = true },
                    onOpenSync = onOpenSync,
                    onOpenMemory = onOpenMemory,
                    onOpenConnection = onOpenConnection,
                    onSignOut = { confirmLogout = true },
                    onOpenMigrationDetail = { showMigrationDetail = true },
                    onOpenErrorDetail = { showErrorDetail = true }
                )
            } else {
                SignedOutAccountBody(
                    state = state,
                    session = session,
                    switchAccount = switchAccount,
                    onSwitchAccount = { switchAccount = true },
                    onSubmitting = { loginRequested = true },
                    onConfirmLogout = { confirmLogout = true },
                    onOpenConnection = onOpenConnection
                )
            }
            Spacer(modifier = Modifier.height(28.dp))
        }
    }

    if (confirmLogout) {
        AccountLogoutDialog(state, session) { confirmLogout = false }
    }

    if (confirmSwitch) {
        HigActionDialog(
            title = stringResource(R.string.account_switch_title),
            message = stringResource(R.string.account_switch_notice),
            primaryActionLabel = stringResource(R.string.account_switch_confirm),
            isPrimaryActionEnabled = !state.busy,
            onPrimaryAction = {
                confirmSwitch = false
                session.disconnect()
            },
            secondaryActionLabel = stringResource(R.string.cancel),
            onSecondaryAction = { confirmSwitch = false },
            onDismissRequest = { confirmSwitch = false }
        )
    }

    if (showMigrationDetail && state.legacyPending) {
        val statusLine = stringResource(
            if (state.legacyRetrying) {
                R.string.account_migration_status_retrying
            } else {
                R.string.account_migration_status_waiting
            }
        )
        HigActionDialog(
            title = stringResource(R.string.account_migration_detail_title),
            message = stringResource(R.string.account_migration_detail_body),
            detail = statusLine,
            primaryActionLabel = stringResource(R.string.account_retry_now),
            isPrimaryActionEnabled = !state.legacyRetrying,
            onPrimaryAction = {
                showMigrationDetail = false
                session.retryLegacyMigration()
            },
            secondaryActionLabel = stringResource(R.string.cancel),
            onSecondaryAction = { showMigrationDetail = false },
            onDismissRequest = { showMigrationDetail = false }
        )
    }

    if (showErrorDetail && pageError.isNotBlank()) {
        HigActionDialog(
            title = stringResource(R.string.account_notice_error_title),
            message = pageError,
            primaryActionLabel = stringResource(R.string.done),
            onPrimaryAction = {
                showErrorDetail = false
                pageError = ""
            },
            onDismissRequest = { showErrorDetail = false }
        )
    }
}

@Composable
private fun SignedInAccountHomeBody(
    state: MainCloudState,
    pageError: String,
    onOpenProfile: () -> Unit,
    onOpenDevices: () -> Unit,
    onOpenSecurity: () -> Unit,
    onSwitchAccount: () -> Unit,
    onOpenSync: () -> Unit,
    onOpenMemory: () -> Unit,
    onOpenConnection: () -> Unit,
    onSignOut: () -> Unit,
    onOpenMigrationDetail: () -> Unit,
    onOpenErrorDetail: () -> Unit
) {
    val displayName = state.resolvedDisplayName()
    val hasMemoryEntry = state.accountRecallAvailable || "observer" in state.nativeMemoryRoles

    Spacer(modifier = Modifier.height(6.dp))
    AccountIdentityHeader(
        displayName = displayName,
        email = state.accountEmail,
        avatarPng = state.avatarPng,
        onClick = onOpenProfile
    )

    if (state.legacyPending && !state.legacyRetrying) {
        Spacer(modifier = Modifier.height(10.dp))
        AccountNoticeBanner(
            message = stringResource(R.string.account_migration_banner),
            actionLabel = stringResource(R.string.account_view_details),
            tone = AccountNoticeTone.Warning,
            onClick = onOpenMigrationDetail
        )
    } else if (pageError.isNotBlank()) {
        Spacer(modifier = Modifier.height(10.dp))
        AccountNoticeBanner(
            message = stringResource(R.string.account_notice_error_banner),
            actionLabel = stringResource(R.string.account_view_details),
            tone = AccountNoticeTone.Error,
            onClick = onOpenErrorDetail
        )
    }

    Spacer(modifier = Modifier.height(18.dp))

    // First group: Signed-in devices, Account security, Switch account
    AccountGroupContainer {
        if (state.devicesAvailable) {
            val deviceCountText = state.devices?.let {
                stringResource(R.string.account_devices_count, it.size)
            }
            AccountGroupRow(
                title = stringResource(R.string.cloud_devices),
                leadingIcon = Icons.Outlined.Devices,
                statusText = deviceCountText,
                onClick = onOpenDevices
            )
            AccountGroupDivider(hasLeadingIcon = true)
        }
        AccountGroupRow(
            title = stringResource(R.string.account_security),
            leadingIcon = Icons.Outlined.Shield,
            onClick = onOpenSecurity
        )
        AccountGroupDivider(hasLeadingIcon = true)
        AccountGroupRow(
            title = stringResource(R.string.account_switch_confirm),
            leadingIcon = Icons.Outlined.SwapHoriz,
            enabled = !state.busy,
            onClick = onSwitchAccount
        )
    }

    Spacer(modifier = Modifier.height(AccountGroupSpacing))

    // Second group: Cloud sync, Account memory, Connection settings
    AccountGroupContainer {
        AccountGroupRow(
            title = stringResource(R.string.account_cloud_sync),
            leadingIcon = Icons.Outlined.CloudSync,
            statusText = stringResource(state.syncStatusLabelRes()),
            onClick = onOpenSync
        )
        if (hasMemoryEntry) {
            AccountGroupDivider(hasLeadingIcon = true)
            AccountGroupRow(
                title = stringResource(R.string.cloud_account_memory),
                leadingIcon = Icons.Outlined.Psychology,
                statusText = stringResource(state.accountMemoryStatus()),
                onClick = onOpenMemory
            )
        }
        AccountGroupDivider(hasLeadingIcon = true)
        AccountGroupRow(
            title = stringResource(R.string.cloud_connection),
            leadingIcon = Icons.Outlined.Link,
            enabled = !state.busy,
            onClick = onOpenConnection
        )
    }

    Spacer(modifier = Modifier.height(AccountGroupSpacing))

    AccountDestructiveCard(
        text = stringResource(R.string.cloud_sign_out),
        enabled = !state.busy,
        onClick = onSignOut
    )
}

@Composable
private fun AccountIdentityHeader(
    displayName: String,
    email: String?,
    avatarPng: ByteArray?,
    onClick: () -> Unit
) {
    val colors = settingsMaterialColors()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AccountAvatar(displayName = displayName, size = 64.dp, png = avatarPng)
        Spacer(modifier = Modifier.width(16.dp))
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = displayName,
                fontSize = 24.sp,
                lineHeight = 30.sp,
                fontWeight = FontWeight.Medium,
                color = colors.primaryLabel,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!email.isNullOrBlank()) {
                Text(
                    text = email,
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    color = colors.secondaryLabel,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Spacer(modifier = Modifier.width(8.dp))
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = stringResource(R.string.account_profile),
            modifier = Modifier.size(20.dp),
            tint = colors.tertiaryLabel
        )
    }
}

@Composable
private fun SignedOutAccountBody(
    state: MainCloudState,
    session: MainCloudConversation,
    switchAccount: Boolean,
    onSwitchAccount: () -> Unit,
    onSubmitting: () -> Unit,
    onConfirmLogout: () -> Unit,
    onOpenConnection: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        when {
            state.profileInvalid -> {
                AccountNoticeBanner(
                    message = stringResource(R.string.cloud_invalid_profile),
                    actionLabel = stringResource(R.string.cloud_connection),
                    tone = AccountNoticeTone.Error,
                    onClick = onOpenConnection
                )
            }
            state.restorePending && !switchAccount -> {
                AccountRestoreActions(
                    state = state,
                    retry = {
                        onSubmitting()
                        session.restoreSavedSession()
                    },
                    logout = onConfirmLogout
                )
                TextButton(
                    onClick = onSwitchAccount,
                    enabled = !state.busy,
                    colors = settingsTextButtonColors()
                ) {
                    Text(stringResource(R.string.cloud_switch_account))
                }
            }
            else -> AccountLoginForm(state, session, onSubmitting)
        }

        Spacer(modifier = Modifier.height(4.dp))

        AccountGroupContainer {
            AccountGroupRow(
                title = stringResource(R.string.cloud_connection),
                leadingIcon = Icons.Outlined.Link,
                enabled = !state.busy,
                onClick = onOpenConnection
            )
        }
    }
}
