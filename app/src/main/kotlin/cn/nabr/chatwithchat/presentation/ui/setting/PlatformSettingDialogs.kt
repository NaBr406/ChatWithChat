package cn.nabr.chatwithchat.presentation.ui.setting

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import cn.nabr.chatwithchat.R
import cn.nabr.chatwithchat.presentation.common.FullApiUrlCheckbox
import cn.nabr.chatwithchat.presentation.common.HigActionDialog
import cn.nabr.chatwithchat.presentation.common.SecretVisibilityToggle
import cn.nabr.chatwithchat.presentation.common.settingsSliderColors
import cn.nabr.chatwithchat.presentation.common.settingsTextButtonColors
import cn.nabr.chatwithchat.presentation.common.settingsTextFieldColors
import cn.nabr.chatwithchat.util.isValidUrl
import kotlin.math.roundToInt

@Composable
fun PlatformNameDialog(
    dialogState: PlatformSettingViewModel.DialogState,
    initialValue: String,
    settingViewModel: PlatformSettingViewModel
) {
    if (dialogState.isPlatformNameDialogOpen) {
        PlatformNameDialog(
            initialValue = initialValue,
            onDismissRequest = settingViewModel::closePlatformNameDialog,
            onConfirmRequest = { name ->
                settingViewModel.updatePlatformName(name)
            }
        )
    }
}

@Composable
fun APIUrlDialog(
    dialogState: PlatformSettingViewModel.DialogState,
    initialValue: String,
    settingViewModel: PlatformSettingViewModel,
    initialIsFullApiUrl: Boolean = false
) {
    if (dialogState.isApiUrlDialogOpen) {
        APIUrlDialog(
            initialValue = initialValue,
            initialIsFullApiUrl = initialIsFullApiUrl,
            onDismissRequest = settingViewModel::closeApiUrlDialog,
            onConfirmRequest = { apiUrl, isFullApiUrl ->
                settingViewModel.updateApiUrl(apiUrl, isFullApiUrl)
            }
        )
    }
}

@Composable
fun APIKeyDialog(
    dialogState: PlatformSettingViewModel.DialogState,
    settingViewModel: PlatformSettingViewModel
) {
    if (dialogState.isApiTokenDialogOpen) {
        APIKeyDialog(
            onDismissRequest = settingViewModel::closeApiTokenDialog
        ) { apiToken ->
            settingViewModel.updateApiToken(apiToken)
        }
    }
}

@Composable
fun TemperatureDialog(
    dialogState: PlatformSettingViewModel.DialogState,
    temperature: Float?,
    settingViewModel: PlatformSettingViewModel
) {
    if (dialogState.isTemperatureDialogOpen) {
        TemperatureDialog(
            temperature = temperature,
            onDismissRequest = settingViewModel::closeTemperatureDialog
        ) { temp ->
            settingViewModel.updateTemperature(temp)
        }
    }
}

@Composable
fun TopPDialog(
    dialogState: PlatformSettingViewModel.DialogState,
    topP: Float?,
    settingViewModel: PlatformSettingViewModel
) {
    if (dialogState.isTopPDialogOpen) {
        TopPDialog(
            topP = topP,
            onDismissRequest = settingViewModel::closeTopPDialog
        ) { p ->
            settingViewModel.updateTopP(p)
        }
    }
}

@Composable
fun SystemPromptDialog(
    dialogState: PlatformSettingViewModel.DialogState,
    systemPrompt: String,
    settingViewModel: PlatformSettingViewModel
) {
    if (dialogState.isSystemPromptDialogOpen) {
        SystemPromptDialog(
            prompt = systemPrompt,
            onDismissRequest = settingViewModel::closeSystemPromptDialog
        ) {
            settingViewModel.updateSystemPrompt(it)
        }
    }
}

@Composable
fun TimeoutDialog(
    dialogState: PlatformSettingViewModel.DialogState,
    timeoutSeconds: Int,
    settingViewModel: PlatformSettingViewModel
) {
    if (dialogState.isTimeoutDialogOpen) {
        TimeoutDialog(
            initialValue = timeoutSeconds,
            onDismissRequest = settingViewModel::closeTimeoutDialog,
            onConfirmRequest = settingViewModel::updateTimeout
        )
    }
}

