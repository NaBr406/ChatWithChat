package cn.nabr.chatwithchat.presentation.ui.setting

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.defaultMinSize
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
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.nabr.chatwithchat.R
import cn.nabr.chatwithchat.presentation.common.SettingsFieldTitle
import cn.nabr.chatwithchat.presentation.common.SettingsMaterialGroup
import cn.nabr.chatwithchat.presentation.common.SettingsTopAppBar
import cn.nabr.chatwithchat.presentation.common.settingsButtonColors
import cn.nabr.chatwithchat.presentation.common.settingsCanvasBackground
import cn.nabr.chatwithchat.presentation.common.settingsMaterialColors
import cn.nabr.chatwithchat.presentation.common.settingsTextFieldColors
import cn.nabr.chatwithchat.presentation.ui.chat.StickerAssetPreview

private val StickerFieldShape = RoundedCornerShape(10.dp)

@Composable
fun EditStickerScreen(
    stickerId: String,
    stickerLibraryViewModel: StickerLibraryViewModel,
    onNavigationClick: () -> Unit
) {
    val uiState by stickerLibraryViewModel.uiState.collectAsStateWithLifecycle()
    val sticker = uiState.customStickers.firstOrNull { item -> item.stickerId == stickerId }
    val materialColors = settingsMaterialColors()

    var title by remember(sticker?.stickerId, sticker?.updatedAt) {
        mutableStateOf(sticker?.title.orEmpty())
    }
    var altText by remember(sticker?.stickerId, sticker?.updatedAt) {
        mutableStateOf(sticker?.altText.orEmpty())
    }
    var tagsText by remember(sticker?.stickerId, sticker?.updatedAt) {
        mutableStateOf(sticker?.tags?.joinToString(", ").orEmpty())
    }
    var isSaving by remember { mutableStateOf(false) }
    var saveFailed by remember { mutableStateOf(false) }

    val tags = remember(tagsText) {
        tagsText.split(',', '，', ';', '；', '、')
            .map(String::trim)
            .filter(String::isNotBlank)
            .distinct()
            .take(12)
    }

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .settingsCanvasBackground(),
        topBar = {
            SettingsTopAppBar(
                title = stringResource(R.string.sticker_library_edit),
                onNavigationClick = onNavigationClick,
                navigationEnabled = !isSaving
            )
        },
        containerColor = Color.Transparent
    ) { innerPadding ->
        if (sticker == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = stringResource(R.string.sticker_unavailable),
                    style = MaterialTheme.typography.bodyMedium,
                    color = materialColors.secondaryLabel
                )
            }
            return@Scaffold
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
                .imePadding()
                .padding(horizontal = 16.dp)
        ) {
            Spacer(modifier = Modifier.height(12.dp))

            SettingsMaterialGroup {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 20.dp),
                    contentAlignment = Alignment.Center
                ) {
                    StickerAssetPreview(
                        assetKey = sticker.asset.assetKey,
                        altText = sticker.altText,
                        mediaKind = sticker.asset.mediaKind,
                        assetResolver = stickerLibraryViewModel,
                        size = 104.dp
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            SettingsMaterialGroup {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Column {
                        SettingsFieldTitle(title = stringResource(R.string.sticker_title))
                        OutlinedTextField(
                            modifier = Modifier.fillMaxWidth(),
                            value = title,
                            onValueChange = { value ->
                                title = value.take(80)
                                saveFailed = false
                            },
                            enabled = !isSaving,
                            singleLine = true,
                            shape = StickerFieldShape,
                            colors = settingsTextFieldColors()
                        )
                    }

                    Column {
                        SettingsFieldTitle(title = stringResource(R.string.sticker_alt_text))
                        OutlinedTextField(
                            modifier = Modifier.fillMaxWidth(),
                            value = altText,
                            onValueChange = { value ->
                                altText = value.take(160)
                                saveFailed = false
                            },
                            enabled = !isSaving,
                            minLines = 2,
                            maxLines = 4,
                            shape = StickerFieldShape,
                            colors = settingsTextFieldColors()
                        )
                    }

                    Column {
                        SettingsFieldTitle(
                            title = stringResource(R.string.sticker_tags),
                            helpText = stringResource(R.string.sticker_tags_supporting)
                        )
                        OutlinedTextField(
                            modifier = Modifier.fillMaxWidth(),
                            value = tagsText,
                            onValueChange = { value ->
                                tagsText = value.take(384)
                                saveFailed = false
                            },
                            enabled = !isSaving,
                            minLines = 1,
                            maxLines = 2,
                            shape = StickerFieldShape,
                            colors = settingsTextFieldColors()
                        )
                    }
                }
            }

            if (saveFailed) {
                Spacer(modifier = Modifier.height(12.dp))
                SettingsMaterialGroup {
                    Text(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        text = stringResource(R.string.sticker_library_update_failed),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }

            Spacer(modifier = Modifier.height(24.dp))

            Button(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp),
                enabled = !isSaving && title.isNotBlank() && altText.isNotBlank(),
                shape = StickerFieldShape,
                colors = settingsButtonColors(),
                onClick = {
                    isSaving = true
                    saveFailed = false
                    stickerLibraryViewModel.updateCustomItem(
                        stickerId = sticker.stickerId,
                        title = title,
                        altText = altText,
                        tags = tags,
                        onFinished = { updated ->
                            isSaving = false
                            if (updated) {
                                onNavigationClick()
                            } else {
                                saveFailed = true
                            }
                        }
                    )
                }
            ) {
                if (isSaving) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = materialColors.canvas
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                }
                Text(stringResource(R.string.sticker_save))
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}
