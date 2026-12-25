package cn.nabr.chatwithchat.presentation.ui.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.Unarchive
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cn.nabr.chatwithchat.R
import cn.nabr.chatwithchat.data.database.entity.ChatRoomV2
import cn.nabr.chatwithchat.data.database.entity.PlatformV2
import cn.nabr.chatwithchat.presentation.common.AppleRed
import cn.nabr.chatwithchat.presentation.common.settingsMaterialColors
import cn.nabr.chatwithchat.presentation.ui.chat.ChatGlassIconButton
import cn.nabr.chatwithchat.presentation.ui.chat.ChatGlassScope
import cn.nabr.chatwithchat.presentation.ui.chat.chatSelectionGlass
import cn.nabr.chatwithchat.presentation.ui.chat.chatTopBarBackground
import cn.nabr.chatwithchat.presentation.ui.chat.rememberDeviceSupportsChatGlass
import cn.nabr.chatwithchat.util.getPlatformName
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

data class CloudHistoryEntry(
    val id: String,
    val title: String,
    val archived: Boolean,
    val running: Boolean,
    val updatedAt: Long? = null
)

internal data class CloudHistorySections(val active: List<CloudHistoryEntry>, val archived: List<CloudHistoryEntry>)

internal data class CloudHistoryGroup(
    val bucket: ChatHistoryBucket?,
    val entries: List<CloudHistoryEntry>
)

internal fun sortCloudHistoryByTime(entries: List<CloudHistoryEntry>): List<CloudHistoryEntry> =
    entries.sortedWith(compareByDescending<CloudHistoryEntry> { it.updatedAt ?: Long.MIN_VALUE })

internal fun List<CloudHistoryEntry>.sections(): CloudHistorySections = CloudHistorySections(
    active = sortCloudHistoryByTime(filterNot { it.archived }),
    archived = sortCloudHistoryByTime(filter { it.archived })
)