@Composable
private fun PlatformNameDialog(
    initialValue: String,
    onDismissRequest: () -> Unit,
    onConfirmRequest: (name: String) -> Unit
) {
    var platformName by remember { mutableStateOf(initialValue) }

    HigActionDialog(
        title = stringResource(R.string.platform_name),
        message = null,
        primaryActionLabel = stringResource(R.string.confirm),
        onPrimaryAction = { onConfirmRequest(platformName) },
        onDismissRequest = onDismissRequest,
        secondaryActionLabel = stringResource(R.string.cancel),
        onSecondaryAction = onDismissRequest,
        isPrimaryActionEnabled = platformName.isNotBlank(),
        maxWidth = 380.dp
    ) {
        Spacer(modifier = Modifier.height(14.dp))
        OutlinedTextField(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(10.dp),
            colors = settingsTextFieldColors(),
            value = platformName,
            onValueChange = { platformName = it },
            label = { Text(stringResource(R.string.platform_name)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            supportingText = {
                Text(stringResource(R.string.platform_name_supporting))
            }
        )
    }
}

@Composable
private fun APIUrlDialog(
    initialValue: String,
    initialIsFullApiUrl: Boolean,
    onDismissRequest: () -> Unit,
    onConfirmRequest: (url: String, isFullApiUrl: Boolean) -> Unit
) {
    var apiUrl by remember { mutableStateOf(initialValue) }
    var isFullApiUrl by remember { mutableStateOf(initialIsFullApiUrl) }

    HigActionDialog(
        title = stringResource(R.string.api_url),
        message = stringResource(if (isFullApiUrl) R.string.use_full_api_url_supporting else R.string.api_url_cautions),
        primaryActionLabel = stringResource(R.string.confirm),
        onPrimaryAction = { onConfirmRequest(apiUrl, isFullApiUrl) },
        onDismissRequest = onDismissRequest,
        secondaryActionLabel = stringResource(R.string.cancel),
        onSecondaryAction = onDismissRequest,
        isPrimaryActionEnabled = apiUrl.isNotBlank() && apiUrl.isValidUrl() && (isFullApiUrl || apiUrl.endsWith("/")),
        maxWidth = 380.dp
    ) {
        OutlinedTextField(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 14.dp, bottom = 8.dp),
            shape = RoundedCornerShape(10.dp),
            colors = settingsTextFieldColors(),
            value = apiUrl,
            singleLine = true,
            isError = apiUrl.isValidUrl().not(),
            onValueChange = { apiUrl = it },
            label = {
                Text(stringResource(R.string.api_url))
            },
            supportingText = {
                if (apiUrl.isValidUrl().not()) {
                    Text(text = stringResource(R.string.invalid_api_url))
                }
            }
        )
        FullApiUrlCheckbox(
            checked = isFullApiUrl,
            onCheckedChange = { isFullApiUrl = it }
        )
    }
}

@Composable
private fun APIKeyDialog(
    onDismissRequest: () -> Unit,
    onConfirmRequest: (token: String) -> Unit
) {
    var token by remember { mutableStateOf("") }
    var tokenVisible by remember { mutableStateOf(false) }

    // The field always opens empty, so confirming it blank used to wipe a working key. Clearing is now
    // its own explicit button.
    HigActionDialog(
        title = stringResource(R.string.api_key),
        message = null,
        primaryActionLabel = stringResource(R.string.confirm),
        onPrimaryAction = { onConfirmRequest(token) },
        onDismissRequest = onDismissRequest,
        secondaryActionLabel = stringResource(R.string.cancel),
        onSecondaryAction = onDismissRequest,
        isPrimaryActionEnabled = token.isNotBlank(),
        maxWidth = 380.dp
    ) {
        Spacer(modifier = Modifier.height(14.dp))
        OutlinedTextField(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(10.dp),
            colors = settingsTextFieldColors(),
            value = token,
            onValueChange = { token = it },
            label = { Text(stringResource(R.string.api_key)) },
            singleLine = true,
            visualTransformation = if (tokenVisible) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = { SecretVisibilityToggle(visible = tokenVisible, onToggle = { tokenVisible = !tokenVisible }) },
            keyboardOptions = KeyboardOptions(
                autoCorrectEnabled = false,
                keyboardType = KeyboardType.Password,
                imeAction = ImeAction.Done
            )
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End
        ) {
            TextButton(
                onClick = { onConfirmRequest("") },
                colors = settingsTextButtonColors()
            ) {
                Text(stringResource(R.string.clear_token))
            }
        }
    }
}

@Composable
private fun TimeoutDialog(
    initialValue: Int,
    onDismissRequest: () -> Unit,
    onConfirmRequest: (timeoutSeconds: Int) -> Unit
) {
    var timeoutSeconds by remember { mutableStateOf(initialValue.toString()) }
    val parsedTimeout = timeoutSeconds.toIntOrNull()
    val isValidTimeout = parsedTimeout != null && parsedTimeout >= 0

    HigActionDialog(
        title = stringResource(R.string.timeout),
        message = null,
        primaryActionLabel = stringResource(R.string.confirm),
        onPrimaryAction = { onConfirmRequest(parsedTimeout!!) },
        onDismissRequest = onDismissRequest,
        secondaryActionLabel = stringResource(R.string.cancel),
        onSecondaryAction = onDismissRequest,
        isPrimaryActionEnabled = isValidTimeout,
        maxWidth = 380.dp
    ) {
        Spacer(modifier = Modifier.height(14.dp))
        OutlinedTextField(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(10.dp),
            colors = settingsTextFieldColors(),
            value = timeoutSeconds,
            onValueChange = { timeoutSeconds = it },
            label = { Text(stringResource(R.string.timeout_seconds_label)) },
            singleLine = true,
            isError = !isValidTimeout,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Number,
                imeAction = ImeAction.Done
            ),
            supportingText = {
                Text(
                    text = if (isValidTimeout) {
                        stringResource(R.string.timeout_setting_description)
                    } else {
                        stringResource(R.string.timeout_invalid)
                    }
                )
            }
        )
    }
}

