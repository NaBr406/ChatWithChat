package cn.nabr.chatwithchat.data.cloud

import java.io.File
import java.nio.file.Files
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MainCloudMemoryCacheStoreTest {

    private class InMemorySessionKeys : CloudSessionKeyStore {
        private var secret: SecretKey? = null

        override fun key(create: Boolean): SecretKey? {
            if (secret == null && create) {
                secret = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
            }
            return secret
        }

        override fun clear() {
            secret = null
        }
    }

    private val profileA = MainCloudProfile(CloudChatOrigin.parse("https://chat.example.com"))
    private val profileB = MainCloudProfile(CloudChatOrigin.parse("https://other.example.com"))
    private val scopeA = "account:user_alpha"
    private val scopeB = "account:user_beta"

    @Test
    fun writeAndReadRoundTripBindsToProfileAndAccountScope() {
        val dir = Files.createTempDirectory("cwc-mem-cache-test").toFile()
        try {
            val file = File(dir, MAIN_CLOUD_MEMORY_OVERVIEW_CACHE_FILE)
            val store = MainCloudMemoryCacheStore(file, InMemorySessionKeys())
            val overview = CloudAccountMemoryOverview(
                fingerprint = "0123456789abcdef0123456789abcdef",
                generatedAt = "2026-12-25T14:00:00Z",
                overview = "Prefers concise Chinese answers and is building ChatWithChat.",
                sections = listOf(
                    CloudAccountMemoryOverviewSection("偏好", listOf("简洁中文回复", "避免冗长解释")),
                    CloudAccountMemoryOverviewSection("项目", listOf("开发 ChatWithChat"))
                ),
                sourceCount = 2,
                noteCount = 1
            )
            val cache = CloudMemoryOverviewCache.from(overview, cachedAtMs = 1735100000000L)
            assertTrue(store.write(profileA, scopeA, cache))

            // Ciphertext on disk must not contain plaintext overview text.
            val rawDisk = file.readText(Charsets.ISO_8859_1)
            assertFalse(rawDisk.contains("ChatWithChat"))
            assertFalse(rawDisk.contains("0123456789abcdef"))

            val loaded = store.read(profileA, scopeA)
            assertNotNull(loaded)
            assertEquals(overview, loaded!!.toOverview())

            // AAD rejects wrong account scope or different origin.
            assertNull(store.read(profileA, scopeB))
            assertNull(store.read(profileB, scopeA))

            // Clearing removes cached file and key.
            assertTrue(store.clear())
            assertNull(store.read(profileA, scopeA))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun rejectsMalformedFingerprint() {
        val invalid = CloudMemoryOverviewCache(
            cachedAtMs = 1735100000000L,
            fingerprint = "not-hex!",
            generatedAt = "2026-12-25T14:00:00Z",
            overview = "hello"
        )
        assertFalse(invalid.valid())
    }
}
