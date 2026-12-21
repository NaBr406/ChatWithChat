package cn.nabr.chatwithchat.data.cloud

import android.content.Context
import cn.nabr.chatwithchat.data.tool.AskUserQuestionAnswer
import cn.nabr.chatwithchat.data.tool.ToolCallingMode
import cn.nabr.chatwithchat.presentation.ui.chat.CloudComposerEntryPoint
import cn.nabr.chatwithchat.presentation.ui.chat.MainCloudConversation
import cn.nabr.chatwithchat.presentation.ui.chat.prepareCloudTurn
import dagger.hilt.android.EntryPointAccessors
import java.io.File
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue

/** Opt-in emulator fixture only. Use the same Hilt tool registry and broker as the ordinary composer. */
internal suspend fun verifyDeviceToolTurn(app: Context, profile: MainCloudProfile, email: String, password: String) = coroutineScope {
    check(android.os.Build.MODEL.contains("sdk", ignoreCase = true) && profile.trust?.isLegacyLoopbackLeaf == true)
    val connections = EntryPointAccessors.fromApplication(app, LegacyMigrationEntryPoint::class.java).accountConnections()
    val settings = EntryPointAccessors.fromApplication(app, CloudComposerEntryPoint::class.java).skillSettings()
    check(settings.fetchToolCallingMode() == ToolCallingMode.Auto && settings.fetchAutomaticStickerRepliesEnabled())
    val controller = MainCloudConversation(this, MainCloudProfileStore(File(app.cacheDir, "tool-qa-profile")), initialProfile = { profile }, connections = connections)
    try {
        controller.selectCloud(restore = false)
        controller.connect(email, password)
        val login = controller.state.first { !it.busy }
        check(login.connected && login.richTurns) { login.note }
        controller.chooseCloudModel(login.cloudModels.single().id)
        val target = controller.state.value
        val answer = launch {
            val prompt = checkNotNull(connections.state.first { it.prompt != null }.prompt)
            assertEquals("ask_user_question", prompt.approval.name)
            connections.decide(prompt, true)
            val pending = connections.questions.queued.first { it.isNotEmpty() }.single()
            assertEquals(CLOUD_QUESTION_CHAT_ID, pending.chatId)
            assertEquals("Which size?", pending.questions.single().question)
            assertTrue(connections.questions.submit(pending.requestId, listOf(AskUserQuestionAnswer("Size", listOf("M")))))
        }
        check(controller.prepareCloudTurn(app, target, "CWC-QA-DEVICE-TOOLS", emptyList(), emptyList()) { text, options ->
            controller.startCloudChat(text, target, options)
        })
        val done = withTimeout(45_000) { controller.state.first { !it.busy } }
        answer.cancel()
        val result = checkNotNull(done.runs.singleOrNull()) { done.note }
        val expected = listOf("ask_user_question", "search_stickers", "send_sticker")
        assertEquals(result.text + " " + result.toolEvents, expected, result.toolEvents.filter { it.status == "succeeded" }.map { it.name })
        assertTrue(result.toolEvents.any { it.sticker?.isBuiltin() == true })
        assertEquals("CWC-QA-TOOLS-OK", result.text)
        controller.openThread(checkNotNull(done.conversationId))
        val restored = controller.state.first { !it.busy }.runs.single()
        assertEquals(result.toolEvents, restored.toolEvents)
    } finally {
        controller.close()
    }
}