@Composable
private fun TemperatureDialog(
    temperature: Float?,
    onDismissRequest: () -> Unit,
    onConfirmRequest: (temp: Float?) -> Unit
) {
    var textFieldTemperature by remember { mutableStateOf(temperature?.let { "%.1f".format(it) } ?: "") }
    var sliderTemperature by remember { mutableFloatStateOf(temperature ?: 1F) }
    var isUnset by remember { mutableStateOf(temperature == null) }

    HigActionDialog(
        title = stringResource(R.string.temperature_setting),
        message = stringResource(R.string.temperature_setting_description),
        primaryActionLabel = stringResource(R.string.confirm),
        onPrimaryAction = { onConfirmRequest(if (isUnset) null else sliderTemperature) },
        onDismissRequest = onDismissRequest,
        secondaryActionLabel = stringResource(R.string.cancel),
        onSecondaryAction = onDismissRequest,
        maxWidth = 380.dp
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            OutlinedTextField(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 14.dp, bottom = 8.dp),
                shape = RoundedCornerShape(10.dp),
                colors = settingsTextFieldColors(),
                value = textFieldTemperature,
                onValueChange = { t ->
                    textFieldTemperature = t
                    if (t.isBlank()) {
                        isUnset = true
                    } else {
                        val converted = t.toFloatOrNull()
                        converted?.let {
                            sliderTemperature = it.coerceIn(0F, 2F)
                            isUnset = false
                        }
                    }
                },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                label = {
                    Text(stringResource(R.string.temperature))
                },
                placeholder = {
                    Text(stringResource(R.string.not_set))
                }
            )
            Slider(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                value = sliderTemperature,
                valueRange = 0F..2F,
                steps = 19,
                enabled = !isUnset,
                colors = settingsSliderColors(),
                onValueChange = { t ->
                    val rounded = (t * 10).roundToInt() / 10F
                    sliderTemperature = rounded
                    textFieldTemperature = "%.1f".format(rounded)
                    isUnset = false
                }
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(
                    onClick = {
                        textFieldTemperature = ""
                        isUnset = true
                    },
                    colors = settingsTextButtonColors()
                ) {
                    Text(stringResource(R.string.reset))
                }
            }
        }
    }
}

