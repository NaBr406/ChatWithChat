package cn.nabr.chatwithchat.presentation.ui.chat

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.nabr.chatwithchat.R
import cn.nabr.chatwithchat.data.cloud.CloudChatClient
import cn.nabr.chatwithchat.presentation.common.settingsMaterialColors
import cn.nabr.chatwithchat.presentation.common.settingsTextButtonColors
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun CloudAttachmentUploadStatus(session: MainCloudConversation, modifier: Modifier = Modifier) {
    val state by session.state.collectAsStateWithLifecycle()
    val transfer = session.attachmentClient(state.accountEpoch)?.attachmentTransfer ?: return
    val current by transfer.progress.collectAsStateWithLifecycle()
    val progress = current ?: return
    val colors = settingsMaterialColors()
    Row(
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (!progress.failed) {
            CircularProgressIndicator(
                progress = { progress.percent / 100f },
                modifier = Modifier.size(16.dp),
                color = colors.primaryLabel,
                trackColor = colors.controlFill,
                strokeWidth = 2.dp
            )
        }
        Text(
            if (progress.failed) stringResource(R.string.cloud_attachment_retry) else {
                stringResource(R.string.cloud_attachment_progress, progress.index, progress.count, progress.percent)
            },
            modifier = Modifier.weight(1f),
            color = colors.primaryLabel,
            style = MaterialTheme.typography.bodyMedium
        )
        if (progress.failed) {
            TextButton(onClick = { transfer.retry() }, colors = settingsTextButtonColors()) { Text(stringResource(R.string.retry)) }
        }
        TextButton(onClick = { transfer.cancel() }, colors = settingsTextButtonColors()) { Text(stringResource(R.string.cancel)) }
    }
}

@Composable
internal fun ColumnScope.CloudAttachmentReader(client: CloudChatClient, file: CloudAttachmentFile, name: String) {
    val app = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val colors = settingsMaterialColors()
    var attempt by remember { mutableIntStateOf(0) }
    var failed by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var image by remember { mutableStateOf<Bitmap?>(null) }
    var text by remember { mutableStateOf<List<String>?>(null) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(file.mime)) { uri ->
        if (uri != null) {
            scope.launch {
                saving = true
                val message = try {
                    withContext(Dispatchers.IO) {
                        val output = app.contentResolver.openOutputStream(uri) ?: throw IOException("No output")
                        output.use { client.readAttachment(file.id, false, file.size, it) }
                    }
                    R.string.cloud_attachment_saved
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                    R.string.cloud_attachment_save_failed
                } finally {
                    saving = false
                }
                Toast.makeText(app, message, Toast.LENGTH_SHORT).show()
            }
        }
    }
    LaunchedEffect(client, file, attempt) {
        failed = false
        try {
            if (file.textBytes > 0) {
                text = withContext(Dispatchers.IO) {
                    val bytes = ByteArrayOutputStream(file.textBytes)
                    client.readAttachment(file.id, true, file.textBytes, bytes)
                    splitCloudDocument(bytes.toString(Charsets.UTF_8.name()))
                }
            } else {
                image = withContext(Dispatchers.IO) {
                    // The remote name is never a local path. Avoid holding an entire image in a second byte array.
                    val temp = File.createTempFile("cloud-preview-", ".tmp", app.cacheDir)
                    try {
                        temp.outputStream().use { client.readAttachment(file.id, false, file.size, it) }
                        ImageDecoder.decodeBitmap(ImageDecoder.createSource(temp)) { decoder, info, _ ->
                            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                            val edge = maxOf(info.size.width, info.size.height)
                            if (edge > 2048) decoder.setTargetSampleSize((edge + 2047) / 2048)
                        }
                    } finally {
                        temp.delete()
                    }
                }
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            failed = true
        } catch (_: OutOfMemoryError) {
            failed = true
        }
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.End) {
        if (failed) {
            TextButton(onClick = { attempt++ }, colors = settingsTextButtonColors()) { Text(stringResource(R.string.retry)) }
        }
        TextButton(enabled = !saving, onClick = { save.launch(name) }, colors = settingsTextButtonColors()) {
            Text(stringResource(R.string.save))
        }
    }
    val bitmap = image
    val parts = text
    when {
        failed -> Text(stringResource(R.string.cloud_attachment_download), Modifier.padding(20.dp), color = colors.primaryLabel)
        bitmap != null -> Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = name,
            modifier = Modifier.fillMaxWidth().heightIn(max = 560.dp).padding(16.dp),
            contentScale = ContentScale.Fit
        )
        parts != null -> SelectionContainer(Modifier.weight(1f, fill = false)) {
            LazyColumn(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
                items(parts) { Text(it, color = colors.primaryLabel, style = MaterialTheme.typography.bodyMedium) }
            }
        }
        else -> Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(Modifier.size(16.dp), color = colors.secondaryLabel, strokeWidth = 2.dp)
        }
    }
}

internal fun splitCloudDocument(text: String): List<String> = buildList {
    var start = 0
    while (start < text.length) {
        var end = minOf(start + 4096, text.length)
        if (end < text.length && text[end - 1].isHighSurrogate()) end--
        add(text.substring(start, end))
        start = end
    }
}