internal fun groupCloudHistoryByUpdatedAt(
    entries: List<CloudHistoryEntry>,
    today: LocalDate = LocalDate.now(),
    zone: ZoneId = ZoneId.systemDefault()
): List<CloudHistoryGroup> {
    if (entries.isEmpty()) return emptyList()
    val sorted = sortCloudHistoryByTime(entries)
    val dated = sorted.filter { it.updatedAt != null }
    val undated = sorted.filter { it.updatedAt == null }
    val datedGroups = dated
        .groupBy { entry -> historyBucketForEpochSecond(checkNotNull(entry.updatedAt), today, zone) }
        .map { (bucket, bucketEntries) -> CloudHistoryGroup(bucket, bucketEntries) }
        .sortedBy { it.bucket?.ordinal ?: Int.MAX_VALUE }
    return if (undated.isEmpty()) datedGroups else datedGroups + CloudHistoryGroup(null, undated)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ChatHistoryDrawer(
    chatListState: HomeViewModel.ChatListState,
    platformState: List<PlatformV2>,
    searchQuery: String,
    onSearchQueryChanged: (String) -> Unit,
    onClearSearch: () -> Unit,
    onNewChatClick: () -> Unit,
    onChatClick: (ChatRoomV2) -> Unit,
    onChatLongClick: (Int) -> Unit,
    onChatSelected: (Int) -> Unit,
    onCloseSelection: () -> Unit,
    onDuplicateSelected: () -> Unit,
    onDeleteSelected: () -> Unit,
    onSettingsClick: () -> Unit,
    onAboutClick: () -> Unit,
    cloudHistory: List<CloudHistoryEntry> = emptyList(),
    selectedCloudThreadIds: Set<String> = emptySet(),
    onCloudLongClick: (String) -> Unit = {},
    onCloudSelected: (String) -> Unit = {},
    onCloudArchiveSelected: () -> Unit = {},
    onCloudRestoreSelected: () -> Unit = {},
    onCloudDeleteSelected: () -> Unit = {},
    onCloudExportSelected: () -> Unit = {},
    onCloudImport: () -> Unit = {},
    cloudActionsAvailable: Boolean = false,
    cloudDeleteAvailable: Boolean = true,
    headerStatus: @Composable () -> Unit = {},
    onCloudClick: (String) -> Unit = {}
) {
    val groupedChats = remember(chatListState.chats) { groupChatsByUpdatedAt(chatListState.chats) }
    val materialColors = settingsMaterialColors()
    val cloudSelectionMode = selectedCloudThreadIds.isNotEmpty()
    val selectedCloudEntries = remember(cloudHistory, selectedCloudThreadIds) {
        cloudHistory.filter { it.id in selectedCloudThreadIds }
    }
    val density = LocalDensity.current
    // Same glass as the chat page: the history list is recorded as the backdrop and scrolls under the
    // header, so the new-chat button and the search capsule refract the rows passing beneath them.
    val drawerBackdrop = rememberLayerBackdrop()
    val glassSupported = rememberDeviceSupportsChatGlass()
    var headerHeight by remember { mutableStateOf(0.dp) }

    ChatGlassScope(backdrop = drawerBackdrop) {
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .widthIn(max = 328.dp)
                .padding(horizontal = 14.dp, vertical = 18.dp)
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                ChatHistoryList(
                    modifier = Modifier
                        .fillMaxSize()
                        .then(if (glassSupported) Modifier.layerBackdrop(drawerBackdrop) else Modifier)
                        .background(materialColors.canvas),
                    topContentPadding = headerHeight,
                    chatListState = chatListState,
                    groupedChats = groupedChats,
                    cloudHistory = if (chatListState.isSelectionMode) {
                        emptyList()
                    } else {
                        cloudHistory.filter {
                            it.title.contains(searchQuery.trim(), ignoreCase = true)
                        }
                    },
                    onCloudClick = onCloudClick,
                    onCloudLongClick = onCloudLongClick,
                    onCloudSelected = onCloudSelected,
                    selectedCloudThreadIds = selectedCloudThreadIds,
                    cloudSelectionMode = cloudSelectionMode,
                    platformState = platformState,
                    searchQuery = searchQuery,
                    onChatClick = onChatClick,
                    onChatLongClick = onChatLongClick,
                    onChatSelected = onChatSelected
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .chatTopBarBackground()
                        .onSizeChanged { size -> headerHeight = with(density) { size.height.toDp() } }
                ) {
                    if (chatListState.isSelectionMode) {
                        DrawerSelectionToolbar(
                            selectedCount = chatListState.selectedChats.count { it },
                            onCloseSelection = onCloseSelection,
                            onDuplicateSelected = onDuplicateSelected,
                            onDeleteSelected = onDeleteSelected
                        )
                    } else if (cloudSelectionMode) {
                        CloudDrawerSelectionToolbar(
                            selectedCount = selectedCloudThreadIds.size,
                            canArchiveSelected = selectedCloudEntries.any { !it.archived },
                            canRestoreSelected = selectedCloudEntries.any { it.archived },
                            canDeleteSelected = cloudDeleteAvailable && selectedCloudThreadIds.isNotEmpty(),
                            onCloseSelection = onCloseSelection,
                            onArchiveSelected = onCloudArchiveSelected,
                            onRestoreSelected = onCloudRestoreSelected,
                            onDeleteSelected = onCloudDeleteSelected,
                            onExportSelected = onCloudExportSelected
                        )
                    } else {
                        DrawerHeader(
                            onNewChatClick = onNewChatClick
                        )
                        ChatDrawerSearchField(
                            query = searchQuery,
                            onQueryChange = onSearchQueryChanged,
                            onClearSearch = onClearSearch
                        )
                        if (searchQuery.isBlank()) headerStatus()
                    }
                }
            }

            HorizontalDivider(modifier = Modifier.padding(top = 8.dp, bottom = 6.dp))
            DrawerActionRow(
                icon = Icons.Outlined.Settings,
                label = stringResource(R.string.settings),
                onClick = onSettingsClick
            )
            if (cloudActionsAvailable) {
                DrawerActionRow(
                    icon = Icons.Outlined.FileUpload,
                    label = stringResource(R.string.cloud_import_archive),
                    onClick = onCloudImport
                )
            }
            DrawerActionRow(
                icon = ImageVector.vectorResource(R.drawable.ic_info),
                label = stringResource(R.string.about),
                onClick = onAboutClick
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChatHistoryList(
    modifier: Modifier,
    topContentPadding: Dp,
    chatListState: HomeViewModel.ChatListState,
    groupedChats: List<ChatHistoryGroup>,
    cloudHistory: List<CloudHistoryEntry>,
    onCloudClick: (String) -> Unit,
    onCloudLongClick: (String) -> Unit,
    onCloudSelected: (String) -> Unit,
    selectedCloudThreadIds: Set<String>,
    cloudSelectionMode: Boolean,
    platformState: List<PlatformV2>,
    searchQuery: String,
    onChatClick: (ChatRoomV2) -> Unit,
    onChatLongClick: (Int) -> Unit,
    onChatSelected: (Int) -> Unit
) {
    val cloudLongClickLabel = stringResource(R.string.delete)
    val (activeCloudHistory, archivedCloudHistory) = remember(cloudHistory) { cloudHistory.sections() }
    val groupedActiveCloudHistory = remember(activeCloudHistory) { groupCloudHistoryByUpdatedAt(activeCloudHistory) }
    val showCloudPrefix = !cloudSelectionMode && groupedChats.isNotEmpty()
    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(top = topContentPadding),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (groupedActiveCloudHistory.isNotEmpty()) {
            groupedActiveCloudHistory.forEach { group ->
                item(key = "cloud-group-${group.bucket?.name ?: "ungrouped"}") {
                    val header = when {
                        group.bucket == null -> stringResource(R.string.cloud_source)
                        showCloudPrefix -> "${stringResource(R.string.cloud_source)} · ${group.bucket.label()}"
                        else -> group.bucket.label()
                    }
                    ChatHistorySectionHeader(header)
                }
                items(group.entries, key = { "cloud-${it.id}" }) { entry ->
                    ChatHistoryRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(
                                if (cloudSelectionMode) {
                                    Modifier.toggleable(
                                        value = entry.id in selectedCloudThreadIds,
                                        role = Role.Checkbox,
                                        onValueChange = { onCloudSelected(entry.id) }
                                    )
                                } else {
                                    Modifier.combinedClickable(
                                        onClick = { onCloudClick(entry.id) },
                                        onLongClick = { onCloudLongClick(entry.id) },
                                        onLongClickLabel = cloudLongClickLabel
                                    )
                                }
                            ),
                        title = entry.title,
                        platformLabel = null,
                        isSelectionMode = cloudSelectionMode,
                        selected = entry.id in selectedCloudThreadIds,
                        isRunning = entry.running
                    )
                }
            }
        }

        if (cloudHistory.isEmpty() && chatListState.chats.isEmpty() && searchQuery.isNotBlank()) {
            item {
                Text(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 32.dp),
                    text = stringResource(R.string.no_search_results),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodyMedium,
                    color = settingsMaterialColors().secondaryLabel
                )
            }
        }

        if (!cloudSelectionMode) groupedChats.forEach { group ->
            item(key = "group-${group.bucket}") {
                ChatHistorySectionHeader(title = group.bucket.label())
            }

            items(
                items = group.chats,
                key = { it.id }
            ) { chatRoom ->
                val chatIndex = chatListState.chats.indexOfFirst { it.id == chatRoom.id }
                val selected = chatListState.selectedChats.getOrElse(chatIndex) { false }
                val usingPlatform = chatRoom.enabledPlatform
                    .map { uid -> platformState.getPlatformName(uid) }
                    .filter { it.isNotBlank() }
                    .joinToString(", ")

                ChatHistoryRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(
                            if (chatListState.isSelectionMode) {
                                Modifier.toggleable(
                                    value = selected,
                                    role = Role.Checkbox,
                                    onValueChange = {
                                        if (chatIndex >= 0) {
                                            onChatSelected(chatIndex)
                                        }
                                    }
                                )
                            } else {
                                Modifier.combinedClickable(
                                    onClick = { onChatClick(chatRoom) },
                                    onLongClick = {
                                        if (chatIndex >= 0) {
                                            onChatLongClick(chatIndex)
                                        }
                                    }
                                )
                            }
                        ),
                    title = chatRoom.title,
                    platformLabel = usingPlatform.takeIf { it.isNotBlank() }?.let {
                        stringResource(R.string.using_certain_platform, it)
                    },
                    isSelectionMode = chatListState.isSelectionMode,
                    selected = selected,
                    isRunning = chatRoom.id in chatListState.runningChatIds
                )
            }
        }
        if (archivedCloudHistory.isNotEmpty()) {
            item(key = "cloud-archived-header") {
                ChatHistorySectionHeader(stringResource(R.string.cloud_archived_section))
            }
            items(archivedCloudHistory, key = { "cloud-${it.id}" }) { entry ->
                ChatHistoryRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(
                            if (cloudSelectionMode) {
                                Modifier.toggleable(
                                    value = entry.id in selectedCloudThreadIds,
                                    role = Role.Checkbox,
                                    onValueChange = { onCloudSelected(entry.id) }
                                )
                            } else {
                                Modifier.combinedClickable(
                                    onClick = { onCloudClick(entry.id) },
                                    onLongClick = { onCloudLongClick(entry.id) },
                                    onLongClickLabel = cloudLongClickLabel
                                )
                            }
                        ),
                    title = entry.title,
                    platformLabel = null,
                    isSelectionMode = cloudSelectionMode,
                    selected = entry.id in selectedCloudThreadIds,
                    isRunning = false
                )
            }
        }
    }
}

