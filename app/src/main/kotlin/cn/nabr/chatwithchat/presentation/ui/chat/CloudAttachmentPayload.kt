package cn.nabr.chatwithchat.presentation.ui.chat

import android.content.Context
import android.graphics.BitmapFactory
import cn.nabr.chatwithchat.R
import cn.nabr.chatwithchat.data.attachment.DocumentText
import cn.nabr.chatwithchat.data.attachment.DocumentTextExtractor
import cn.nabr.chatwithchat.util.AttachmentNaming
import cn.nabr.chatwithchat.util.FileUtils
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

private const val MAX_ATTACHMENTS = 8
private const val MAX_JSON_BYTES = 6 * 1024 * 1024
private const val MAX_TEXT_BYTES = 100 * 1024
internal val cloudImageTypes = setOf("image/jpeg", "image/png", "image/webp", "image/gif")

internal class CloudAttachmentException(override val message: String) : IllegalArgumentException(message)

/** A failed draft rejects the entire send. The caller retains ownership of all draft files. */
internal suspend fun buildCloudAttachments(
    context: Context,
    attachments: List<ChatAttachmentDraft>
): JsonArray = withContext(Dispatchers.IO) {
    encodeCloudAttachments(
        attachments = attachments,
        label = { context.getString(it) },
        readDocument = { path, mime -> DocumentTextExtractor.extract(context, path, mime) },
        imageMimeType = { path ->
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, bounds)
            bounds.outMimeType?.takeIf { bounds.outWidth > 0 && bounds.outHeight > 0 }
        }
    )
}

internal suspend fun encodeCloudAttachments(
    attachments: List<ChatAttachmentDraft>,
    label: (Int) -> String,
    readDocument: suspend (String, String) -> DocumentText?,
    imageMimeType: (String) -> String?
): JsonArray {
    fun reject(detail: String): Nothing = throw CloudAttachmentException("${label(R.string.failed_to_prepare_attachment)} $detail")
    fun tooLarge(): Nothing = reject("> ${MAX_JSON_BYTES / 1024 / 1024} MiB")

    if (attachments.size > MAX_ATTACHMENTS) reject("${attachments.size} > $MAX_ATTACHMENTS")
    var remainingJson = MAX_JSON_BYTES - 2 // []
    var remainingText = MAX_TEXT_BYTES
    val result = mutableListOf<JsonObject>()
    for (draft in attachments) {
        currentCoroutineContext().ensureActive()
        val name = AttachmentNaming.attachmentDisplayName(draft.displayName)
        fun unreadable(): Nothing = throw CloudAttachmentException("${label(R.string.memory_import_file_failed)}: $name")

        when (draft.status) {
            ChatAttachmentDraft.Status.Preparing -> throw CloudAttachmentException("$name: ${label(R.string.memory_log_status_scheduled)}")
            ChatAttachmentDraft.Status.Failed -> throw CloudAttachmentException("$name: ${label(R.string.remove_failed_attachments_before_sending)}")
            ChatAttachmentDraft.Status.Ready -> Unit
        }
        val path = draft.attachment?.filePathForDisplay
            ?: draft.preparedFilePath?.takeIf { it.isNotBlank() }
            ?: draft.sourceFilePath
        val file = File(path)
        // EmptyChatScreen marks copied files Ready without populating either MIME field.
        val mime = (draft.attachment?.mimeType?.takeIf { it.isNotBlank() } ?: draft.mimeType)
            .ifBlank { FileUtils.getMimeTypeFromPath(path) }
            .substringBefore(';').trim().lowercase()
        val isImage = mime in cloudImageTypes
        if (!isImage && !FileUtils.isTextDocumentMimeType(mime)) {
            if (FileUtils.isImage(mime)) reject("$name (JPEG, PNG, WebP, GIF)")
            reject(name)
        }
        fun entry(content: String) = buildJsonObject {
            put("name", name)
            put("mimeType", mime)
            put(if (isImage) "data" else "text", content)
        }

        if (result.isNotEmpty()) remainingJson-- // comma
        try {
            val length = file.length()
            if (!file.isFile || !file.canRead() || length == 0L || name.isBlank()) unreadable()
            if (isImage) {
                // Base64 never needs JSON escaping. Count the empty envelope and padded payload
                // separately so a large image is rejected before reading or duplicating its data.
                remainingJson -= entry("").toString().encodeToByteArray().size
                if (length > (remainingJson / 4) * 3L) tooLarge()
                if (imageMimeType(file.path) != mime) unreadable()
                val data = FileUtils.encodeToBase64 { output ->
                    file.inputStream().use { input -> input.copyTo(output) == length }
                } ?: unreadable()
                remainingJson -= data.length
                result.add(entry(data))
            } else {
                val document = readDocument(file.path, mime) ?: unreadable()
                if (document.text.isBlank()) unreadable()
                remainingText -= document.text.encodeToByteArray().size
                if (remainingText < 0) reject("${label(R.string.document_preview_title)} > ${MAX_TEXT_BYTES / 1024} KiB")
                // A cached local preview may already be clipped before hitting the cloud byte limit.
                if (document.truncated) reject("$name: ${label(R.string.document_preview_title)} > ${document.charCount}")
                val item = entry(document.text)
                remainingJson -= item.toString().encodeToByteArray().size
                result.add(item)
            }
            if (remainingJson < 0) tooLarge()
        } catch (e: CancellationException) {
            throw e
        } catch (e: CloudAttachmentException) {
            throw e
        } catch (_: Exception) {
            unreadable()
        }
    }
    return JsonArray(result)
}

