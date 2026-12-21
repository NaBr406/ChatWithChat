package cn.nabr.chatwithchat.presentation.ui.chat

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import cn.nabr.chatwithchat.R
import cn.nabr.chatwithchat.data.attachment.DocumentTextExtractor
import cn.nabr.chatwithchat.data.attachment.DocxTextExtractor
import cn.nabr.chatwithchat.data.attachment.PdfBoxTextReader
import cn.nabr.chatwithchat.data.cloud.CloudAttachmentLimits
import cn.nabr.chatwithchat.data.cloud.CloudChatClient
import cn.nabr.chatwithchat.data.cloud.CloudChatHttpException
import cn.nabr.chatwithchat.util.AttachmentNaming
import cn.nabr.chatwithchat.util.FileUtils
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.SequenceInputStream
import java.util.Base64
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

private fun Context.failure(id: Int, vararg args: Any): Nothing = throw CloudAttachmentException(getString(id, *args))

/** A local preview is capped at 40k characters. Never send that clipped preview as the full document. */
internal fun fullCloudDocument(file: File, mime: String, budget: Int, pdf: (File, Int) -> cn.nabr.chatwithchat.data.attachment.DocumentText?): ByteArray? {
    if (budget <= 0) return null
    val raw = when (mime) {
        DocumentTextExtractor.PDF_MIME_TYPE -> pdf(file, budget)
        DocumentTextExtractor.DOCX_MIME_TYPE -> DocxTextExtractor.extract(file, budget)
        else -> {
            // Bound before allocating, including UTF-16 BOMs, surrogate pairs and CRLF normalization.
            if (file.length() > 4L * budget + 4) return null
            val text = DocumentTextExtractor.decodeTextBytes(file.readBytes()) ?: return null
            DocumentTextExtractor.truncateDocumentText(text, budget)
        }
    } ?: return null
    if (raw.truncated || raw.text.isBlank() || '\u0000' in raw.text) return null
    return DocumentTextExtractor.truncateDocumentText(raw.text, budget).text.encodeToByteArray().takeIf { it.size <= budget }
}

private fun thumbnail(file: File, mime: String): String? {
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, options)
    if (options.outMimeType != mime || options.outWidth <= 0 || options.outHeight <= 0) return null
    options.inSampleSize = FileUtils.calculateImageInSampleSize(options.outWidth, options.outHeight, 128)
    options.inJustDecodeBounds = false
    val bitmap = BitmapFactory.decodeFile(file.path, options) ?: return null
    return try {
        val data = ByteArrayOutputStream()
        if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 75, data) || data.size() > 24 * 1024) return null
        Base64.getEncoder().encodeToString(data.toByteArray())
    } finally {
        bitmap.recycle()
    }
}

internal suspend fun sendAttachmentChunks(
    stream: InputStream,
    total: Int,
    chunkBytes: Int,
    send: suspend (Int, ByteArray) -> Unit
) {
    var pos = 0
    while (pos < total) {
        currentCoroutineContext().ensureActive()
        val bytes = ByteArray(minOf(total - pos, chunkBytes))
        var read = 0
        while (read < bytes.size) {
            val next = stream.read(bytes, read, bytes.size - read)
            if (next < 1) throw IOException("Incomplete attachment")
            read += next
        }
        send(pos, bytes)
        pos += bytes.size
    }
    if (stream.read() != -1) throw IOException("Attachment size changed")
}