@Composable
private fun TopPDialog(
    topP: Float?,
    onDismissRequest: () -> Unit,
    onConfirmRequest: (topP: Float?) -> Unit
) {
    var textFieldTopP by remember { mutableStateOf(topP?.let { "%.1f".format(it) } ?: "") }
    var sliderTopP by remember { mutableFloatStateOf(topP ?: 1F) }
    var isUnset by remember { mutableStateOf(topP == null) }

    HigActionDialog(
        title = stringResource(R.string.top_p_setting),
        message = stringResource(R.string.top_p_setting_description),
        primaryActionLabel = stringResource(R.string.confirm),
        onPrimaryAction = { onConfirmRequest(if (isUnset) null else sliderTopP) },
        onDismissRequest = onDismissRequest,
        secondaryActionLabel = stringResource(R.string.cancel),
        onSecondaryAction = onDismissRequest,
        maxWidth = 380.dp
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            OutlinedTextField(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 14.dp, bottom = 8.dp),
                shape = RoundedCornerShape(10.dp),
                colors = settingsTextFieldColors(),
                value = textFieldTopP,
                onValueChange = { p ->
                    textFieldTopP = p
                    if (p.isBlank()) {
                        isUnset = true
                    } else {
                        p.toFloatOrNull()?.let {
                            val rounded = (it.coerceIn(0.1F, 1F) * 10).roundToInt() / 10F
                            sliderTopP = rounded
                            isUnset = false
                        }
                    }
                },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                label = {
                    Text(stringResource(R.string.top_p))
                },
                placeholder = {
                    Text(stringResource(R.string.not_set))
                }
            )
            Slider(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                value = sliderTopP,
                valueRange = 0.1F..1F,
                steps = 8,
                enabled = !isUnset,
                colors = settingsSliderColors(),
                onValueChange = { t ->
                    val rounded = (t * 10).roundToInt() / 10F
                    sliderTopP = rounded
                    textFieldTopP = "%.1f".format(rounded)
                    isUnset = false
                }
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(
                    onClick = {
                        textFieldTopP = ""
                        isUnset = true
                    },
                    colors = settingsTextButtonColors()
                ) {
                    Text(stringResource(R.string.reset))
                }
            }
        }
    }
}

@Composable
private fun SystemPromptDialog(
    prompt: String,
    onDismissRequest: () -> Unit,
    onConfirmRequest: (text: String) -> Unit
) {
    var textFieldPrompt by remember { mutableStateOf(prompt) }

    HigActionDialog(
        title = stringResource(R.string.system_prompt_setting),
        message = stringResource(R.string.system_prompt_description),
        primaryActionLabel = stringResource(R.string.confirm),
        onPrimaryAction = { onConfirmRequest(textFieldPrompt) },
        onDismissRequest = onDismissRequest,
        secondaryActionLabel = stringResource(R.string.cancel),
        onSecondaryAction = onDismissRequest,
        maxWidth = 420.dp
    ) {
        OutlinedTextField(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 14.dp),
            shape = RoundedCornerShape(10.dp),
            colors = settingsTextFieldColors(),
            value = textFieldPrompt,
            onValueChange = { textFieldPrompt = it },
            minLines = 3,
            maxLines = 8,
            label = {
                Text(stringResource(R.string.system_prompt))
            }
        )
    }
}

@Composable
fun DeletePlatformDialog(
    dialogState: PlatformSettingViewModel.DialogState,
    settingViewModel: PlatformSettingViewModel
) {
    if (dialogState.isDeleteDialogOpen) {
        DeletePlatformDialog(
            onDismissRequest = settingViewModel::closeDeleteDialog,
            onConfirmRequest = settingViewModel::deletePlatform
        )
    }
}

@Composable
private fun DeletePlatformDialog(
    onDismissRequest: () -> Unit,
    onConfirmRequest: () -> Unit
) {
    HigActionDialog(
        title = stringResource(R.string.delete_platform),
        message = stringResource(R.string.delete_platform_confirmation),
        primaryActionLabel = stringResource(R.string.delete),
        primaryActionColor = MaterialTheme.colorScheme.error,
        onPrimaryAction = onConfirmRequest,
        onDismissRequest = onDismissRequest,
        secondaryActionLabel = stringResource(R.string.cancel),
        onSecondaryAction = onDismissRequest
    )
}
