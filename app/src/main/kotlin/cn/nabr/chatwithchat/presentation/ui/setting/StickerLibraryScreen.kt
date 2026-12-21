package cn.nabr.chatwithchat.presentation.ui.setting

import android.content.ActivityNotFoundException
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import cn.nabr.chatwithchat.R
import cn.nabr.chatwithchat.data.sticker.StickerCatalogItem
import cn.nabr.chatwithchat.presentation.common.AppleYellow
import cn.nabr.chatwithchat.presentation.common.HigActionDialog
import cn.nabr.chatwithchat.presentation.common.OverflowMenuButton
import cn.nabr.chatwithchat.presentation.common.OverflowMenuDivider
import cn.nabr.chatwithchat.presentation.common.OverflowMenuItem
import cn.nabr.chatwithchat.presentation.common.SettingsHelpTooltipIcon
import cn.nabr.chatwithchat.presentation.common.SettingsMaterialGroup
import cn.nabr.chatwithchat.presentation.common.SettingsTopAppBar
import cn.nabr.chatwithchat.presentation.common.settingsCanvasBackground
import cn.nabr.chatwithchat.presentation.common.settingsMaterialColors
import cn.nabr.chatwithchat.presentation.common.settingsSwitchColors
import cn.nabr.chatwithchat.presentation.common.settingsTextButtonColors
import cn.nabr.chatwithchat.presentation.ui.chat.StickerAssetPreview

