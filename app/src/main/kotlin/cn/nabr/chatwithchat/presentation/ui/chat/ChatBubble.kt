package cn.nabr.chatwithchat.presentation.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cn.nabr.chatwithchat.R
import cn.nabr.chatwithchat.data.database.entity.MessageSourceMetadata
import cn.nabr.chatwithchat.data.database.entity.MessageStickerRef
import cn.nabr.chatwithchat.data.database.entity.ToolProgressState
import cn.nabr.chatwithchat.data.richcontent.interaction.RichInteractionEvent
import cn.nabr.chatwithchat.data.richcontent.interaction.RichInteractionIdentity
import cn.nabr.chatwithchat.data.richcontent.openui.OpenUiEnvelope
import cn.nabr.chatwithchat.presentation.common.LocalAttachmentPreviewLauncher
import cn.nabr.chatwithchat.presentation.common.settingsMaterialColors
import cn.nabr.chatwithchat.presentation.theme.ChatWithChatTheme
import cn.nabr.chatwithchat.presentation.ui.chat.openui.OpenUiChatContent
import cn.nabr.chatwithchat.presentation.ui.chat.richcontent.RichChatContent
import cn.nabr.chatwithchat.util.AttachmentNaming
import com.yogesharc.thinkingorbs.Orb
import com.yogesharc.thinkingorbs.OrbState
import java.io.File

private val OutgoingMessageBlue = Color(0xFF0062CC)

