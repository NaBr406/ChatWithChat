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

internal const val MAIN_CLOUD_BOOTSTRAP_CACHE_FILE = "cloud-bootstrap-cache-v1"
internal const val MAIN_CLOUD_AVATAR_CACHE_FILE = "cloud-avatar-cache-v1"

@Serializable
internal data class CloudCapabilitiesCache(
    val supportsDeviceSessions: Boolean = false,
    val devicesAvailable: Boolean = false,
    val byok: Boolean = false,
    val richTurns: Boolean = false,
    val turnVersions: Boolean = false,
    val deviceInference: Boolean = false,
    val contextCheckpoints: Boolean = false,
    val deviceCompaction: Boolean = false,
    val accountSkillsAvailable: Boolean = false,
    val byokProtocols: Set<String> = emptySet(),
    val supportsByokHeaders: Boolean = false,
    val supportsFullOpenAiUrl: Boolean = false,
    val answerRoleAvailable: Boolean = false,
    val nativeMemoryRoles: Set<String> = emptySet(),
    val memoryAvailable: Boolean? = null,
    val deleteAvailable: Boolean? = null,
    val renameAvailable: Boolean = false,
    val continuationAvailable: Boolean? = null,
    val accountRecallAvailable: Boolean = false,
    val accountMemoryControls: Boolean = false,
    val accountMemoryOverviewAvailable: Boolean = false,
    val accountUsageAvailable: Boolean = false,
    val autoTitleAvailable: Boolean = false,
    val cloudScheduledTaskTools: Boolean = false,
    val cloudMemoryTools: Boolean = false,
    val taskRecommendationsAvailable: Boolean = false,
    val scheduledTaskEndAtAvailable: Boolean = false,
    val runInputMaxUtf8Bytes: Int? = null
)

/**
 * Non-secret account configuration snapshot used only for cold-start hydration and offline read-only display.
 * Never stores session cookies, provider API keys, MCP auth tokens, or skill package bodies.
 */
@Serializable
internal data class CloudBootstrapCache(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val cachedAtMs: Long,
    val etag: String? = null,
    val capabilities: CloudCapabilitiesCache = CloudCapabilitiesCache(),
    val accountEmail: String? = null,
    val accountName: String? = null,
    val avatarEditable: Boolean = false,
    val profileEditable: Boolean = false,
    val passwordChangeAvailable: Boolean = false,
    val cloudModels: List<CloudModelRef> = emptyList(),
    val answerRole: CloudAnswerRole? = null,
    val nativeMemory: CloudNativeMemory? = null,
    val accountRecall: CloudAccountRecall? = null,
    val selectedCloudModelId: String? = null,
    val selectedCloudModelIds: List<String> = emptyList(),
    val cloudReasoning: Map<String, String> = emptyMap(),
    val skillLibraryJson: String? = null,
    val taskRecommendationSettings: CloudTaskRecommendationSettings? = null,
    val taskRecommendations: List<CloudTaskRecommendation> = emptyList()
) {
    fun valid(): Boolean =
        schemaVersion == CURRENT_SCHEMA_VERSION &&
            cachedAtMs > 0L &&
            (etag == null || etag.matches(bootstrapEtagFormat)) &&
            cloudModels.size <= 64 &&
            cloudModels.distinctBy { it.id }.size == cloudModels.size &&
            cloudModels.all { it.valid() } &&
            (answerRole == null || answerRole.revision >= 0) &&
            (nativeMemory == null || nativeMemory.revision >= 0) &&
            (accountRecall == null || accountRecall.revision >= 0)

    companion object {
        const val CURRENT_SCHEMA_VERSION = 1
        private val bootstrapEtagFormat = Regex("\"[0-9a-f]{16,64}\"")
    }
}

private const val CACHE_WIRE_VERSION = 1
private const val CACHE_IV_BYTES = 12
private const val CACHE_GCM_TAG_BITS = 128
private const val MAX_BOOTSTRAP_CACHE_BYTES = 512 * 1024
private const val MAX_AVATAR_CACHE_BYTES = 320 * 1024

