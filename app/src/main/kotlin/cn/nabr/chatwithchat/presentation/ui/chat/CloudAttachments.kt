package cn.nabr.chatwithchat.presentation.ui.chat

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BrokenImage
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cn.nabr.chatwithchat.R
import cn.nabr.chatwithchat.data.cloud.CloudChatClient
import cn.nabr.chatwithchat.presentation.common.settingsMaterialColors
import java.io.IOException
import java.nio.ByteBuffer
import java.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray

/** Attachment row only. Unlike MessageFileThumbnailRow, cloud history has no local file paths. */
@Composable
internal fun CloudMessageAttachments(
    attachments: JsonArray,
    modifier: Modifier = Modifier,
    onLongPress: (() -> Unit)? = null,
    client: CloudChatClient? = null
) {
    if (attachments.isEmpty()) return
    val items = remember(attachments) { cloudAttachmentPreviews(attachments) }
    var selected by remember(items, client) { mutableStateOf<CloudAttachmentPreview?>(null) }
    val colors = settingsMaterialColors()
    val more = stringResource(R.string.more_options)
    val width = 56.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
    Row(
        modifier = modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        for (item in items) {
            val actions = when {
                item.data != null || item.text != null || (item.remote != null && client != null) -> Modifier.combinedClickable(
                    role = Role.Button,
                    onClickLabel = stringResource(if (item.isImage) R.string.view_full_image else R.string.document_preview_title),
                    onLongClickLabel = more,
                    onLongClick = onLongPress,
                    onClick = { selected = item }
                )
                // Metadata alone can open the turn menu, but must not advertise a preview yet.
                onLongPress != null -> Modifier
                    .pointerInput(onLongPress) { detectTapGestures(onLongPress = { onLongPress() }) }
                    .semantics(mergeDescendants = true) { onLongClick(more) { onLongPress(); true } }
                else -> Modifier
            }
            Column(
                modifier = Modifier.width(width).then(actions),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier.size(48.dp).clip(RoundedCornerShape(10.dp)).background(colors.grouped),
                    contentAlignment = Alignment.Center
                ) {
                    if (item.data != null) {
                        CloudImage(item.data, thumbnail = true)
                    } else {
                        Icon(
                            imageVector = ImageVector.vectorResource(if (item.isImage) R.drawable.ic_image else R.drawable.ic_file),
                            contentDescription = null,
                            modifier = Modifier.size(32.dp),
                            tint = colors.secondaryLabel
                        )
                    }
                }
                Text(
                    text = item.name.ifBlank { stringResource(R.string.attachment_preview_title) },
                    modifier = Modifier.padding(top = 4.dp),
                    color = colors.primaryLabel,
                    style = MaterialTheme.typography.labelSmall,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }

    selected?.let { item ->
        ChatGlassSelectionSheet(onDismissRequest = { selected = null }) {
            Text(
                text = item.name.ifBlank { stringResource(R.string.attachment_preview_title) },
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                color = colors.primaryLabel,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (item.remote != null && client != null) {
                CloudAttachmentReader(client, item.remote, item.name)
            } else if (item.data != null) {
                Box(
                    modifier = Modifier.fillMaxWidth().heightIn(min = 96.dp, max = 560.dp).padding(16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CloudImage(item.data, thumbnail = false)
                }
            } else if (item.text != null) {
                SelectionContainer(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(20.dp)) {
                    Text(item.text, color = colors.primaryLabel, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

@Composable
private fun CloudImage(data: String, thumbnail: Boolean) {
    val edge = if (thumbnail) with(LocalDensity.current) { 48.dp.roundToPx() } else 2048
    var bitmap by remember(data, edge) { mutableStateOf<Bitmap?>(null) }
    var loading by remember(data, edge) { mutableStateOf(true) }
    LaunchedEffect(data, edge) {
        bitmap = withContext(Dispatchers.Default) { decodeCloudImage(data, edge) }
        loading = false
    }
    val image = bitmap
    when {
        image != null -> Image(
            bitmap = image.asImageBitmap(),
            contentDescription = null,
            modifier = if (thumbnail) Modifier.fillMaxSize() else Modifier.fillMaxWidth(),
            contentScale = if (thumbnail) ContentScale.Crop else ContentScale.Fit
        )
        loading -> CircularProgressIndicator(Modifier.size(16.dp), color = settingsMaterialColors().secondaryLabel, strokeWidth = 2.dp)
        thumbnail -> Icon(
            imageVector = Icons.Rounded.BrokenImage,
            contentDescription = stringResource(R.string.memory_import_file_failed),
            tint = settingsMaterialColors().secondaryLabel
        )
        else -> Text(stringResource(R.string.memory_import_file_failed), color = settingsMaterialColors().primaryLabel)
    }
}

private fun decodeCloudImage(data: String, edge: Int): Bitmap? = try {
    val source = ImageDecoder.createSource(ByteBuffer.wrap(Base64.getDecoder().decode(data)))
    ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        val size = info.size
        val longest = maxOf(size.width, size.height)
        if (longest > edge) {
            val scale = edge.toDouble() / longest
            decoder.setTargetSize(maxOf(1, (size.width * scale).toInt()), maxOf(1, (size.height * scale).toInt()))
        }
    }
} catch (_: IOException) {
    null
} catch (_: IllegalArgumentException) {
    null
} catch (_: OutOfMemoryError) {
    null
}
