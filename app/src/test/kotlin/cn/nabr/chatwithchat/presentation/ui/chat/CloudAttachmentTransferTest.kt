package cn.nabr.chatwithchat.presentation.ui.chat

import cn.nabr.chatwithchat.data.attachment.DocumentText
import cn.nabr.chatwithchat.data.cloud.CloudAttachmentTransfer
import cn.nabr.chatwithchat.data.cloud.parseCloudAttachmentLimits
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CloudAttachmentTransferTest {
    @get:Rule
    val temporary = TemporaryFolder()

    @Test
    fun uploadContext_moreThanEightFilesPreservesOrderAndDoesNotIncludeBinary() {
        val ids = List(12) { UUID.randomUUID().toString() }
        val prompt = buildJsonObject { put("systemPrompt", "hello") }
        val encoded = cloudAttachmentContext(prompt, JsonArray(emptyList()), ids)
        assertFalse("attachments" in encoded)
        assertEquals(JsonArray(ids.map(::JsonPrimitive)), encoded["attachmentIds"])
        assertEquals(prompt["systemPrompt"], encoded["systemPrompt"])
        val items = JsonArray(ids.map { id ->
            buildJsonObject {
                put("fileId", id)
                put("name", "photo.png")
                put("mimeType", "image/png")
                put("sizeBytes", 10000000)
                put("textBytes", 0)
            }
        })
        assertEquals(ids, cloudAttachmentPreviews(items).map { it.remote?.id })
    }

    @Test
    fun uploadContext_mixedLegacyAndReferencedFilesRetainsBoth() {
        val legacy = JsonArray(listOf(buildJsonObject { put("text", "old") }))
        val context = cloudAttachmentContext(JsonObject(emptyMap()), legacy, listOf("new"))
        assertEquals(legacy, context["attachments"])
        assertEquals(JsonArray(listOf(JsonPrimitive("new"))), context["attachmentIds"])
    }

    @Test
    fun fullDocument_ignoresPreviewCapAndRejectsClipping() {
        val file = temporary.newFile("notes.md")
        val text = "中".repeat(41000) + "😀" + "!".repeat(30000)
        file.writeText(text)
        val expected = text.encodeToByteArray()
        assertArrayEquals(expected, fullCloudDocument(file, "text/markdown", expected.size) { _, _ -> null })
        assertNull(fullCloudDocument(file, "text/markdown", expected.size - 1) { _, _ -> null })
        assertNull(fullCloudDocument(file, "application/pdf", expected.size) { _, _ -> DocumentText("incomplete", 10, true) })
        val split = splitCloudDocument("a".repeat(4095) + "😀" + text)
        assertTrue(split.none { it.last().isHighSurrogate() })
        assertEquals("a".repeat(4095) + "😀" + text, split.joinToString(""))
    }

    @Test
    fun chunkStream_largeFileRoundTripAndShortReads() = runBlocking {
        val raw = ByteArray(7 * 1024 * 1024 + 19) { it.toByte() }
        val output = ByteArrayOutputStream()
        sendAttachmentChunks(raw.inputStream(), raw.size, 512 * 1024) { offset, bytes ->
            assertEquals(output.size(), offset)
            assertTrue(bytes.size <= 512 * 1024)
            output.write(bytes)
        }
        assertArrayEquals(raw, output.toByteArray())
        for (size in listOf(2, 4)) {
            assertThrows(IOException::class.java) {
                runBlocking { sendAttachmentChunks(byteArrayOf(1, 2, 3).inputStream(), size, 1) { _, _ -> } }
            }
        }
    }

    @Test
    fun retryAndCancel_resumeExactChunkAndReleaseController() = runBlocking {
        val transfer = CloudAttachmentTransfer()
        var attempts = 0
        val work = async {
            transfer.run(2) {
                transfer.update(2, 2, 40, 100)
                transfer.chunk { if (++attempts < 3) throw IOException() }
                true
            }
        }
        withTimeout(5000) { transfer.progress.first { it?.failed == true } }
        assertEquals(40, transfer.progress.value?.percent)
        transfer.retry()
        assertEquals(true, work.await())
        assertEquals(3, attempts)
        assertNull(transfer.progress.value)
        val cancelled = async { transfer.run<Boolean>(1) { awaitCancellation() } }
        withTimeout(5000) { transfer.progress.first { it != null } }
        transfer.cancel()
        assertNull(withTimeout(5000) { cancelled.await() })
        assertNull(transfer.progress.value)
    }

    @Test
    fun limits_invalidOrUnboundedServerConfigurationIsRejected() {
        val config = Json.parseToJsonElement(
            """{"maxFiles":64,"maxBytes":52428800,"turnBytes":52428800,"textBytes":4194304,"chunkBytes":524288}"""
        ).jsonObject
        assertEquals(64, parseCloudAttachmentLimits(config).maxFiles)
        assertThrows(IOException::class.java) { parseCloudAttachmentLimits(JsonObject(config + ("chunkBytes" to JsonPrimitive(0)))) }
    }
}