internal class MainCloudBootstrapCacheStore(
    private val bootstrapFile: File,
    private val avatarFile: File = File(bootstrapFile.parentFile, MAIN_CLOUD_AVATAR_CACHE_FILE),
    private val keys: CloudSessionKeyStore = AndroidCloudSessionKeys("cwc.cloud.bootstrap.cache.v1")
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Synchronized
    fun read(profile: MainCloudProfile, accountScope: String): CloudBootstrapCache? {
        if (!accountScope.matches(cloudAccountScopePattern)) return null
        val plain = readEncrypted(bootstrapFile, MAX_BOOTSTRAP_CACHE_BYTES, aad("bootstrap", profile, accountScope))
            ?: return null
        return try {
            val decoded = json.decodeFromString(CloudBootstrapCache.serializer(), plain.decodeToString())
            decoded.takeIf { it.valid() }
        } catch (_: Exception) {
            null
        } finally {
            plain.fill(0)
        }
    }

    @Synchronized
    fun write(profile: MainCloudProfile, accountScope: String, cache: CloudBootstrapCache): Boolean {
        if (!accountScope.matches(cloudAccountScopePattern) || !cache.valid()) return false
        val plain = json.encodeToString(CloudBootstrapCache.serializer(), cache).encodeToByteArray()
        return try {
            writeEncrypted(
                bootstrapFile,
                ".cloud-bootstrap-",
                MAX_BOOTSTRAP_CACHE_BYTES,
                aad("bootstrap", profile, accountScope),
                plain
            )
        } finally {
            plain.fill(0)
        }
    }

    @Synchronized
    fun readAvatar(profile: MainCloudProfile, accountScope: String): ByteArray? {
        if (!accountScope.matches(cloudAccountScopePattern)) return null
        return readEncrypted(avatarFile, MAX_AVATAR_CACHE_BYTES, aad("avatar", profile, accountScope))
    }

    @Synchronized
    fun writeAvatar(profile: MainCloudProfile, accountScope: String, png: ByteArray?): Boolean {
        if (!accountScope.matches(cloudAccountScopePattern)) return false
        if (png == null || png.isEmpty()) {
            return runCatching { Files.deleteIfExists(avatarFile.toPath()) }.isSuccess
        }
        if (png.size > MAX_AVATAR_CACHE_BYTES - 64) return false
        return writeEncrypted(
            avatarFile,
            ".cloud-avatar-",
            MAX_AVATAR_CACHE_BYTES,
            aad("avatar", profile, accountScope),
            png
        )
    }

    @Synchronized
    fun clear(): Boolean {
        val clearedKey = runCatching { keys.clear() }.isSuccess
        val clearedBootstrap = runCatching { Files.deleteIfExists(bootstrapFile.toPath()) }.isSuccess
        val clearedAvatar = runCatching { Files.deleteIfExists(avatarFile.toPath()) }.isSuccess
        return clearedKey || clearedBootstrap || clearedAvatar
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
        if (bytes.size !in (1 + CACHE_IV_BYTES + CACHE_GCM_TAG_BITS / 8 + 1)..maxBytes ||
            bytes[0].toInt() != CACHE_WIRE_VERSION
        ) return null
        val key = runCatching { keys.key(create = false) }.getOrNull() ?: return null
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(CACHE_GCM_TAG_BITS, bytes, 1, CACHE_IV_BYTES))
                updateAAD(associatedData)
            }
            cipher.doFinal(bytes, 1 + CACHE_IV_BYTES, bytes.size - 1 - CACHE_IV_BYTES)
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
            if (iv.size != CACHE_IV_BYTES) return false
            val wire = byteArrayOf(CACHE_WIRE_VERSION.toByte()) + iv + cipher.doFinal(plain)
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

    private fun aad(kind: String, profile: MainCloudProfile, accountScope: String): ByteArray =
        (
            "cwc.android.cloud.$kind.1\u0000" +
                profile.origin.canonical + "\u0000" +
                (profile.trust?.fingerprint ?: "system") + "\u0000" +
                accountScope
            ).toByteArray(Charsets.US_ASCII)
}