internal data class CloudAttachmentPreview(
    val name: String,
    val isImage: Boolean = false,
    val data: String? = null,
    val text: String? = null,
    val remote: CloudAttachmentFile? = null
)

internal data class CloudAttachmentFile(val id: String, val mime: String, val size: Int, val textBytes: Int)

/** History may contain malformed entries. Keep a named placeholder rather than hiding the turn. */
internal fun cloudAttachmentPreviews(attachments: JsonArray): List<CloudAttachmentPreview> {
    var remainingData = MAX_JSON_BYTES
    var remainingText = MAX_TEXT_BYTES
    return attachments.take(512).map { element ->
        val item = element as? JsonObject
        fun string(key: String) = (item?.get(key) as? JsonPrimitive)?.takeIf { it.isString }?.content
        val name = string("name").orEmpty().take(256)
        val mime = string("mimeType").orEmpty().substringBefore(';').trim().lowercase()
        val id = string("fileId")
        if (id != null) {
            fun number(key: String) = (item?.get(key) as? JsonPrimitive)?.content?.toIntOrNull() ?: 0
            val size = number("sizeBytes")
            val textBytes = number("textBytes")
            val image = mime in cloudImageTypes
            val thumbnail = string("thumbnail")?.takeIf { image && it.length in 1..minOf(32768, remainingData) }
            remainingData -= thumbnail?.length ?: 0
            val file = if (id.length == 36 && size in 1..(256 shl 20) &&
                (if (image) textBytes == 0 else FileUtils.isTextDocumentMimeType(mime) && textBytes in 1..(32 shl 20))
            ) CloudAttachmentFile(id, mime, size, textBytes) else null
            return@map CloudAttachmentPreview(name, image, data = thumbnail, remote = file)
        }
        when {
            mime in cloudImageTypes -> {
                val data = string("data")?.takeIf { it.length in 1..remainingData }
                remainingData -= data?.length ?: 0
                CloudAttachmentPreview(name, isImage = true, data = data)
            }
            FileUtils.isTextDocumentMimeType(mime) -> {
                val text = string("text")?.takeIf { it.length <= remainingText && it.isNotBlank() }
                val bytes = text?.encodeToByteArray()?.size ?: 0
                if (bytes > remainingText) return@map CloudAttachmentPreview(name)
                remainingText -= bytes
                CloudAttachmentPreview(name, text = text)
            }
            else -> CloudAttachmentPreview(name, isImage = mime.isEmpty() && isImageFile(name.substringAfterLast('.', "")))
        }
    }
}
