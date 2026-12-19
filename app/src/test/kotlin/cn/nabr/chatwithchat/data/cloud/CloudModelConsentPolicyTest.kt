package cn.nabr.chatwithchat.data.cloud

import cn.nabr.chatwithchat.data.database.entity.PlatformV2
import cn.nabr.chatwithchat.data.model.ApiProtocol
import cn.nabr.chatwithchat.data.model.ClientType
import java.io.File
import okhttp3.Cookie
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CloudModelConsentPolicyTest {
    @get:Rule val files = TemporaryFolder()
    private val local = PlatformV2(uid = "synthetic-local", name = "Synthetic model", compatibleType = ClientType.CUSTOM,
        apiProtocol = ApiProtocol.OPENAI_CHAT_COMPLETIONS, apiUrl = "https://provider.example.com/openai/v1",
        model = "example-chat", token = "synthetic-unused-key-123456789", systemPrompt = "not included in a plan")

    @Test
    fun preservesExactUpstreamRouteAndExcludesSecretsAndPrivateTransport() {
        val valid = checkNotNull(prepareCloudModel(local, local.model))
        assertEquals("https://provider.example.com/openai/v1", valid.baseUrl)
        assertFalse(valid.toString().contains(checkNotNull(local.token)))
        assertFalse(valid.toString().contains(checkNotNull(local.systemPrompt)))
        assertNull(prepareCloudModel(local.copy(customHeaders = "X-Custom: synthetic-only"), local.model))
        assertNull(prepareCloudModel(local.copy(isFullApiUrl = true), local.model))
        assertNull(prepareCloudModel(local.copy(apiUrl = "https://127.0.0.1:8080/v1"), local.model))
        assertNull(prepareCloudModel(local.copy(apiUrl = "https://provider.example.com/v1?token=synthetic"), local.model))
        assertNull(prepareCloudModel(local.copy(token = "short"), local.model))
        assertNull(prepareCloudModel(local.copy(apiProtocol = ApiProtocol.OPENAI_RESPONSES), local.model))
    }

    @Test
    fun nativeMessagesAndGeminiAreIndependentlyCapabilityGated() {
        val native = local.copy(apiUrl = "https://provider.example.com", apiProtocol = ApiProtocol.ANTHROPIC_MESSAGES)
        assertNull(prepareCloudModel(native, "claude-fixture", setOf("openai")))
        val anthropic = checkNotNull(prepareCloudModel(native, "claude-fixture", setOf("anthropic")))
        assertEquals("anthropic", anthropic.protocol)
        assertEquals("https://provider.example.com/v1", anthropic.baseUrl)
        val google = native.copy(apiProtocol = ApiProtocol.GOOGLE_GENERATIVE_AI)
        assertNull(prepareCloudModel(google, "gemini-fixture", setOf("anthropic")))
        assertNull(prepareCloudModel(google, "publishers/not-a-model", setOf("gemini")))
        val gemini = checkNotNull(prepareCloudModel(google, "gemini-fixture", setOf("gemini")))
        assertEquals("gemini", gemini.protocol)
        assertEquals("https://provider.example.com/v1beta", gemini.baseUrl)
    }

    @Test
    fun optInMetadataIsEncryptedAndRemovedWithTheDeviceSession() {
        val at = MainCloudProfile(CloudChatOrigin.parse("https://instance.example.com"))
        val meta = CloudModelRef("11111111-1111-1111-1111-111111111111", "synthetic consent label", "synthetic-model",
            1, "https://provider.example.com/v1", "openai")
        val consent = CloudModelLink("local-platform", meta)
        val bearer = Cookie.Builder().hostOnlyDomain(at.origin.host).path("/").secure().httpOnly()
            .name(CLOUD_SESSION_COOKIE_NAME).value("not-a-real-token").expiresAt(System.currentTimeMillis() + 60_000).build()
        val keys = InMemorySessionKeys()
        val file = File(files.root, "secure")
        val storage = MainCloudSessionStore(file, keys)
        storage.write(at, MainCloudSavedSession("account:synthetic", bearer, listOf(consent)))
        val persisted = (MainCloudSessionStore(file, keys).read(at) as MainCloudSessionRead.Valid).value
        assertEquals(listOf(consent), persisted.modelLinks)
        assertFalse(file.readBytes().toString(Charsets.ISO_8859_1).contains(meta.label))
        val replay = file.readBytes()
        storage.clear()
        file.writeBytes(replay)
        assertSame(MainCloudSessionRead.Invalid, storage.read(at))
        assertNotNull(prepareCloudModel(local, local.model))
    }
}