@Composable
fun ChatHistorySectionHeader(title: String) {
    Text(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 4.dp, top = 12.dp, bottom = 2.dp),
        text = title,
        style = MaterialTheme.typography.labelLarge,
        color = settingsMaterialColors().secondaryLabel.copy(alpha = 0.82f)
    )
}

@Composable
fun ChatHistoryRow(
    modifier: Modifier = Modifier,
    title: String,
    platformLabel: String?,
    isSelectionMode: Boolean,
    selected: Boolean,
    /**
     * Whether this chat has a turn running.
     *
     * Turns outlive the screen that started them, so this row is the only thing that can tell the user
     * work is still happening somewhere — including a chat waiting on a tool-approval prompt, which
     * resolves only once they go back in and answer it.
     */
    isRunning: Boolean = false
) {
    val runningDescription = stringResource(R.string.chat_turn_running)
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = if (selected) settingsMaterialColors().primaryLabel.copy(alpha = 0.08f) else Color.Transparent,
        contentColor = settingsMaterialColors().primaryLabel
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (isSelectionMode) {
                DrawerSelectionIndicator(selected = selected)
                Spacer(modifier = Modifier.width(6.dp))
            }

            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        modifier = Modifier.weight(1f, fill = false),
                        text = title,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.titleMedium
                    )
                    if (isRunning) {
                        Spacer(modifier = Modifier.width(6.dp))
                        CircularProgressIndicator(
                            modifier = Modifier
                                .size(12.dp)
                                .semantics {
                                    contentDescription = runningDescription
                                },
                            strokeWidth = 1.5.dp,
                            color = settingsMaterialColors().primaryLabel
                        )
                    }
                }
                if (platformLabel != null) {
                    Text(
                        modifier = Modifier.padding(top = 4.dp),
                        text = platformLabel,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodyMedium,
                        color = settingsMaterialColors().secondaryLabel
                    )
                }
            }
        }
    }
}

