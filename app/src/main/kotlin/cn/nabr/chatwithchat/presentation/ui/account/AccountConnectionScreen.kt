package cn.nabr.chatwithchat.presentation.ui.account

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudQueue
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.nabr.chatwithchat.R
import cn.nabr.chatwithchat.data.cloud.CloudChatTlsTrust
import cn.nabr.chatwithchat.presentation.common.HigActionDialog
import cn.nabr.chatwithchat.presentation.common.ProviderFieldShape
import cn.nabr.chatwithchat.presentation.common.SettingsFieldTitle
import cn.nabr.chatwithchat.presentation.common.SettingsTopAppBar
import cn.nabr.chatwithchat.presentation.common.settingsButtonColors
import cn.nabr.chatwithchat.presentation.common.settingsCanvasBackground
import cn.nabr.chatwithchat.presentation.common.settingsMaterialColors
import cn.nabr.chatwithchat.presentation.common.settingsRadioButtonColors
import cn.nabr.chatwithchat.presentation.common.settingsTextFieldColors
import cn.nabr.chatwithchat.presentation.ui.chat.MainCloudConversationHost
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun AccountConnectionScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val session = MainCloudConversationHost.forApplication(context)
    val state by session.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val colors = settingsMaterialColors()

    var originInput by remember(state.profileRevision) {
        mutableStateOf(if (state.profileInvalid) "" else state.origin)
    }
    var privateTrust by remember(state.profileRevision) {
        mutableStateOf<Boolean?>(if (state.privateTrust || state.profileInvalid) null else false)
    }
    var fingerprint by remember(state.profileRevision) { mutableStateOf("") }
    var trust by remember(state.profileRevision) { mutableStateOf<CloudChatTlsTrust?>(null) }
    var certNote by remember(state.profileRevision) { mutableStateOf("") }
    var certError by remember(state.profileRevision) { mutableStateOf(false) }
    var formError by remember(state.profileRevision) { mutableStateOf("") }
    var certificateRead by remember { mutableStateOf<Job?>(null) }
    var confirmApply by remember { mutableStateOf(false) }

    fun clearCertificate() {
        certificateRead?.cancel()
        certificateRead = null
        trust = null
        fingerprint = ""
        certNote = ""
        certError = false
    }

    val chooseCertificate = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        clearCertificate()
        if (uri == null || privateTrust != true) return@rememberLauncherForActivityResult
        certificateRead = scope.launch {
            try {
                val certificate = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { stream ->
                        val out = ByteArrayOutputStream()
                        val buffer = ByteArray(4096)
                        while (true) {
                            val size = stream.read(buffer)
                            if (size < 0) break
                            if (out.size() + size > 16 * 1024) throw IOException("Certificate too large")
                            out.write(buffer, 0, size)
                        }
                        CloudChatTlsTrust.parse(out.toByteArray())
                    } ?: throw IOException("No certificate")
                }
                if (privateTrust == true) {
                    trust = certificate
                    certNote = context.getString(R.string.cloud_certificate_read)
                    certError = false
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                certNote = context.getString(R.string.cloud_certificate_invalid)
                certError = true
            }
        }
    }

    fun applyConnection() {
        val custom = privateTrust == true
        if (session.configureOrigin(originInput, trust.takeIf { custom }, fingerprint.takeIf { custom })) {
            clearCertificate()
            onBack()
        } else {
            formError = session.state.value.note
        }
    }

    val canSave = !state.busy &&
        originInput.isNotBlank() &&
        (privateTrust == false || (privateTrust == true && trust != null && fingerprint.isNotBlank()))

    val connectionStatusText = stringResource(
        when {
            state.profileInvalid -> R.string.account_connection_invalid
            state.connected -> R.string.account_connection_connected
            else -> R.string.account_connection_disconnected
        }
    )

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .settingsCanvasBackground(),
        containerColor = Color.Transparent,
        contentColor = colors.primaryLabel,
        topBar = {
            SettingsTopAppBar(
                title = stringResource(R.string.cloud_connection),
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
            if (formError.isNotBlank()) {
                Spacer(modifier = Modifier.height(8.dp))
                AccountNoticeBanner(
                    message = formError,
                    actionLabel = stringResource(R.string.done),
                    tone = AccountNoticeTone.Error,
                    onClick = { formError = "" }
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            AccountGroupContainer {
                AccountGroupRow(
                    title = stringResource(R.string.account_connection_status),
                    leadingIcon = Icons.Outlined.CloudQueue,
                    statusText = connectionStatusText,
                    showChevron = false
                )
                AccountGroupDivider(hasLeadingIcon = true)
                AccountGroupRow(
                    title = stringResource(R.string.account_connection_cert_section),
                    leadingIcon = Icons.Outlined.VerifiedUser,
                    statusText = stringResource(
                        if (state.privateTrust) R.string.cloud_certificate_custom else R.string.cloud_certificate_system
                    ),
                    showChevron = false
                )
            }

            Spacer(modifier = Modifier.height(AccountGroupSpacing))

            AccountGroupContainer {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SettingsFieldTitle(
                        title = stringResource(R.string.cloud_address),
                        helpText = stringResource(R.string.cloud_connection_notice)
                    )
                    OutlinedTextField(
                        value = originInput,
                        onValueChange = {
                            originInput = it.take(512)
                            clearCertificate()
                            formError = ""
                        },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Uri,
                            imeAction = if (privateTrust == true) ImeAction.Next else ImeAction.Done
                        ),
                        shape = ProviderFieldShape,
                        colors = settingsTextFieldColors()
                    )
                }
            }

            Spacer(modifier = Modifier.height(AccountGroupSpacing))

            AccountGroupContainer {
                for ((index, custom) in listOf(false, true).withIndex()) {
                    if (index > 0) AccountGroupDivider(hasLeadingIcon = false)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectable(
                                selected = privateTrust == custom,
                                role = Role.RadioButton,
                                onClick = {
                                    privateTrust = custom
                                    formError = ""
                                    if (!custom) clearCertificate()
                                }
                            )
                            .heightIn(min = AccountRowMinHeight)
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        RadioButton(
                            selected = privateTrust == custom,
                            onClick = null,
                            colors = settingsRadioButtonColors()
                        )
                        Text(
                            text = stringResource(
                                if (custom) R.string.cloud_certificate_custom else R.string.cloud_certificate_system
                            ),
                            fontSize = 16.sp,
                            lineHeight = 22.sp,
                            color = colors.primaryLabel
                        )
                    }
                }
            }

            if (privateTrust == true) {
                Spacer(modifier = Modifier.height(AccountGroupSpacing))
                AccountGroupContainer {
                    AccountGroupRow(
                        title = stringResource(R.string.account_connection_cert_file),
                        leadingIcon = Icons.Outlined.UploadFile,
                        statusText = if (trust != null) stringResource(R.string.provider_key_set) else null,
                        onClick = { chooseCertificate.launch(arrayOf("*/*")) }
                    )
                    AccountGroupDivider(hasLeadingIcon = false)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (certNote.isNotBlank()) {
                            Text(
                                text = certNote,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (certError) MaterialTheme.colorScheme.error else colors.secondaryLabel
                            )
                        }
                        SettingsFieldTitle(title = stringResource(R.string.cloud_fingerprint))
                        OutlinedTextField(
                            value = fingerprint,
                            onValueChange = {
                                fingerprint = it.take(128)
                                formError = ""
                            },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                            shape = ProviderFieldShape,
                            colors = settingsTextFieldColors()
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            Button(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp),
                shape = AccountButtonShape,
                colors = settingsButtonColors(),
                enabled = canSave,
                onClick = {
                    if (state.connected) {
                        confirmApply = true
                    } else {
                        applyConnection()
                    }
                }
            ) {
                Text(stringResource(R.string.save))
            }

            Spacer(modifier = Modifier.height(28.dp))
        }
    }

    if (confirmApply) {
        HigActionDialog(
            title = stringResource(R.string.account_connection_save_confirm_title),
            message = stringResource(R.string.cloud_connection_notice),
            primaryActionLabel = stringResource(R.string.save),
            isPrimaryActionEnabled = !state.busy,
            onPrimaryAction = {
                confirmApply = false
                applyConnection()
            },
            secondaryActionLabel = stringResource(R.string.cancel),
            onSecondaryAction = { confirmApply = false },
            onDismissRequest = { confirmApply = false }
        )
    }
}