private suspend fun uploadBatch(
    app: Context,
    client: CloudChatClient,
    limits: CloudAttachmentLimits,
    drafts: List<ChatAttachmentDraft>,
    prior: List<JsonObject>,
    staged: MutableList<String>,
    valid: () -> Boolean
) {
    val state = client.attachmentTransfer
    var remaining = limits.turnBytes.toLong()
    var textRemaining = limits.textBytes
    for (item in prior) {
        remaining -= (item["sizeBytes"] as? JsonPrimitive)?.content?.toLongOrNull() ?: 0L
        textRemaining -= (item["textBytes"] as? JsonPrimitive)?.content?.toIntOrNull()
            ?: (item["text"] as? JsonPrimitive)?.content?.encodeToByteArray()?.size ?: 0
    }
    for ((index, draft) in drafts.withIndex()) {
        currentCoroutineContext().ensureActive()
        if (!valid()) app.failure(R.string.cloud_attachment_cancelled)
        val count = drafts.size
        state.update(index + 1, count, 0, 1)
        val file = File(draft.sourceFilePath)
        val name = AttachmentNaming.attachmentDisplayName(file.name)
        fun unreadable(): Nothing = app.failure(R.string.cloud_attachment_unreadable, name)
        if (draft.status != ChatAttachmentDraft.Status.Ready || !file.isFile || !file.canRead()) unreadable()
        val length = file.length()
        if (length <= 0) unreadable()
        if (length > remaining || length > limits.maxBytes) app.failure(R.string.cloud_attachment_limit)
        remaining -= length
        val mime = if (draft.attachment?.wasResized == true) FileUtils.getMimeTypeFromPath(file.path) else {
            draft.mimeType.ifBlank { draft.attachment?.mimeType.orEmpty() }.ifBlank { FileUtils.getMimeTypeFromPath(file.path) }
                .substringBefore(';').trim().lowercase()
        }
        val image = mime in cloudImageTypes
        val preview = if (image) thumbnail(file, mime) ?: unreadable() else null
        val body = if (image) ByteArray(0) else {
            if (!FileUtils.isTextDocumentMimeType(mime)) unreadable()
            fullCloudDocument(file, mime, textRemaining) { pdf, max -> PdfBoxTextReader().readText(app, pdf, max) } ?: unreadable()
        }
        textRemaining -= body.size
        val metadata = buildJsonObject {
            put("name", name)
            put("mimeType", mime)
            put("sizeBytes", length)
            put("textBytes", body.size)
            if (preview != null) put("thumbnail", preview)
        }
        currentCoroutineContext().ensureActive()
        if (!valid()) app.failure(R.string.cloud_attachment_cancelled)
        val id = client.beginAttachment(metadata)
        staged.add(id)
        val total = length.toInt() + body.size
        SequenceInputStream(file.inputStream(), ByteArrayInputStream(body)).use { input ->
            sendAttachmentChunks(input, total, limits.chunkBytes) { offset, bytes ->
                state.chunk {
                    if (!valid()) app.failure(R.string.cloud_attachment_cancelled)
                    client.appendAttachment(id, offset, bytes)
                }
                state.update(index + 1, count, offset + bytes.size, total)
            }
        }
    }
}

internal suspend fun discardCloudUploads(client: CloudChatClient, staged: List<String>) {
    if (staged.isEmpty()) return
    // A disconnected device may not be able to clean up. An unbound upload also expires server-side.
    withContext(NonCancellable) {
        withTimeoutOrNull(2500) {
            for (id in staged) {
                try {
                    client.discardAttachment(id)
                } catch (_: IOException) {
                    break
                }
            }
        }
    }
}

internal suspend fun prepareCloudAttachments(
    app: Context,
    client: CloudChatClient,
    prompt: JsonObject,
    drafts: List<ChatAttachmentDraft>,
    prior: JsonArray,
    staged: MutableList<String>,
    valid: () -> Boolean
): JsonObject = withContext(Dispatchers.IO) {
    val limits = client.attachmentLimits
    val previous = prior.map { it as JsonObject }
    val inline = previous.filterNot { "fileId" in it }
    val ids = previous.mapNotNull { (it["fileId"] as? JsonPrimitive)?.content }
    if (limits == null) {
        // Only a server that did not advertise file uploads uses the legacy inline wire format.
        val items = JsonArray(inline + buildCloudAttachments(app, drafts))
        if (ids.isNotEmpty() || items.size > 8 || items.toString().encodeToByteArray().size > 6 * 1024 * 1024 ||
            items.sumOf { ((it as JsonObject)["text"] as? JsonPrimitive)?.content?.encodeToByteArray()?.size ?: 0 } > 100 * 1024
        ) app.failure(R.string.cloud_attachment_limit)
        return@withContext JsonObject(prompt + ("attachments" to items))
    }
    if (prior.size + drafts.size > limits.maxFiles) app.failure(R.string.cloud_attachment_limit)
    if (drafts.isNotEmpty()) {
        try {
            client.attachmentTransfer.run(drafts.size) {
                uploadBatch(app, client, limits, drafts, previous, staged, valid)
            } ?: app.failure(R.string.cloud_attachment_cancelled)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: CloudChatHttpException) {
            app.failure(when (error.status) {
                413 -> R.string.cloud_attachment_limit
                507 -> R.string.cloud_attachment_storage
                else -> R.string.cloud_attachment_retry
            })
        } catch (_: IOException) {
            app.failure(R.string.cloud_attachment_retry)
        }
    }
    cloudAttachmentContext(prompt, JsonArray(inline), ids + staged)
}

internal fun cloudAttachmentContext(prompt: JsonObject, inline: JsonArray, ids: List<String>): JsonObject = buildJsonObject {
    prompt.forEach { (key, value) -> put(key, value) }
    if (inline.isNotEmpty()) put("attachments", inline)
    if (ids.isNotEmpty()) put("attachmentIds", JsonArray(ids.map(::JsonPrimitive)))
}