@Composable
fun StickerLibraryScreen(
    onNavigationClick: () -> Unit,
    onEditStickerClick: (String) -> Unit = {},
    modifier: Modifier = Modifier,
    stickerLibraryViewModel: StickerLibraryViewModel = hiltViewModel()
) {
    val uiState by stickerLibraryViewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val backdrop = rememberLayerBackdrop()
    val snackbarHostState = remember { SnackbarHostState() }
    var deletingStickerId by remember { mutableStateOf<String?>(null) }
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia()
    ) { uris ->
        stickerLibraryViewModel.importStaticImages(uris)
    }
    val fallbackImagePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetMultipleContents()
    ) { uris ->
        stickerLibraryViewModel.importStaticImages(uris)
    }
    val launchImagePicker = {
        try {
            photoPickerLauncher.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
            )
        } catch (_: ActivityNotFoundException) {
            try {
                fallbackImagePickerLauncher.launch("image/*")
            } catch (_: ActivityNotFoundException) {
                Toast.makeText(context, context.getString(R.string.sticker_import_failed_generic), Toast.LENGTH_SHORT).show()
            }
        }
    }

    val metadataSavedText = stringResource(R.string.sticker_library_saved)
    val itemDeletedText = stringResource(R.string.sticker_library_deleted)
    val updateFailedText = stringResource(R.string.sticker_library_update_failed)
    val catalogUnavailableText = stringResource(R.string.sticker_library_catalog_unavailable)

    LaunchedEffect(stickerLibraryViewModel, context) {
        stickerLibraryViewModel.events.collect { event ->
            when (event) {
                is StickerLibraryViewModel.Event.ImportFinished -> {
                    val message = buildList {
                        if (event.importedCount > 0) {
                            add(context.getString(R.string.sticker_library_import_summary, event.importedCount))
                        }
                        if (event.rejectedCount > 0) {
                            add(context.getString(R.string.sticker_library_import_failed, event.rejectedCount))
                        }
                    }.joinToString(separator = " · ")
                    if (message.isNotBlank()) snackbarHostState.showSnackbar(message)
                }

                StickerLibraryViewModel.Event.MetadataUpdated -> {
                    snackbarHostState.showSnackbar(metadataSavedText)
                }

                StickerLibraryViewModel.Event.ItemDeleted -> {
                    deletingStickerId = null
                    snackbarHostState.showSnackbar(itemDeletedText)
                }

                StickerLibraryViewModel.Event.MutationFailed -> {
                    snackbarHostState.showSnackbar(updateFailedText)
                }

                StickerLibraryViewModel.Event.CatalogUnavailable -> {
                    snackbarHostState.showSnackbar(catalogUnavailableText)
                }
            }
        }
    }

    val deletingSticker = uiState.customStickers.firstOrNull { item -> item.stickerId == deletingStickerId }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            SettingsTopAppBar(
                title = stringResource(R.string.sticker_library),
                onNavigationClick = onNavigationClick
            )
        },
        floatingActionButton = {
            if (!uiState.isImporting) {
                SettingsGlassFab(
                    backdrop = backdrop,
                    label = stringResource(R.string.sticker_library_add),
                    icon = {
                        Icon(
                            imageVector = ImageVector.vectorResource(R.drawable.ic_settings_add),
                            contentDescription = null
                        )
                    },
                    onClick = launchImagePicker
                )
            }
        },
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        containerColor = Color.Transparent
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .layerBackdrop(backdrop)
                .settingsCanvasBackground()
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .consumeWindowInsets(innerPadding),
                contentPadding = PaddingValues(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 88.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item(key = "automatic-sticker-replies") {
                    StickerAutomaticRepliesItem(
                        enabled = uiState.automaticStickerRepliesEnabled,
                        onEnabledChange = stickerLibraryViewModel::updateAutomaticStickerRepliesEnabled
                    )
                }

                item(key = "custom-heading") {
                    SettingsSectionHeading(
                        title = stringResource(R.string.sticker_library_my_stickers),
                        topPadding = 20.dp,
                        bottomPadding = 8.dp
                    )
                }

                if (uiState.isImporting) {
                    item(key = "import-progress") {
                        StickerImportProgress(
                            completed = uiState.importProgress,
                            total = uiState.importTotal
                        )
                    }
                }

                when {
                    uiState.isCatalogLoading -> {
                        item(key = "catalog-loading") {
                            StickerLibraryLoadingState()
                        }
                    }

                    uiState.customStickers.isEmpty() -> {
                        item(key = "custom-empty") {
                            StickerLibraryEmptyState(
                                isUnavailable = uiState.isCatalogUnavailable,
                                onRetryClick = stickerLibraryViewModel::retryLoadCatalog
                            )
                        }
                    }

                    else -> {
                        items(uiState.customStickers, key = StickerCatalogItem::stickerId) { sticker ->
                            StickerCatalogRow(
                                sticker = sticker,
                                assetResolver = stickerLibraryViewModel,
                                onEnabledChange = { enabled ->
                                    stickerLibraryViewModel.setCustomItemEnabled(sticker.stickerId, enabled)
                                },
                                onEditClick = { onEditStickerClick(sticker.stickerId) },
                                onDeleteClick = { deletingStickerId = sticker.stickerId }
                            )
                        }
                    }
                }

                if (uiState.builtInStickers.isNotEmpty()) {
                    item(key = "builtin-heading") {
                        SettingsSectionHeading(
                            title = stringResource(R.string.sticker_library_builtin_stickers),
                            topPadding = 20.dp,
                            bottomPadding = 8.dp
                        )
                    }
                    items(uiState.builtInStickers, key = StickerCatalogItem::stickerId) { sticker ->
                        StickerCatalogRow(
                            sticker = sticker,
                            assetResolver = stickerLibraryViewModel,
                            onEnabledChange = {},
                            onEditClick = {},
                            onDeleteClick = {}
                        )
                    }
                }
            }
        }
    }

    deletingSticker?.let { sticker ->
        HigActionDialog(
            title = stringResource(R.string.sticker_library_delete),
            message = stringResource(R.string.sticker_library_delete_confirmation, sticker.title),
            primaryActionLabel = stringResource(R.string.delete),
            primaryActionColor = MaterialTheme.colorScheme.error,
            onPrimaryAction = { stickerLibraryViewModel.deleteCustomItem(sticker.stickerId) },
            onDismissRequest = { deletingStickerId = null },
            secondaryActionLabel = stringResource(R.string.cancel),
            onSecondaryAction = { deletingStickerId = null }
        )
    }
}

@Composable
private fun StickerAutomaticRepliesItem(
    enabled: Boolean,
    onEnabledChange: (Boolean) -> Unit
) {
    SettingsRow(
        title = stringResource(R.string.sticker_library_auto_replies),
        leadingIcon = ImageVector.vectorResource(R.drawable.ic_settings_sticker),
        leadingIconTint = AppleYellow,
        toggleValue = enabled,
        onClick = { onEnabledChange(!enabled) },
        titleTrailingContent = {
            SettingsHelpTooltipIcon(
                helpText = stringResource(R.string.sticker_library_auto_replies_description)
            )
        },
        trailingContent = {
            Switch(
                checked = enabled,
                onCheckedChange = null,
                colors = settingsSwitchColors()
            )
        }
    )
}