@Composable
private fun DrawerSelectionIndicator(selected: Boolean) {
    val materialColors = settingsMaterialColors()
    Box(
        modifier = Modifier.size(40.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier.size(22.dp),
            shape = CircleShape,
            color = if (selected) materialColors.primaryLabel else Color.Transparent,
            border = BorderStroke(
                width = if (selected) 0.dp else 1.5.dp,
                color = if (selected) Color.Transparent else materialColors.separatorStrong
            )
        ) {
            if (selected) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = null,
                    tint = materialColors.canvas,
                    modifier = Modifier.padding(3.dp)
                )
            }
        }
    }
}

@Composable
private fun DrawerHeader(
    onNewChatClick: () -> Unit
) {
    val materialColors = settingsMaterialColors()
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            modifier = Modifier.weight(1f),
            text = stringResource(R.string.chatwithchat_brand),
            style = MaterialTheme.typography.titleLarge,
            color = materialColors.primaryLabel
        )
        ChatGlassIconButton(onClick = onNewChatClick) {
            Icon(
                modifier = Modifier.size(22.dp),
                imageVector = Icons.Rounded.Add,
                contentDescription = stringResource(R.string.new_chat),
                tint = materialColors.primaryLabel
            )
        }
    }
}

@Composable
private fun ChatDrawerSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    onClearSearch: () -> Unit
) {
    val materialColors = settingsMaterialColors()
    BasicTextField(
        modifier = Modifier
            .padding(top = 14.dp, bottom = 10.dp)
            .fillMaxWidth(),
        value = query,
        onValueChange = onQueryChange,
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = materialColors.primaryLabel),
        cursorBrush = SolidColor(settingsMaterialColors().primaryLabel),
        decorationBox = { innerTextField ->
            Box(modifier = Modifier.chatSelectionGlass(DrawerSearchShape)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 44.dp)
                        .padding(start = 16.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        modifier = Modifier.size(20.dp),
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = materialColors.secondaryLabel
                    )
                    androidx.compose.foundation.layout.Box(
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 8.dp)
                    ) {
                        if (query.isEmpty()) {
                            Text(
                                text = stringResource(R.string.search_chats),
                                style = MaterialTheme.typography.bodyLarge,
                                color = materialColors.secondaryLabel
                            )
                        }
                        innerTextField()
                    }
                    if (query.isNotEmpty()) {
                        IconButton(
                            modifier = Modifier.size(36.dp),
                            onClick = onClearSearch
                        ) {
                            Icon(
                                modifier = Modifier.size(18.dp),
                                imageVector = Icons.Rounded.Close,
                                contentDescription = stringResource(R.string.clear),
                                tint = materialColors.secondaryLabel
                            )
                        }
                    }
                }
            }
        }
    )
}

