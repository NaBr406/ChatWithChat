package cn.nabr.chatwithchat.data.schedule

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import cn.nabr.chatwithchat.data.database.entity.ChatRoomV2
import cn.nabr.chatwithchat.data.database.entity.PlatformV2
import cn.nabr.chatwithchat.data.model.ClientType
import cn.nabr.chatwithchat.di.DatabaseModule
import java.net.InetAddress
import java.net.ServerSocket
import java.time.LocalDateTime
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.flow.first
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ScheduledReplyInstrumentedTest {
    @Test
    fun workManagerDeliversUpdatedPromptToModelAndAppendsReplyToOwningChat() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val marker = UUID.randomUUID().toString()
        val reply = "Reply for $marker"
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { server ->
            server.soTimeout = 90000
            val received = CompletableDeferred<Unit>()
            val serving = launch(Dispatchers.IO) {
                while (!server.isClosed) {
                    val connection = try {
                        server.accept()
                    } catch (error: java.net.SocketException) {
                        if (server.isClosed) break else throw error
                    }
                    connection.use { socket ->
                        socket.soTimeout = 15000
                        val input = socket.getInputStream().buffered()
                        fun headerLine(): String = buildString {
                            while (true) {
                                val byte = input.read()
                                require(byte >= 0)
                                if (byte == 10) break
                                if (byte != 13) append(byte.toChar())
                            }
                        }
                        val headers = generateSequence { headerLine().takeIf(String::isNotEmpty) }.toList()
                        val size = headers.first { it.startsWith("Content-Length:", ignoreCase = true) }.substringAfter(':').trim().toInt()
                        val body = ByteArray(size)
                        java.io.DataInputStream(input).readFully(body)
                        val event = """{"id":"test","model":"test","object":"chat.completion.chunk","created":1,"choices":[{"index":0,"delta":{"content":"$reply"},"finish_reason":"stop"}]}"""
                        val data = "data: $event\n\ndata: [DONE]\n\n"
                        socket.getOutputStream().write(
                            (
                                "HTTP/1.1 200 OK\r\nContent-Type: text/event-stream\r\nContent-Length: " +
                                    data.toByteArray().size + "\r\nConnection: close\r\n\r\n" + data
                                ).toByteArray()
                        )
                        if (body.decodeToString().contains("Echo $marker")) received.complete(Unit)
                    }
                }
            }
            val db = DatabaseModule.provideChatDatabaseV2(context)
            try {
                val platform = PlatformV2(
                    name = "Schedule test",
                    compatibleType = ClientType.CUSTOM,
                    enabled = true,
                    apiUrl = "http://127.0.0.1:${server.localPort}/v1",
                    token = "local-only",
                    model = "test"
                )
                db.platformDao().addPlatform(platform)
                val roomId = db.chatRoomDao().addChatRoom(ChatRoomV2(title = "Schedule test $marker", enabledPlatform = listOf(platform.uid))).toInt()
                try {
                    val store = ChatTaskStore(db, context)
                    val task = store.create(roomId, marker, "Test", "Original", "once " + LocalDateTime.now().plusSeconds(6).withNano(0))
                    store.update(roomId, marker, prompt = "Echo $marker")
                    withTimeout(90000) { received.await() }
                    withTimeout(45000) {
                        while (store.get(marker)?.lastStatus == null || store.get(marker)?.lastStatus == ChatTaskStore.RUNNING) delay(200)
                    }
                    val messages = db.messageDao().loadMessages(roomId)
                    assertEquals(listOf("Echo $marker", reply), messages.map { it.content })
                    assertEquals("已完成", store.get(marker)?.lastStatus)
                    assertEquals(null, store.get(marker)?.nextRunAt)
                    val history = db.scheduledTaskRunDao().observe(marker).first()
                    assertEquals(1, history.size)
                    assertEquals("已完成", history.single().status)
                    assertEquals(reply, history.single().resultText)
                    assertEquals(null, history.single().error)
                    assertTrue(history.single().finishedAt != null)
                    assertEquals(null, store.claim(marker, requireNotNull(task.nextRunAt)))
                } finally {
                    db.scheduledTaskDao().delete(roomId, marker)
                    db.chatRoomDao().deleteChatRooms(*db.chatRoomDao().getHistoryByIds(listOf(roomId)).toTypedArray())
                    db.platformDao().getPlatforms().firstOrNull { it.uid == platform.uid }?.let { db.platformDao().deletePlatform(it) }
                }
            } finally {
                server.close()
                serving.join()
                db.close()
            }
        }
    }
}