@Composable
private fun StickerImportProgress(
    completed: Int,
    total: Int
) {
    val materialColors = settingsMaterialColors()
    SettingsMaterialGroup {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = stringResource(R.string.sticker_library_importing, completed, total),
                style = MaterialTheme.typography.bodyMedium,
                color = materialColors.primaryLabel
            )
            LinearProgressIndicator(
                progress = { if (total == 0) 0f else completed.toFloat() / total },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp),
                color = materialColors.primaryLabel,
                trackColor = materialColors.controlFill
            )
        }
    }
}

@Composable
private fun StickerLibraryLoadingState() {
    val materialColors = settingsMaterialColors()
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 32.dp),
        contentAlignment = Alignment.Center
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(24.dp),
            strokeWidth = 2.dp,
            color = materialColors.primaryLabel
        )
    }
}

@Composable
private fun StickerLibraryEmptyState(
    isUnavailable: Boolean,
    onRetryClick: () -> Unit
) {
    val materialColors = settingsMaterialColors()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = ImageVector.vectorResource(R.drawable.ic_settings_sticker),
            contentDescription = null,
            modifier = Modifier.size(32.dp),
            tint = materialColors.secondaryLabel
        )
        Text(
            text = if (isUnavailable) {
                stringResource(R.string.sticker_library_catalog_unavailable)
            } else {
                stringResource(R.string.sticker_library_empty)
            },
            style = MaterialTheme.typography.titleMedium,
            color = materialColors.primaryLabel,
            textAlign = TextAlign.Center
        )
        Text(
            text = if (isUnavailable) {
                stringResource(R.string.sticker_library_catalog_unavailable_description)
            } else {
                stringResource(R.string.sticker_library_empty_description)
            },
            style = MaterialTheme.typography.bodyMedium,
            color = materialColors.secondaryLabel,
            textAlign = TextAlign.Center
        )
        if (isUnavailable) {
            TextButton(
                onClick = onRetryClick,
                colors = settingsTextButtonColors()
            ) {
                Text(stringResource(R.string.retry))
            }
        }
    }
}

@Composable
private fun StickerCatalogRow(
    sticker: StickerCatalogItem,
    assetResolver: StickerLibraryViewModel,
    onEnabledChange: (Boolean) -> Unit,
    onEditClick: () -> Unit,
    onDeleteClick: () -> Unit
) {
    val materialColors = settingsMaterialColors()
    SettingsMaterialGroup {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            StickerAssetPreview(
                assetKey = sticker.asset.assetKey,
                altText = sticker.altText,
                mediaKind = sticker.asset.mediaKind,
                assetResolver = assetResolver,
                size = 64.dp
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = sticker.title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = materialColors.primaryLabel,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    modifier = Modifier.padding(top = 2.dp),
                    text = sticker.altText,
                    style = MaterialTheme.typography.bodySmall,
                    color = materialColors.secondaryLabel,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (sticker.tags.isNotEmpty()) {
                    Text(
                        modifier = Modifier.padding(top = 4.dp),
                        text = sticker.tags.joinToString(separator = " · "),
                        style = MaterialTheme.typography.labelSmall,
                        color = materialColors.secondaryLabel,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (sticker.isBuiltin) {
                Text(
                    text = stringResource(R.string.sticker_builtin),
                    style = MaterialTheme.typography.labelMedium,
                    color = materialColors.secondaryLabel
                )
            } else {
                Column(
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Switch(
                        checked = sticker.enabled,
                        onCheckedChange = onEnabledChange,
                        colors = settingsSwitchColors()
                    )
                    OverflowMenuButton(stringResource(R.string.options)) { dismiss ->
                        OverflowMenuItem(R.string.sticker_library_edit, Icons.Outlined.Edit) {
                            dismiss()
                            onEditClick()
                        }
                        OverflowMenuDivider()
                        OverflowMenuItem(
                            R.string.sticker_library_delete,
                            Icons.Outlined.DeleteOutline,
                            isDestructive = true
                        ) {
                            dismiss()
                            onDeleteClick()
                        }
                    }
                }
            }
        }
    }
}