@Composable
private fun DrawerSelectionToolbar(
    selectedCount: Int,
    onCloseSelection: () -> Unit,
    onDuplicateSelected: () -> Unit,
    onDeleteSelected: () -> Unit
) {
    val materialColors = settingsMaterialColors()
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 10.dp),
        shape = RoundedCornerShape(10.dp),
        color = materialColors.grouped,
        border = BorderStroke(0.5.dp, materialColors.separator)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onCloseSelection) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.close),
                    tint = settingsMaterialColors().primaryLabel
                )
            }
            Text(
                modifier = Modifier.weight(1f),
                text = stringResource(R.string.chats_selected, selectedCount),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyLarge,
                color = materialColors.primaryLabel
            )
            if (selectedCount == 1) {
                IconButton(onClick = onDuplicateSelected) {
                    Icon(
                        imageVector = Icons.Outlined.ContentCopy,
                        contentDescription = stringResource(R.string.duplicate),
                        tint = settingsMaterialColors().primaryLabel
                    )
                }
            }
            IconButton(
                enabled = selectedCount > 0,
                onClick = onDeleteSelected,
                colors = IconButtonDefaults.iconButtonColors(
                    contentColor = AppleRed,
                    disabledContentColor = materialColors.tertiaryLabel
                )
            ) {
                Icon(
                    imageVector = Icons.Outlined.Delete,
                    contentDescription = stringResource(R.string.delete)
                )
            }
        }
    }
}