@Composable
fun UserChatBubble(
    modifier: Modifier = Modifier,
    text: String,
    files: List<String> = emptyList(),
    onLongPress: () -> Unit
) {
    Column(horizontalAlignment = Alignment.End) {
        // 只发图片、不带文字时气泡里没有任何内容，但仍会按内边距撑出一小块蓝色（右下角还带着 6.dp 的小圆角），
        // 看起来就是缺了一角的气泡。没有文字就不画气泡。
        if (text.isNotBlank()) {
            Surface(
                modifier = modifier
                    .pointerInput(Unit) {
                        detectTapGestures(onLongPress = { onLongPress.invoke() })
                    },
                shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = 20.dp, bottomEnd = 6.dp),
                color = OutgoingMessageBlue,
                contentColor = Color.White
            ) {
                ChatMarkdown(
                    content = text,
                    contentColor = Color.White,
                    style = ChatMarkdownStyle.USER_BUBBLE,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                )
            }
        }
        MessageFileThumbnailRow(
            files = files,
            modifier = Modifier.padding(top = if (text.isNotBlank()) 6.dp else 0.dp),
            // 只发图片时上面那个气泡不存在，长按菜单得挂在缩略图上，否则这条消息没法长按。
            onLongPress = onLongPress
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OpponentChatBubble(
    modifier: Modifier = Modifier,
    canRetry: Boolean,
    isLoading: Boolean,
    /** The provider started responding or is returning reasoning, and the answer is still pending. */
    isThinking: Boolean = false,
    showPendingIndicator: Boolean = true,
    smoothStreaming: Boolean = STREAMING_TEXT_SMOOTHING_ENABLED,
    isError: Boolean = false,
    endStateLabel: String? = null,
    endStateWarning: Boolean = false,
    text: String,
    thoughts: String = "",
    attachments: List<String> = emptyList(),
    stickerRefs: List<MessageStickerRef> = emptyList(),
    stickerAssetResolver: StickerAssetResolver? = null,
    sourceMetadata: List<MessageSourceMetadata> = emptyList(),
    contentIdentity: Any = text,
    onVisibleContentChanged: () -> Unit = {},
    canEdit: Boolean = false,
    revisionIndexLabel: String? = null,
    canShowPreviousRevision: Boolean = false,
    canShowNextRevision: Boolean = false,
    canShowActions: Boolean = true,
    renderRichContent: Boolean = false,
    interactionBinding: RichInteractionHostBinding? = null,
    onInteractionEvent: (RichInteractionIdentity, RichInteractionEvent) -> Unit = { _, _ -> },
    openUiBinding: OpenUiHostBinding? = null,
    onOpenUiAction: (OpenUiHostAction) -> Unit = {},
    onCopyClick: (() -> Unit)? = null,
    onSelectClick: (() -> Unit)? = null,
    additionalActions: (@Composable () -> Unit)? = null,
    onRetryClick: () -> Unit = {},
    onEditClick: () -> Unit = {},
    onShowPreviousRevision: () -> Unit = {},
    onShowNextRevision: () -> Unit = {},
    toolProgress: List<ToolProgressState> = emptyList(),
    showToolCards: Boolean = false,
    isToolPermissionRetryReady: Boolean = true,
    onRetryAfterToolPermission: (() -> Unit)? = null
) {
    val openUiContent = remember(text, isLoading) { OpenUiEnvelope.parse(text, isLoading) }
    val hasOpenUi = openUiContent.source != null
    val serializedStreamingText = if (smoothStreaming && !hasOpenUi) {
        rememberSerializedStreamingText(
            targetText = text,
            targetThoughts = thoughts,
            isStreaming = isLoading,
            contentIdentity = contentIdentity,
            onVisibleContentChanged = onVisibleContentChanged
        )
    } else {
        SerializedStreamingText(
            text = text,
            thoughts = thoughts,
            isTextAnimating = false,
            isThoughtTextAnimating = false
        )
    }
    var hasObservedStreaming by remember(contentIdentity) { mutableStateOf(isLoading) }
    LaunchedEffect(isLoading) {
        if (isLoading) {
            hasObservedStreaming = true
        }
    }
    if ((isLoading || hasObservedStreaming) && onRetryAfterToolPermission != null) {
        RequestToolPermissionsForLiveFailure(
            toolProgress = toolProgress,
            contentIdentity = contentIdentity,
            isRetryReady = isToolPermissionRetryReady,
            onRetry = onRetryAfterToolPermission
        )
    }
    val hasThinkingContent = thoughts.isNotBlank() || toolProgress.isNotEmpty()
    val isTextAnimating = serializedStreamingText.isTextAnimating
    // The pacer may still be revealing text after the stream ends; until it finishes, keep Markdown
    // accumulation and fade-in in streaming mode so a half-revealed paragraph is not committed early.
    val isTextStreaming = isLoading || isTextAnimating
    // Citation chips in the answer resolve against this message's own sources and open one shared sheet,
    // hosted here rather than in the chip so a streaming re-layout cannot dispose it while it is open.
    val citationSources = remember(sourceMetadata) { CitationSources.of(sourceMetadata) }
    var openedCitation by remember(contentIdentity) { mutableStateOf<List<Int>?>(null) }
    val citationContext = remember(citationSources, contentIdentity) {
        citationSources.takeUnless { it.isEmpty }?.let { sources ->
            ChatCitationContext(sources) { members -> openedCitation = members }
        }
    }
    openedCitation?.let { members ->
        CitationSourcesSheet(
            title = stringResource(R.string.citation_sheet_title),
            sources = members.mapNotNull(citationSources.items::getOrNull),
            onDismiss = { openedCitation = null }
        )
    }
    val revealCoordinator = remember(contentIdentity) { StreamingRevealCoordinator() }
    CompositionLocalProvider(
        LocalChatCitations provides citationContext,
        LocalStreamingRevealCoordinator provides revealCoordinator
    ) {
        Column(modifier = modifier) {
            if (hasThinkingContent) {
                ThinkingBlockContent(
                    modifier = Modifier.padding(top = 6.dp),
                    thoughts = thoughts,
                    visibleThoughts = serializedStreamingText.thoughts,
                    isThoughtTextAnimating = serializedStreamingText.isThoughtTextAnimating,
                    isThinking = isThinking,
                    contentIdentity = contentIdentity,
                    isLoading = isLoading,
                    isAnswerVisible = text.isNotBlank(),
                    initiallyExpanded = isLoading || hasObservedStreaming,
                    toolProgress = toolProgress,
                    showToolCards = showToolCards,
                    onRetryAfterToolPermission = onRetryAfterToolPermission.takeIf { isToolPermissionRetryReady }
                )
            }

            Column {
                val displayText = serializedStreamingText.text
                // A plain holder, not state: it only flips together with `isLoading`, which recomposes anyway.
                val streamedHere = remember(contentIdentity) { BooleanArray(1) }
                if (isLoading) streamedHere[0] = true

                if (hasOpenUi) {
                    OpenUiChatContent(
                        content = openUiContent,
                        contentIdentity = contentIdentity,
                        isStreaming = isLoading,
                        binding = openUiBinding,
                        onVisibleContentChanged = onVisibleContentChanged,
                        onAction = onOpenUiAction,
                        modifier = Modifier.padding(vertical = 6.dp)
                    )
                } else {
                    StreamingRevealContent(
                        content = displayText,
                        identity = contentIdentity,
                        isStreaming = isTextStreaming,
                        style = ChatMarkdownStyle.ANSWER
                    ) {
                        when {
                            isLoading && text.isBlank() && displayText.isBlank() && !hasThinkingContent && stickerRefs.isEmpty() && showPendingIndicator -> {
                                ResponseLoadingIndicator(isThinking)
                            }
                            displayText.isNotBlank() || !isLoading -> {
                                if (renderRichContent) {
                                    RichChatContent(
                                        content = displayText,
                                        isStreaming = isTextStreaming,
                                        contentIdentity = contentIdentity,
                                        contentColor = MaterialTheme.colorScheme.onBackground,
                                        interactionBinding = interactionBinding,
                                        onInteractionEvent = onInteractionEvent,
                                        modifier = Modifier.padding(vertical = 6.dp)
                                    )
                                } else if (streamedHere[0]) {
                                    // Reparsing the whole answer on every token made long answers drop frames.
                                    // Finished blocks are committed once; only the tail is reparsed. Kept after
                                    // the stream ends so the layout does not jump at completion.
                                    IncrementalChatMarkdown(
                                        content = displayText,
                                        isStreaming = isTextStreaming,
                                        isPendingAnimating = false,
                                        contentIdentity = contentIdentity,
                                        useMathJax = true,
                                        contentColor = MaterialTheme.colorScheme.onBackground,
                                        style = ChatMarkdownStyle.ANSWER,
                                        modifier = Modifier.padding(vertical = 6.dp),
                                        pendingAsMarkdown = true
                                    )
                                } else {
                                    ChatMarkdown(
                                        content = displayText,
                                        contentIdentity = contentIdentity,
                                        isStreaming = isLoading,
                                        modifier = Modifier.padding(vertical = 6.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                StickerMessageBlock(
                    stickerRefs = stickerRefs,
                    assetResolver = stickerAssetResolver,
                    modifier = Modifier.padding(top = 2.dp, bottom = 8.dp)
                )

                MessageFileThumbnailRow(
                    files = attachments,
                    usePrimaryColors = false,
                    modifier = Modifier.padding(top = 6.dp, bottom = 8.dp)
                )

                SourceMetadataBlock(
                    sources = sourceMetadata,
                    modifier = Modifier.padding(top = 2.dp, bottom = 8.dp)
                )

                endStateLabel?.let { label ->
                    val materialColors = settingsMaterialColors()
                    val statusColor = materialColors.secondaryLabel
                    Row(
                        modifier = Modifier.padding(top = 4.dp, bottom = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (endStateWarning) {
                            Icon(Icons.Outlined.Info, contentDescription = null, modifier = Modifier.size(14.dp), tint = statusColor)
                        }
                        Text(label, style = MaterialTheme.typography.labelMedium, color = statusColor)
                    }
                }

                if (canShowActions && !isTextAnimating && !serializedStreamingText.isThoughtTextAnimating) {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth().padding(top = 2.dp).alpha(0.72f),
                        verticalArrangement = Arrangement.Center,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        itemVerticalAlignment = Alignment.CenterVertically
                    ) {
                        if (!isError) {
                            if (onCopyClick != null) CopyTextIcon(onCopyClick)
                            if (onSelectClick != null) SelectTextIcon(onSelectClick)
                            if (canEdit) EditTextIcon(onEditClick)
                        }
                        if (canRetry) RetryIcon(onRetryClick)
                        additionalActions?.invoke()
                        revisionIndexLabel?.let { label ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(
                                    modifier = Modifier.size(36.dp),
                                    enabled = canShowPreviousRevision,
                                    onClick = onShowPreviousRevision
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                                        contentDescription = stringResource(R.string.previous_revision),
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                IconButton(
                                    modifier = Modifier.size(36.dp),
                                    enabled = canShowNextRevision,
                                    onClick = onShowNextRevision
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                        contentDescription = stringResource(R.string.next_revision),
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ResponseLoadingIndicator(isThinking: Boolean) {
    val materialColors = settingsMaterialColors()
    Row(
        modifier = Modifier.padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Orb(
            state = if (isThinking) OrbState.Reasoning else OrbState.Working,
            color = materialColors.primaryLabel
        )
        Text(
            text = stringResource(if (isThinking) R.string.thinking_in_progress_compact else R.string.response_preparing),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = materialColors.secondaryLabel
        )
    }
}

@Composable
fun PlatformButton(
    isLoading: Boolean,
    name: String,
    selected: Boolean,
    onPlatformClick: () -> Unit
) {
    val materialColors = settingsMaterialColors()
    Surface(
        modifier = Modifier
            .widthIn(max = 152.dp)
            .heightIn(min = 32.dp)
            .clickable(onClick = onPlatformClick),
        shape = RoundedCornerShape(18.dp),
        color = if (selected) materialColors.primaryLabel else materialColors.grouped,
        contentColor = if (selected) materialColors.canvas else materialColors.secondaryLabel
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (isLoading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(14.dp),
                    strokeWidth = 2.dp
                )
            }
            Text(
                text = name,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.labelMedium
            )
        }
    }
}

@Composable
private fun CopyTextIcon(onCopyClick: () -> Unit) {
    IconButton(modifier = Modifier.size(36.dp), onClick = onCopyClick) {
        Icon(
            imageVector = ImageVector.vectorResource(id = R.drawable.ic_copy),
            contentDescription = stringResource(R.string.copy_text),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
private fun SelectTextIcon(onSelectClick: () -> Unit) {
    IconButton(modifier = Modifier.size(36.dp), onClick = onSelectClick) {
        Icon(
            imageVector = ImageVector.vectorResource(id = R.drawable.ic_select),
            contentDescription = stringResource(R.string.select_text),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
private fun RetryIcon(onRetryClick: () -> Unit) {
    IconButton(modifier = Modifier.size(36.dp), onClick = onRetryClick) {
        Icon(
            Icons.Rounded.Refresh,
            contentDescription = stringResource(R.string.retry),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
private fun EditTextIcon(onEditClick: () -> Unit) {
    IconButton(modifier = Modifier.size(36.dp), onClick = onEditClick) {
        Icon(
            imageVector = Icons.Outlined.Edit,
            contentDescription = stringResource(R.string.edit),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp)
        )
    }
}

@Preview
@Composable
fun UserChatBubblePreview() {
    val sampleText = """
        How can I print hello world
        in Python?
    """.trimIndent()
    ChatWithChatTheme {
        UserChatBubble(text = sampleText, files = emptyList(), onLongPress = {})
    }
}

@Preview
@Composable
fun AssistantChatBubblePreview() {
    val sampleText = """
        # Demo
    
        Emphasis, aka italics, with *asterisks* or _underscores_. Strong emphasis, aka bold, with **asterisks** or __underscores__. Combined emphasis with **asterisks and _underscores_**. [Links with two blocks, text in square-brackets, destination is in parentheses.](https://www.example.com). Inline `code` has `back-ticks around` it.
    
        1. First ordered list item
        2. Another item
            * Unordered sub-list.
        3. And another item.
            You can have properly indented paragraphs within list items. Notice the blank line above, and the leading spaces (at least one, but we'll use three here to also align the raw Markdown).
    
        * Unordered list can use asterisks
        - Or minuses
        + Or pluses
    """.trimIndent()
    ChatWithChatTheme {
        OpponentChatBubble(
            text = sampleText,
            canRetry = true,
            isLoading = false,
            revisionIndexLabel = "Revision 1/1",
            onCopyClick = {},
            onRetryClick = {}
        )
    }
}

@Composable
internal fun MessageFileThumbnailRow(
    files: List<String>,
    modifier: Modifier = Modifier,
    usePrimaryColors: Boolean = true,
    onLongPress: (() -> Unit)? = null
) {
    // Filter out empty strings and check if we have valid files
    val validFiles = files.filter { it.isNotEmpty() && it.isNotBlank() }

    if (validFiles.isEmpty()) {
        return
    }

    // 展开附件是另起一页，不是浮窗；这一行离 NavHost 太深，导航入口从 CompositionLocal 取。
    val previewLauncher = LocalAttachmentPreviewLauncher.current

    Row(
        modifier = modifier
            .wrapContentHeight()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)
    ) {
        validFiles.forEach { filePath ->
            MessageFileThumbnail(
                filePath = filePath,
                usePrimaryColors = usePrimaryColors,
                onClick = { previewLauncher.open(filePath) },
                onLongPress = onLongPress
            )
        }
    }
}

@Composable
private fun MessageFileThumbnail(
    filePath: String,
    usePrimaryColors: Boolean,
    onClick: () -> Unit,
    onLongPress: (() -> Unit)?
) {
    val file = File(filePath)
    val isImage = isImageFile(file.extension)
    val displayName = AttachmentNaming.attachmentDisplayName(file.name)
    val containerColor = if (usePrimaryColors) {
        MaterialTheme.colorScheme.surfaceContainerHigh
    } else {
        MaterialTheme.colorScheme.surfaceContainerLow
    }
    val contentColor = if (usePrimaryColors) {
        MaterialTheme.colorScheme.onSurfaceVariant
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    val openLabel = if (isImage) {
        stringResource(R.string.view_full_image)
    } else {
        stringResource(R.string.document_preview_title)
    }

    Column(
        modifier = Modifier.width(56.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(containerColor)
                // 点一下另起一页预览：图片和 PDF 看原文件，其余文档看抽取出来的正文。
                .combinedClickable(
                    onClickLabel = openLabel,
                    onLongClick = onLongPress,
                    onClick = onClick
                )
        ) {
            if (isImage) {
                LocalImageThumbnail(
                    filePath = file.absolutePath,
                    size = 48.dp,
                    contentDescription = displayName,
                    modifier = Modifier.fillMaxSize(),
                    fallback = {
                        Icon(
                            imageVector = ImageVector.vectorResource(R.drawable.ic_image),
                            contentDescription = displayName,
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(8.dp),
                            tint = contentColor
                        )
                    }
                )
            } else {
                Icon(
                    imageVector = ImageVector.vectorResource(R.drawable.ic_file),
                    contentDescription = displayName,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(8.dp),
                    tint = contentColor
                )
            }
        }

        Text(
            text = displayName,
            style = MaterialTheme.typography.labelSmall,
            color = contentColor,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            modifier = Modifier
                .padding(top = 4.dp)
                .width(56.dp)
        )
    }
}
