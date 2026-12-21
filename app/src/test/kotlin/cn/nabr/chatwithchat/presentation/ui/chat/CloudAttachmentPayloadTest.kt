package cn.nabr.chatwithchat.presentation.ui.chat

import cn.nabr.chatwithchat.data.attachment.DocumentText
import cn.nabr.chatwithchat.data.model.ChatAttachment
import cn.nabr.chatwithchat.util.AttachmentNaming
import java.io.File
import java.io.RandomAccessFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CloudAttachmentPayloadTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun emptyChatPathOnlyDrafts_inferImageAndDocumentTypesFromCopiedFiles() {
        fun copiedDraft(base: String, extension: String): ChatAttachmentDraft {
            val name = AttachmentNaming.buildAttachmentFileName("b".repeat(64), base, extension)
            val file = folder.newFile(name).apply { writeText("abc") }
            return ChatAttachmentDraft(sourceFilePath = file.path, status = ChatAttachmentDraft.Status.Ready)
        }

        val image = copiedDraft("photo", "JPG")
        val markdown = copiedDraft("notes", "md")
        val pdf = copiedDraft("report", "pdf")
        val result = encode(listOf(image, markdown, pdf), imageType = "image/jpeg") { path, mime ->
            when (path) {
                markdown.sourceFilePath -> assertEquals("text/markdown", mime)
                pdf.sourceFilePath -> assertEquals("application/pdf", mime)
                else -> throw AssertionError("Image routed to document extraction")
            }
            documentText("body")
        }
        assertEquals(
            Json.parseToJsonElement(
                """[
                    {"name":"photo.JPG","mimeType":"image/jpeg","data":"YWJj"},
                    {"name":"notes.md","mimeType":"text/markdown","text":"body"},
                    {"name":"report.pdf","mimeType":"application/pdf","text":"body"}
                ]"""
            ),
            result
        )
    }

    @Test
    fun emptyChatPathOnlyDrafts_stillValidateImageBytesAndAllowedFormats() {
        val png = draft("photo.png", mime = "")
        assertThrows(CloudAttachmentException::class.java) { encode(listOf(png), imageType = "image/jpeg") }
        assertThrows(CloudAttachmentException::class.java) { encode(listOf(png), imageType = null) }
        val bmp = draft("photo.bmp", mime = "")
        assertThrows(CloudAttachmentException::class.java) { encode(listOf(bmp), imageType = "image/bmp") }
    }

    @Test
    fun mixedDrafts_usePreparedBytesAndExtractedTextInOrder() {
        val prepared = folder.newFile("compressed.png").apply { writeBytes(byteArrayOf(-1, -2)) }
        val source = folder.newFile("photo.png").apply { writeText("original") }
        val image = ChatAttachmentDraft.fromAttachment(
            ChatAttachment(source.path, prepared.path, "photo.png", "image/png", prepared.length())
        )
        val document = draft(AttachmentNaming.buildAttachmentFileName("a".repeat(64), "笔记", "pdf"), "application/pdf")
        val result = encode(listOf(image, document)) { path, mime ->
            assertEquals(document.sourceFilePath, path)
            assertEquals("application/pdf", mime)
            documentText("一\n二")
        }
        assertEquals(
            Json.parseToJsonElement(
                """[{"name":"photo.png","mimeType":"image/png","data":"//4="},{"name":"笔记.pdf","mimeType":"application/pdf","text":"一\n二"}]"""
            ),
            result
        )
        assertTrue(prepared.exists() && source.exists())
        val previews = cloudAttachmentPreviews(result)
        assertEquals("//4=", previews.first().data)
        assertEquals("一\n二", previews.last().text)
    }

    @Test
    fun attachmentCount_acceptsEmptyAndEightButRejectsNineBeforeReading() {
        assertEquals(JsonArray(emptyList()), encode(emptyList()))
        val doc = draft("a.txt")
        assertEquals(8, encode(List(8) { doc }).size)
        val failure = assertThrows(CloudAttachmentException::class.java) {
            encode(List(9) { doc }) { _, _ -> throw AssertionError("Unexpected extraction") }
        }
        assertTrue(failure.message.contains("8"))
    }

    @Test
    fun documentBudget_countsUtf8AcrossDraftsWithoutJsonEscaping() {
        val docs = listOf(draft("a.txt"), draft("b.txt"))
        val half = "中".repeat(17_066) + "\"\n" // 51,200 UTF-8 bytes
        assertEquals(2, encode(docs) { _, _ -> documentText(half) }.size)
        val failure = assertThrows(CloudAttachmentException::class.java) {
            encode(docs) { path, _ -> documentText(if (path.endsWith("a.txt")) half else half + "a") }
        }
        assertTrue(failure.message.contains("100 KiB"))
    }

    @Test
    fun jsonBudget_countsBracketsCommaEscapesAndMultibyteNamesAtExactBoundary() {
        val doc = draft("文档.txt")
        val image = draft("photo.png", "image/png")
        val docJson = encode(listOf(doc)) { _, _ -> documentText("\"\n") }.single()
        val name = "图.png"
        val emptyImage = buildJsonObject {
            put("name", name)
            put("mimeType", "image/png")
            put("data", "")
        }
        val limit = 6 * 1024 * 1024
        val remaining = limit - JsonArray(listOf(docJson, emptyImage)).toString().encodeToByteArray().size
        val exactName = "x".repeat(remaining % 4) + name
        val photo = File(image.sourceFilePath)
        RandomAccessFile(photo, "rw").use { it.setLength(remaining / 4 * 3L) }
        fun batch(displayName: String): JsonArray {
            val attachment = ChatAttachment(photo.path, photo.path, displayName, "image/png", photo.length())
            return encode(listOf(doc, ChatAttachmentDraft.fromAttachment(attachment))) { _, _ -> documentText("\"\n") }
        }
        assertEquals(limit, batch(exactName).toString().encodeToByteArray().size)
        val failure = assertThrows(CloudAttachmentException::class.java) { batch("x$exactName") }
        assertTrue(failure.message.contains("6 MiB"))
    }

    @Test
    fun imageTypes_acceptOnlySupportedFormatsAndRejectUnreadableBytes() {
        for (type in listOf("jpeg", "png", "webp", "gif")) {
            assertEquals(1, encode(listOf(draft("photo.$type", "image/$type")), imageType = "image/$type").size)
        }
        val bmp = draft("photo.bmp", "image/bmp")
        assertThrows(CloudAttachmentException::class.java) { encode(listOf(bmp), imageType = "image/bmp") }
        val png = draft("bad.png", "image/png")
        assertThrows(CloudAttachmentException::class.java) { encode(listOf(png), imageType = null) }
        assertThrows(CloudAttachmentException::class.java) { encode(listOf(png), imageType = "image/gif") }
    }

    @Test
    fun incompleteOrUnreadableDrafts_neverReturnPartialResultsOrSwallowCancellation() {
        val doc = draft("doc.txt")
        val missing = doc.copy(sourceFilePath = File(folder.root, "missing.txt").path)
        for (bad in listOf(missing, doc.copy(status = ChatAttachmentDraft.Status.Preparing), doc.copy(status = ChatAttachmentDraft.Status.Failed))) {
            assertThrows(CloudAttachmentException::class.java) { encode(listOf(doc, bad)) }
        }
        assertThrows(CloudAttachmentException::class.java) { encode(listOf(doc)) { _, _ -> null } }
        assertThrows(CloudAttachmentException::class.java) { encode(listOf(doc)) { _, _ -> documentText(" ") } }
        assertThrows(CloudAttachmentException::class.java) { encode(listOf(doc)) { _, _ -> documentText("part").copy(truncated = true) } }
        assertThrows(CancellationException::class.java) { encode(listOf(doc)) { _, _ -> throw CancellationException() } }
    }

    @Test
    fun metadataRetainsImageTypeAndNameAndMalformedHistoryDoesNotBecomeContent() {
        val metadata = Json.parseToJsonElement(
            """[{"name":"a.gif","mimeType":"image/gif"},{"name":"b.pdf","mimeType":"application/pdf"},{"name":"c.png"},null,
                {"name":"c.txt","mimeType":"text/plain","text":1},{"name":"d.svg","mimeType":"image/svg+xml","data":"junk"}]"""
        ).jsonArray
        val previews = cloudAttachmentPreviews(metadata)
        assertEquals(CloudAttachmentPreview("a.gif", isImage = true), previews[0])
        assertEquals(CloudAttachmentPreview("b.pdf"), previews[1])
        assertEquals(CloudAttachmentPreview("c.png", isImage = true), previews[2])
        assertTrue(previews.all { it.data == null && it.text == null })
        assertTrue(cloudAttachmentPreviews(JsonArray(emptyList())).isEmpty())
    }

    private fun draft(name: String, mime: String = "text/plain") = ChatAttachmentDraft(
        sourceFilePath = folder.newFile(name).apply { writeText("content") }.path,
        mimeType = mime,
        status = ChatAttachmentDraft.Status.Ready
    )

    private fun documentText(text: String) = DocumentText(text, text.length, truncated = false)

    private fun encode(
        drafts: List<ChatAttachmentDraft>,
        imageType: String? = "image/png",
        readDocument: suspend (String, String) -> DocumentText? = { _, _ -> documentText("text") }
    ): JsonArray = runBlocking {
        encodeCloudAttachments(drafts, label = { it.toString() }, readDocument = readDocument, imageMimeType = { imageType })
    }
}
