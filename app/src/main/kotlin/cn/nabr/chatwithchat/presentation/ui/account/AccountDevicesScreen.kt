package cn.nabr.chatwithchat.presentation.ui.account

import androidx.compose.foundation.background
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.nabr.chatwithchat.R
import cn.nabr.chatwithchat.data.cloud.CloudDeviceInfo
import cn.nabr.chatwithchat.presentation.common.HigActionDialog
import cn.nabr.chatwithchat.presentation.common.SettingsTopAppBar
import cn.nabr.chatwithchat.presentation.common.settingsButtonColors
import cn.nabr.chatwithchat.presentation.common.settingsCanvasBackground
import cn.nabr.chatwithchat.presentation.common.settingsMaterialColors
import cn.nabr.chatwithchat.presentation.ui.chat.MainCloudConversationHost
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
internal fun AccountDevicesScreen(onBack: () -> Unit) {
    val session = MainCloudConversationHost.forApplication(LocalContext.current)
    val state by session.state.collectAsStateWithLifecycle()
    var selected by remember(state.accountEpoch, state.devices) { mutableStateOf<CloudDeviceInfo?>(null) }
    var lastNote by remember(state.accountEpoch) { mutableStateOf(state.note) }
    var errorNote by remember(state.accountEpoch) { mutableStateOf("") }

    LaunchedEffect(state.connected) {
        if (!state.connected) onBack()
    }
    LaunchedEffect(state.accountEpoch) {
        if (state.connected && state.devicesAvailable) {
            session.refreshDevices()
        }
    }
    LaunchedEffect(state.note, state.busy) {
        if (state.busy) errorNote = ""
        if (state.note != lastNote) errorNote = state.note
        lastNote = state.note
    }

    val colors = settingsMaterialColors()
    val devices = state.devices

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .settingsCanvasBackground(),
        containerColor = Color.Transparent,
        contentColor = colors.primaryLabel,
        topBar = {
            SettingsTopAppBar(
                title = stringResource(R.string.cloud_devices),
                onNavigationClick = onBack,
                actions = {
                    AccountTopBarRefreshAction(
                        busy = state.busy,
                        onRefresh = session::refreshDevices
                    )
                }
            )
        }
    ) { padding ->
        when {
            devices == null && state.busy -> {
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
            devices == null -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .padding(horizontal = 32.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = errorNote.ifBlank { stringResource(R.string.account_devices_load_failed) },
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.secondaryLabel,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Button(
                        onClick = session::refreshDevices,
                        enabled = !state.busy,
                        shape = AccountButtonShape,
                        colors = settingsButtonColors(),
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text(stringResource(R.string.retry))
                    }
                }
            }
            devices.isEmpty() -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .padding(horizontal = 32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stringResource(R.string.cloud_no_devices),
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.secondaryLabel,
                        textAlign = TextAlign.Center
                    )
                }
            }
            else -> {
                val sorted = remember(devices) {
                    devices.sortedWith(compareByDescending<CloudDeviceInfo> { it.current }.thenByDescending { it.createdAt })
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(padding)
                        .consumeWindowInsets(padding)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp)
                ) {
                    if (errorNote.isNotBlank()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        AccountNoticeBanner(
                            message = errorNote,
                            actionLabel = stringResource(R.string.retry),
                            tone = AccountNoticeTone.Error,
                            onClick = session::refreshDevices
                        )
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    AccountGroupContainer {
                        sorted.forEachIndexed { index, device ->
                            if (index > 0) AccountGroupDivider(hasLeadingIcon = true)
                            DeviceRow(
                                device = device,
                                enabled = !state.busy,
                                onRevokeClick = { selected = device }
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(28.dp))
                }
            }
        }
    }

    selected?.let { device ->
        HigActionDialog(
            title = stringResource(R.string.cloud_revoke_device),
            message = listOfNotNull(
                device.name,
                stringResource(R.string.cloud_revoke_notice, device.formattedLoginTime())
            ).joinToString("\n"),
            primaryActionLabel = stringResource(R.string.cloud_sign_out),
            primaryActionColor = MaterialTheme.colorScheme.error,
            isPrimaryActionEnabled = !state.busy,
            onPrimaryAction = {
                selected = null
                session.revokeDevice(device)
            },
            secondaryActionLabel = stringResource(R.string.cancel),
            onSecondaryAction = { selected = null },
            onDismissRequest = { selected = null }
        )
    }
}

@Composable
private fun DeviceRow(
    device: CloudDeviceInfo,
    enabled: Boolean,
    onRevokeClick: () -> Unit
) {
    val colors = settingsMaterialColors()
    val title = device.name?.takeIf { it.isNotBlank() } ?: stringResource(R.string.account_device_unknown)
    val loginTime = stringResource(R.string.cloud_login_time, device.formattedLoginTime())

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 64.dp)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier.size(24.dp),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Outlined.Devices,
                contentDescription = null,
                modifier = Modifier.size(22.dp),
                tint = colors.primaryLabel
            )
        }
        Spacer(modifier = Modifier.width(14.dp))
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = title,
                    modifier = Modifier.weight(1f, fill = false),
                    fontSize = 16.sp,
                    lineHeight = 22.sp,
                    fontWeight = FontWeight.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = colors.primaryLabel
                )
                if (device.current) {
                    Text(
                        text = stringResource(R.string.account_device_current_badge),
                        fontSize = 11.sp,
                        lineHeight = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = colors.secondaryLabel,
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(colors.controlFill.copy(alpha = 0.55f))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
            Text(
                text = loginTime,
                fontSize = 13.sp,
                lineHeight = 18.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = colors.secondaryLabel
            )
        }
        if (!device.current) {
            Spacer(modifier = Modifier.width(8.dp))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(enabled = enabled, role = Role.Button, onClick = onRevokeClick)
                    .defaultMinSize(minHeight = 44.dp)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = stringResource(R.string.account_device_sign_out),
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    color = if (enabled) MaterialTheme.colorScheme.error else colors.tertiaryLabel
                )
            }
        }
    }
}

private fun CloudDeviceInfo.formattedLoginTime(): String = DateTimeFormatter
    .ofLocalizedDateTime(FormatStyle.MEDIUM)
    .withZone(ZoneId.systemDefault())
    .format(Instant.parse(createdAt))