@Composable
private fun CloudDrawerSelectionToolbar(
    selectedCount: Int,
    canArchiveSelected: Boolean,
    canRestoreSelected: Boolean,
    canDeleteSelected: Boolean,
    onCloseSelection: () -> Unit,
    onArchiveSelected: () -> Unit,
    onRestoreSelected: () -> Unit,
    onDeleteSelected: () -> Unit,
    onExportSelected: () -> Unit
) {
    val materialColors = settingsMaterialColors()
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 10.dp),
        shape = RoundedCornerShape(10.dp),
        color = materialColors.grouped,
        border = BorderStroke(0.5.dp, materialColors.separator)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onCloseSelection) {
                Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.close), tint = materialColors.primaryLabel)
            }
            Text(
                modifier = Modifier.weight(1f),
                text = stringResource(R.string.chats_selected, selectedCount),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyLarge,
                color = materialColors.primaryLabel
            )
            if (canArchiveSelected) {
                IconButton(onClick = onArchiveSelected) {
                    Icon(Icons.Outlined.Archive, contentDescription = stringResource(R.string.cloud_archive_selected), tint = materialColors.primaryLabel)
                }
            }
            if (canRestoreSelected) {
                IconButton(onClick = onRestoreSelected) {
                    Icon(Icons.Outlined.Unarchive, contentDescription = stringResource(R.string.cloud_restore_selected), tint = materialColors.primaryLabel)
                }
            }
            IconButton(onClick = onExportSelected) {
                Icon(Icons.Outlined.FileDownload, contentDescription = stringResource(R.string.cloud_export_selected), tint = materialColors.primaryLabel)
            }
            IconButton(
                enabled = canDeleteSelected,
                onClick = onDeleteSelected,
                colors = IconButtonDefaults.iconButtonColors(
                    contentColor = AppleRed,
                    disabledContentColor = materialColors.tertiaryLabel
                )
            ) {
                Icon(Icons.Outlined.Delete, contentDescription = stringResource(R.string.delete))
            }
        }
    }
}

@Composable
private fun DrawerActionRow(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = Color.Transparent,
        contentColor = settingsMaterialColors().primaryLabel
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(22.dp)
            )
            Spacer(modifier = Modifier.width(14.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge
            )
        }
    }
}

private val DrawerSearchShape = RoundedCornerShape(percent = 50)

private data class ChatHistoryGroup(
    val bucket: ChatHistoryBucket,
    val chats: List<ChatRoomV2>
)

internal enum class ChatHistoryBucket {
    TODAY,
    YESTERDAY,
    PREVIOUS_7_DAYS,
    OLDER
}

@Composable
private fun ChatHistoryBucket.label(): String = when (this) {
    ChatHistoryBucket.TODAY -> stringResource(R.string.history_today)
    ChatHistoryBucket.YESTERDAY -> stringResource(R.string.history_yesterday)
    ChatHistoryBucket.PREVIOUS_7_DAYS -> stringResource(R.string.history_previous_7_days)
    ChatHistoryBucket.OLDER -> stringResource(R.string.history_older)
}

private fun historyBucketForEpochSecond(
    epochSecond: Long,
    today: LocalDate,
    zone: ZoneId
): ChatHistoryBucket {
    val chatDate = Instant
        .ofEpochSecond(epochSecond)
        .atZone(zone)
        .toLocalDate()
    return when (ChronoUnit.DAYS.between(chatDate, today)) {
        in Long.MIN_VALUE..0L -> ChatHistoryBucket.TODAY
        1L -> ChatHistoryBucket.YESTERDAY
        in 2L..6L -> ChatHistoryBucket.PREVIOUS_7_DAYS
        else -> ChatHistoryBucket.OLDER
    }
}

private fun groupChatsByUpdatedAt(
    chats: List<ChatRoomV2>,
    today: LocalDate = LocalDate.now()
): List<ChatHistoryGroup> {
    if (chats.isEmpty()) return emptyList()

    val zone = ZoneId.systemDefault()
    return chats
        .groupBy { chat -> historyBucketForEpochSecond(chat.updatedAt, today, zone) }
        .map { (bucket, bucketChats) -> ChatHistoryGroup(bucket, bucketChats) }
        .sortedBy { it.bucket.ordinal }
}
