package cn.nabr.chatwithchat.data.cloud

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import cn.nabr.chatwithchat.presentation.ui.chat.CloudComposerEntryPoint
import cn.nabr.chatwithchat.presentation.ui.chat.MainCloudConversation
import cn.nabr.chatwithchat.presentation.ui.chat.prepareCloudTurn
import kotlinx.coroutines.flow.first
import dagger.hilt.android.EntryPointAccessors
import java.io.File
import java.util.Base64
import java.util.UUID
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Explicitly opt in on owned clean AVDs with adb reverse to the CWC synthetic fixture. */
@RunWith(AndroidJUnit4::class)
class AndroidCloudAccountRuntimeTest {
    @Test
    fun actualAndroidTlsAndSecureDeviceSession() = runBlocking<Unit> {
        val params = InstrumentationRegistry.getArguments()
        assumeTrue(params.getString("cwcQaMode") == "synthetic-local-only")
        val phase = checkNotNull(params.getString("cwcQaPhase"))
        check(phase in setOf("owner", "peer", "owner-cold", "composer", "tools", "real", "documents", "check-sync", "restore-version"))
        val runId = checkNotNull(params.getString("cwcQaRun"))
        UUID.fromString(runId)
        val email = "android-fixture-" + runId + "@example.invalid"
        val password = "synthetic-test-not-a-real-password-" + runId
        val bytes = Base64.getUrlDecoder().decode(checkNotNull(params.getString("cwcQaPem")))
        val trust = CloudChatTlsTrust.parse(bytes)
        assertTrue(trust.isLegacyLoopbackLeaf)
        assertTrue(trust.matchesFingerprint(checkNotNull(params.getString("cwcQaPin"))))
        val account = MainCloudProfile(CloudChatOrigin.parse("https://127.0.0.1:28787"), trust)
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = File(context.noBackupFilesDir, "isolated-instrumentation-session-" + runId)
        val keys = AndroidCloudSessionKeys("cwc.qa.android." + runId)
        val vault = MainCloudSessionStore(file, keys)
        withTimeout(if (phase in setOf("real", "documents")) 240_000L else 90_000L) {
            when (phase) {
                "documents" -> uploadRealDocuments(context, account, runId)
                "check-sync", "restore-version" -> checkPeerVersion(account, email, password, phase == "restore-version")
                "real" -> compareRealModel(context, account, email, password)
                "tools" -> verifyDeviceToolTurn(context, account, email, password)
                "composer" -> {
                    // Exercise both ordinary send paths against the real TLS/PG queue, not just the DTO.
                    val controller = MainCloudConversation(this, MainCloudProfileStore(File(context.cacheDir, "profile-$runId")), initialProfile = { account })
                    try {
                        controller.selectCloud(restore = false)
                        controller.connect(email, password)
                        val signedIn = controller.state.first { !it.busy }
                        assertTrue(signedIn.note, signedIn.connected && signedIn.richTurns)
                        assertEquals(email, signedIn.accountEmail)
                        controller.chooseCloudModel(signedIn.cloudModels.single().id)
                        val initial = controller.state.value
                        assertTrue(controller.prepareCloudTurn(context, initial, "Second synthetic Android", emptyList(), emptyList()) { input, options ->
                            controller.startCloudChat(input, initial, options)
                        })
                        val first = controller.state.first { !it.busy }
                        assertFalse(first.note, first.unresolved)
                        assertEquals("first thought", first.runs.single().reasoning)
                        assertTrue(controller.prepareCloudTurn(context, first, "Next question", emptyList(), emptyList(), submit = controller::send))
                        val second = controller.state.first { !it.busy }
                        assertEquals(listOf("Second synthetic Android", "Next question"), second.runs.map { it.input })
                        val original = second.runs.last()
                        assertTrue(controller.prepareCloudTurn(context, second, "Edited question", emptyList(), emptyList(), original) { input, options ->
                            controller.branch(original, input, options)
                        })
                        val fork = controller.state.first { !it.busy }
                        assertFalse(fork.note, fork.unresolved)
                        assertEquals(second.conversationId, fork.conversationId)
                        assertEquals(listOf("Second synthetic Android", "Edited question"), fork.runs.map { it.input })
                        val latest = fork.runs.last()
                        assertEquals(original.id, latest.versions?.previous)
                        assertTrue(controller.changeVersion(latest, target = original.id))
                        assertEquals("Next question", controller.state.first { !it.busy }.runs.last().input)
                        controller.openThread(checkNotNull(second.conversationId))
                        assertEquals("Next question", controller.state.first { !it.busy }.runs.last().input)
                        val current = controller.state.value.runs.last()
                        assertTrue(controller.changeVersion(current, text = "Edited answer", thoughts = "Edited note"))
                        val manual = controller.state.first { !it.busy }.runs.last()
                        assertEquals("Edited answer", manual.text)
                        assertEquals("Edited note", manual.reasoning)
                        assertEquals(3, manual.versions?.total)
                    } finally {
                        controller.close()
                    }
                }
                "owner" -> {
                    val client = CloudChatClient.registerAccount(account, "Synthetic Android owner", email, password,
                        null, CloudRegistrationOffer.Open)
                    try {
                        client.addModel(CloudModelUploadPlan("synthetic-provider", "Synthetic Android model",
                            "https://provider.example.com/openai/v1", "synthetic-chat"),
                            "not-a-real-provider-key-" + runId)
                        client.createThread("Android CWC " + runId)
                        vault.write(account, checkNotNull(client.resumableSession()))
                        assertTrue(vault.read(account) is MainCloudSessionRead.Valid)
                    } finally { client.clearSession() }
                }
                "peer" -> {
                    val client = CloudChatClient.signInAccount(email, password, account.origin, trust, trust.fingerprint)
                    try {
                        val devices = client.listDevices()
                        assertEquals(2, devices.size)
                        if (android.os.Build.MODEL.matches(Regex("[A-Za-z0-9 ._+-]{1,60}"))) {
                            assertEquals(android.os.Build.MODEL, devices.single { it.current }.name)
                        }
                        val model = client.listModels().single()
                        assertEquals("synthetic-chat", model.upstreamModel)
                        val room = client.listThreads().single()
                        assertTrue(client.richTurns)
                        val builder = EntryPointAccessors.fromApplication(context.applicationContext, CloudComposerEntryPoint::class.java).turnContextBuilder()
                        val prompt = builder.build(model)
                        val draft = CloudChatDraft(UUID.randomUUID().toString(), room.revision, "Second synthetic Android", model.id, context = prompt)
                        val run = client.createRun(room.id, draft).run
                        var live = run
                        val thoughts = mutableListOf<String>()
                        client.followRun(run.id, run.lastSeq) {
                            live = live.applyEvent(it)
                            if (it.type == "reasoning") thoughts.add(live.reasoning)
                        }
                        assertEquals(listOf("first ", "first thought"), thoughts)
                        val replay = mutableListOf<CloudChatEvent>()
                        client.followRun(run.id, live.lastSeq - 2) { replay.add(it) }
                        assertEquals(listOf("delta", "status"), replay.map { it.type })
                        val result = client.getThread(room.id).runs.single()
                        assertEquals("succeeded", result.status)
                        assertEquals("CWC-SYNTHETIC-OK", result.text.trim())
                        assertEquals("first thought", result.reasoning)
                        assertEquals(model.id, result.modelConfigId)
                    } finally { client.clearSession() }
                }
                "owner-cold" -> {
                    val saved = (vault.read(account) as MainCloudSessionRead.Valid).value
                    val client = CloudChatClient.resumeAccount(account, saved)
                    try {
                        val room = client.listThreads().single()
                        val result = client.getThread(room.id).runs.single()
                        assertEquals("Second synthetic Android", result.input)
                        assertEquals("CWC-SYNTHETIC-OK", result.text.trim())
                        assertEquals("first thought", result.reasoning)
                        val other = client.listDevices().single { !it.current }
                        client.revokeDevice(other)
                        assertFalse(client.listDevices().any { it.id == other.id })
                    } finally {
                        vault.clear()
                        client.signOut()
                    }
                }
            }
        }
    }
}
