package cn.nabr.chatwithchat.data.cloud

import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class MainCloudBootstrapCacheStoreTest {
    @get:Rule val temporary = TemporaryFolder()

    private val origin = CloudChatOrigin.parse("https://account.example.invalid:8443")
    private val profile = MainCloudProfile(origin)
    private val accountA = "account:user-alpha"
    private val accountB = "account:user-beta"
    private val sampleModel = CloudModelRef(
        id = "11111111-1111-4111-8111-111111111111",
        label = "Primary Model",
        upstreamModel = "gpt-5-mini",
        revision = 2,
        baseUrl = "https://api.openai.com/v1",
        protocol = "openai"
    )
    private val sampleCache = CloudBootstrapCache(
        cachedAtMs = 1_700_000_000_000L,
        etag = "\"0123456789abcdef0123456789abcdef\"",
        capabilities = CloudCapabilitiesCache(
            supportsDeviceSessions = true,
            byok = true,
            richTurns = true,
            byokProtocols = setOf("openai")
        ),
        accountEmail = "alpha@example.invalid",
        accountName = "Alpha",
        avatarEditable = true,
        cloudModels = listOf(sampleModel),
        answerRole = CloudAnswerRole(sampleModel.id, 1),
        selectedCloudModelId = sampleModel.id,
        selectedCloudModelIds = listOf(sampleModel.id),
        cloudReasoning = mapOf(sampleModel.id to "HIGH")
    )

    @Test
    fun encryptedReadWriteIsBoundToOriginAndAccountScope() {
        val bootstrapFile = File(temporary.root, MAIN_CLOUD_BOOTSTRAP_CACHE_FILE)
        val avatarFile = File(temporary.root, MAIN_CLOUD_AVATAR_CACHE_FILE)
        val keys = InMemorySessionKeys()
        val store = MainCloudBootstrapCacheStore(bootstrapFile, avatarFile, keys)

        assertTrue(store.write(profile, accountA, sampleCache))
        val raw = bootstrapFile.readBytes().toString(Charsets.ISO_8859_1)
        assertFalse(raw.contains("alpha@example.invalid"))
        assertFalse(raw.contains("Primary Model"))
        assertFalse(raw.contains("0123456789abcdef"))

        assertEquals(sampleCache, store.read(profile, accountA))
        assertNull(store.read(profile, accountB))
        assertNull(store.read(MainCloudProfile(CloudChatOrigin.parse("https://other.example.invalid:8443")), accountA))
    }

    @Test
    fun tamperedOrClearedCacheFailsClosedAndBlocksReplay() {
        val bootstrapFile = File(temporary.root, MAIN_CLOUD_BOOTSTRAP_CACHE_FILE)
        val avatarFile = File(temporary.root, MAIN_CLOUD_AVATAR_CACHE_FILE)
        val keys = InMemorySessionKeys()
        val store = MainCloudBootstrapCacheStore(bootstrapFile, avatarFile, keys)

        assertTrue(store.write(profile, accountA, sampleCache))
        val original = bootstrapFile.readBytes()
        val tampered = original.copyOf().apply { this[lastIndex] = (this[lastIndex].toInt() xor 1).toByte() }
        bootstrapFile.writeBytes(tampered)
        assertNull(store.read(profile, accountA))

        bootstrapFile.writeBytes(original)
        assertNotNull(store.read(profile, accountA))
        assertTrue(store.clear())
        assertNull(store.read(profile, accountA))

        // Copying old ciphertext back after key rotation/clear must still fail closed.
        bootstrapFile.writeBytes(original)
        assertNull(store.read(profile, accountA))
    }

    @Test
    fun avatarCacheEncryptsIsolatesAndClears() {
        val bootstrapFile = File(temporary.root, MAIN_CLOUD_BOOTSTRAP_CACHE_FILE)
        val avatarFile = File(temporary.root, MAIN_CLOUD_AVATAR_CACHE_FILE)
        val keys = InMemorySessionKeys()
        val store = MainCloudBootstrapCacheStore(bootstrapFile, avatarFile, keys)
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 1, 2, 3, 4)

        assertTrue(store.writeAvatar(profile, accountA, png))
        assertArrayEquals(png, store.readAvatar(profile, accountA))
        assertNull(store.readAvatar(profile, accountB))
        assertTrue(store.writeAvatar(profile, accountA, null))
        assertNull(store.readAvatar(profile, accountA))
    }
}
