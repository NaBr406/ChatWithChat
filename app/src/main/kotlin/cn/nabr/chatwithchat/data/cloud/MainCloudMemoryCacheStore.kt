package cn.nabr.chatwithchat.data.cloud

import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

internal const val MAIN_CLOUD_MEMORY_OVERVIEW_CACHE_FILE = "cloud-memory-overview-cache-v1"

@Serializable
internal data class CloudMemoryOverviewCache(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val cachedAtMs: Long,
    val fingerprint: String,
    val generatedAt: String,
    val overview: String,
    val sections: List<CloudAccountMemoryOverviewSection> = emptyList(),
    val sourceCount: Int = 0,
    val noteCount: Int = 0
) {
    fun valid(): Boolean =
        schemaVersion == CURRENT_SCHEMA_VERSION &&
            cachedAtMs > 0L &&
            fingerprint.matches(fingerprintFormat) &&
            generatedAt.length in 1..40 &&
            overview.length <= 4000 &&
            sections.size <= 16 &&
            sections.all { section ->
                section.title.isNotBlank() &&
                    section.title.length <= 100 &&
                    section.items.size <= 32 &&
                    section.items.all { item -> item.isNotBlank() && item.length <= 600 }
            } &&
            sourceCount >= 0 &&
            noteCount >= 0

    fun toOverview(): CloudAccountMemoryOverview = CloudAccountMemoryOverview(
        fingerprint = fingerprint,
        generatedAt = generatedAt,
        overview = overview,
        sections = sections,
        sourceCount = sourceCount,
        noteCount = noteCount
    )

    companion object {
        const val CURRENT_SCHEMA_VERSION = 1
        private val fingerprintFormat = Regex("[0-9a-f]{16,64}")

        fun from(overview: CloudAccountMemoryOverview, cachedAtMs: Long = System.currentTimeMillis()): CloudMemoryOverviewCache =
            CloudMemoryOverviewCache(
                cachedAtMs = cachedAtMs,
                fingerprint = overview.fingerprint,
                generatedAt = overview.generatedAt,
                overview = overview.overview,
                sections = overview.sections,
                sourceCount = overview.sourceCount,
                noteCount = overview.noteCount
            )
    }
}

private const val MEMORY_CACHE_WIRE_VERSION = 1
private const val MEMORY_CACHE_IV_BYTES = 12
private const val MEMORY_CACHE_GCM_TAG_BITS = 128
private const val MAX_MEMORY_OVERVIEW_CACHE_BYTES = 256 * 1024

internal class MainCloudMemoryCacheStore(
    private val overviewFile: File,
    private val keys: CloudSessionKeyStore = AndroidCloudSessionKeys("cwc.cloud.memory.overview.cache.v1")
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Synchronized
    fun read(profile: MainCloudProfile, accountScope: String): CloudMemoryOverviewCache? {
        if (!accountScope.matches(cloudAccountScopePattern)) return null
        val plain = readEncrypted(overviewFile, MAX_MEMORY_OVERVIEW_CACHE_BYTES, aad(profile, accountScope))
            ?: return null
        return try {
            val decoded = json.decodeFromString(CloudMemoryOverviewCache.serializer(), plain.decodeToString())
            decoded.takeIf { it.valid() }
        } catch (_: Exception) {
            null
        } finally {
            plain.fill(0)
        }
    }

    @Synchronized
    fun write(profile: MainCloudProfile, accountScope: String, cache: CloudMemoryOverviewCache): Boolean {
        if (!accountScope.matches(cloudAccountScopePattern) || !cache.valid()) return false
        val plain = json.encodeToString(CloudMemoryOverviewCache.serializer(), cache).encodeToByteArray()
        return try {
            writeEncrypted(overviewFile, ".cloud-memory-overview-", MAX_MEMORY_OVERVIEW_CACHE_BYTES, aad(profile, accountScope), plain)
        } finally {
            plain.fill(0)
        }
    }

    @Synchronized
    fun clear(): Boolean {
        val clearedKey = runCatching { keys.clear() }.isSuccess
        val clearedFile = runCatching { Files.deleteIfExists(overviewFile.toPath()) }.isSuccess
        return clearedKey || clearedFile
    }

    private fun readEncrypted(file: File, maxBytes: Int, associatedData: ByteArray): ByteArray? {
        val path = file.toPath()
        val bytes = try {
            if (Files.notExists(path, NOFOLLOW_LINKS) || !Files.isRegularFile(path, NOFOLLOW_LINKS)) return null
            Files.newInputStream(path, NOFOLLOW_LINKS).use { input ->
                val buffer = ByteArray(maxBytes + 1)
                var size = 0
                while (size < buffer.size) {
                    val count = input.read(buffer, size, buffer.size - size)
                    if (count <= 0) break
                    size += count
                }
                buffer.copyOf(size)
            }
        } catch (_: Exception) {
            return null
        }
        if (bytes.size !in (1 + MEMORY_CACHE_IV_BYTES + MEMORY_CACHE_GCM_TAG_BITS / 8 + 1)..maxBytes ||
            bytes[0].toInt() != MEMORY_CACHE_WIRE_VERSION
        ) return null
        val key = runCatching { keys.key(create = false) }.getOrNull() ?: return null
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(MEMORY_CACHE_GCM_TAG_BITS, bytes, 1, MEMORY_CACHE_IV_BYTES))
                updateAAD(associatedData)
            }
            cipher.doFinal(bytes, 1 + MEMORY_CACHE_IV_BYTES, bytes.size - 1 - MEMORY_CACHE_IV_BYTES)
        } catch (_: Exception) {
            null
        }
    }

    private fun writeEncrypted(
        file: File,
        prefix: String,
        maxBytes: Int,
        associatedData: ByteArray,
        plain: ByteArray
    ): Boolean {
        return try {
            val key = keys.key(create = true) ?: return false
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key)
            cipher.updateAAD(associatedData)
            val iv = cipher.iv
            if (iv.size != MEMORY_CACHE_IV_BYTES) return false
            val wire = byteArrayOf(MEMORY_CACHE_WIRE_VERSION.toByte()) + iv + cipher.doFinal(plain)
            if (wire.size > maxBytes) return false
            val path = file.toPath()
            val parent = path.parent ?: return false
            val temp = Files.createTempFile(parent, prefix, ".tmp")
            try {
                temp.toFile().outputStream().use { output ->
                    output.write(wire)
                    output.fd.sync()
                }
                Files.move(temp, path, ATOMIC_MOVE, REPLACE_EXISTING)
            } finally {
                Files.deleteIfExists(temp)
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun aad(profile: MainCloudProfile, accountScope: String): ByteArray =
        (
            "cwc.android.cloud.memory-overview.1\u0000" +
                profile.origin.canonical + "\u0000" +
                (profile.trust?.fingerprint ?: "system") + "\u0000" +
                accountScope
            ).toByteArray(Charsets.US_ASCII)
}
