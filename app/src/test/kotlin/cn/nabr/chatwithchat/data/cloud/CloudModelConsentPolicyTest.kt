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
        val responses = local.copy(apiProtocol = ApiProtocol.OPENAI_RESPONSES)
        assertNull(prepareCloudModel(responses, local.model))
        val plan = checkNotNull(prepareCloudModel(responses, local.model, setOf("responses")))
        assertEquals("responses", plan.protocol)
        assertEquals(valid.baseUrl, plan.baseUrl)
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
    fun explicitFullRouteAndHeadersRequireSupportAndFreshConsent() {
        val route = "https://provider.example.com/team/v2.1/chat/generate"
        val secret = "private-header-value"
        val full = local.copy(isFullApiUrl = true, apiUrl = route, customHeaders = "X-Project: $secret\nX-Client: app")
        assertNull(prepareCloudModel(full, local.model, supportsHeaders = true))
        assertNull(prepareCloudModel(full, local.model, supportsFullOpenAiUrl = true))
        val plan = checkNotNull(prepareCloudModel(full, local.model, supportsHeaders = true, supportsFullOpenAiUrl = true))
        assertEquals(route, plan.baseUrl)
        assertEquals(true, plan.isFullApiUrl)
        assertFalse(plan.toString().contains(secret))
        assertFalse(plan.toString().contains(checkNotNull(full.token)))
        val changed = full.copy(customHeaders = "X-Project: changed")
        assertFalse(plan == prepareCloudModel(changed, local.model, supportsHeaders = true, supportsFullOpenAiUrl = true))
        val standard = local.copy(isFullApiUrl = true, apiUrl = local.apiUrl + "/chat/completions")
        assertEquals(prepareCloudModel(local, local.model), prepareCloudModel(standard, local.model))
        for (invalid in listOf("https://ollama.device.invalid/v1", "https://127.0.0.1/predict", "$route?key=secret", "$route/../path", "$route/responses")) {
            assertNull(prepareCloudModel(full.copy(apiUrl = invalid), local.model, supportsHeaders = true, supportsFullOpenAiUrl = true))
        }
    }

    @Test
    fun sensitiveAndAmbiguousHeadersNeverBecomeUploadable() {
        val key = checkNotNull(local.token)
        for (bad in listOf("Host", "Authorization", "Cookie", "X-Forwarded-Host", "x-api-key", "X-Goog-Api-Key", "X-Session-Token", "X-CWC-Account-Scope")) {
            assertNull(cloudModelHeaders("$bad: value", key))
        }
        assertNull(cloudModelHeaders("X-App: $key", key))
        assertNull(cloudModelHeaders("X-App: one\nx-app: two", key))
        assertNull(cloudModelHeaders("X-App: one\r\nmalformed", key))
        assertEquals(mapOf("x-app" to "one:two"), cloudModelHeaders("X-App: one:two", key))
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
        val custom = CloudModelLink("custom", meta.copy(id = "22222222-2222-2222-2222-222222222222",
            baseUrl = "https://provider.example.com/team/v2.1/generate", isFullApiUrl = true))
        storage.write(at, MainCloudSavedSession("account:synthetic", bearer, listOf(consent, custom)))
        val persisted = (MainCloudSessionStore(file, keys).read(at) as MainCloudSessionRead.Valid).value
        assertEquals(listOf(consent, custom), persisted.modelLinks)
        assertFalse(file.readBytes().toString(Charsets.ISO_8859_1).contains(meta.label))
        val replay = file.readBytes()
        storage.clear()
        file.writeBytes(replay)
        assertSame(MainCloudSessionRead.Invalid, storage.read(at))
        assertNotNull(prepareCloudModel(local, local.model))
    }
}
