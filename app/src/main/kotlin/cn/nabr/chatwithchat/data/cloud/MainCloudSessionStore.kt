package cn.nabr.chatwithchat.data.cloud

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import okhttp3.Cookie

internal const val CLOUD_SESSION_COOKIE_NAME = "__Secure-cwc_account.session_token"
internal val cloudAccountScopePattern = Regex("account:[A-Za-z0-9_-]{1,128}")

/** Contains only the session bearer and its proven account. Never print or serialize this to logs. */
internal class MainCloudSavedSession(val accountScope: String, val cookie: Cookie,
    val modelLinks: List<CloudModelLink> = emptyList())

/** Explicit consent to rotate exactly this device provider's model, bound to this encrypted account. */
internal data class CloudModelLink(val platformUid: String, val ref: CloudModelRef) {
    fun valid(): Boolean = platformUid.matches(Regex("[a-zA-Z0-9_-]{1,128}")) && ref.valid()
}

private const val MAX_LINKS = 12
private class CloudSessionBytes : ByteArrayOutputStream() {
    fun erase() { buf.fill(0); reset() }
}


internal fun isCloudSessionCookie(cookie: Cookie, origin: CloudChatOrigin): Boolean =
    cookie.name in setOf(
        "__Secure-cwc_auth_lab.session_token",
        "__Secure-cwc_private_owner.session_token",
        CLOUD_SESSION_COOKIE_NAME
    ) && cookie.hostOnly && cookie.domain == origin.host && cookie.path == "/" &&
        cookie.httpOnly && cookie.secure && cookie.value.length in 1..3072

private const val SESSION_VERSION = 1
private const val IV_BYTES = 12
private const val GCM_TAG_BITS = 128
private const val MAX_BYTES = 16384

internal interface CloudSessionKeyStore {
    fun key(create: Boolean): SecretKey?
    fun clear()
}

internal class AndroidCloudSessionKeys(private val alias: String = "cwc.cloud.account.session.v1") : CloudSessionKeyStore {
    private fun store() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    override fun key(create: Boolean): SecretKey? {
        (store().getKey(alias, null) as? SecretKey)?.let { return it }
        if (!create) return null
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build())
            generateKey()
        }
    }

    override fun clear() {
        store().deleteEntry(alias)
    }
}

internal sealed interface MainCloudSessionRead {
    data object Missing : MainCloudSessionRead
    data object Invalid : MainCloudSessionRead
    data object Unavailable : MainCloudSessionRead
    class Valid(val value: MainCloudSavedSession) : MainCloudSessionRead
}

/** Construct once per application with a path inside noBackupFilesDir. One active account only. */
internal class MainCloudSessionStore(
    private val file: File,
    private val keys: CloudSessionKeyStore = AndroidCloudSessionKeys(),
    private val now: () -> Long = System::currentTimeMillis
) {
    @Synchronized
    fun read(profile: MainCloudProfile): MainCloudSessionRead {
        val path = file.toPath()
        val bytes = try {
            if (Files.notExists(path, NOFOLLOW_LINKS)) return MainCloudSessionRead.Missing
            if (!Files.isRegularFile(path, NOFOLLOW_LINKS)) return MainCloudSessionRead.Invalid
            Files.newInputStream(path, NOFOLLOW_LINKS).use { input ->
                val buffer = ByteArray(MAX_BYTES + 1)
                var size = 0
                while (size < buffer.size) {
                    val count = input.read(buffer, size, buffer.size - size)
                    if (count <= 0) break
                    size += count
                }
                buffer.copyOf(size)
            }
        } catch (_: Exception) {
            return MainCloudSessionRead.Unavailable
        }
        if (bytes.size !in (1 + IV_BYTES + GCM_TAG_BITS / 8 + 1)..MAX_BYTES ||
            bytes[0].toInt() != SESSION_VERSION
        ) return MainCloudSessionRead.Invalid
        val key = try { keys.key(create = false) } catch (_: Exception) {
            return MainCloudSessionRead.Unavailable
        } ?: return MainCloudSessionRead.Invalid
        val cipher = try {
            Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, bytes, 1, IV_BYTES))
                updateAAD(associatedData(profile))
            }
        } catch (_: Exception) {
            return MainCloudSessionRead.Unavailable
        }
        val plain = try {
            cipher.doFinal(bytes, 1 + IV_BYTES, bytes.size - 1 - IV_BYTES)
        } catch (_: javax.crypto.AEADBadTagException) {
            return MainCloudSessionRead.Invalid
        } catch (_: Exception) {
            return MainCloudSessionRead.Unavailable
        }
        return try {
            DataInputStream(ByteArrayInputStream(plain)).use { input ->
                val accountScope = input.readUTF()
                val cookie = Cookie.parse(profile.origin.cookieUrl, input.readUTF())
                val count = if (input.available() > 0) input.readUnsignedByte() else 0
                require(count <= MAX_LINKS)
                val links = List(count) {
                    val uid = input.readUTF()
                    val ref = CloudModelRef(input.readUTF(), input.readUTF(), input.readUTF(), input.readInt(), input.readUTF(), input.readUTF())
                    CloudModelLink(uid, if (ref.protocol == "openai-full") ref.copy(protocol = "openai", isFullApiUrl = true) else ref)
                }
                require(links.all(CloudModelLink::valid) && links.distinctBy { it.ref.id }.size == links.size)
                if (input.read() != -1 || !accountScope.matches(cloudAccountScopePattern) || cookie == null ||
                    !cookie.persistent || cookie.expiresAt <= now() || !isCloudSessionCookie(cookie, profile.origin)
                ) MainCloudSessionRead.Invalid else MainCloudSessionRead.Valid(MainCloudSavedSession(accountScope, cookie, links))
            }
        } catch (_: Exception) {
            MainCloudSessionRead.Invalid
        } finally {
            plain.fill(0)
        }
    }

    @Synchronized
    fun write(profile: MainCloudProfile, session: MainCloudSavedSession) {
        require(session.accountScope.matches(cloudAccountScopePattern))
        require(session.cookie.persistent && session.cookie.expiresAt > now() &&
            isCloudSessionCookie(session.cookie, profile.origin))
        require(session.modelLinks.size <= MAX_LINKS && session.modelLinks.all(CloudModelLink::valid) &&
            session.modelLinks.distinctBy { it.ref.id }.size == session.modelLinks.size)
        val bytes = CloudSessionBytes()
        val plain = try {
            DataOutputStream(bytes).use { out ->
                out.writeUTF(session.accountScope)
                out.writeUTF(session.cookie.toString())
                out.writeByte(session.modelLinks.size)
                session.modelLinks.forEach { link ->
                    out.writeUTF(link.platformUid)
                    out.writeUTF(link.ref.id)
                    out.writeUTF(link.ref.label)
                    out.writeUTF(link.ref.upstreamModel)
                    out.writeInt(link.ref.revision)
                    out.writeUTF(link.ref.baseUrl)
                    out.writeUTF(if (link.ref.isFullApiUrl) "openai-full" else link.ref.protocol)
                }
            }
            bytes.toByteArray()
        } finally { bytes.erase() }
        try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, checkNotNull(keys.key(create = true)))
            cipher.updateAAD(associatedData(profile))
            val iv = cipher.iv
            check(iv.size == IV_BYTES)
            val wire = byteArrayOf(SESSION_VERSION.toByte()) + iv + cipher.doFinal(plain)
            require(wire.size <= MAX_BYTES)
            val path = file.toPath()
            val temp = Files.createTempFile(checkNotNull(path.parent), ".cloud-session-", ".tmp")
            try {
                temp.toFile().outputStream().use { output ->
                    output.write(wire)
                    output.fd.sync()
                }
                Files.move(temp, path, ATOMIC_MOVE, REPLACE_EXISTING)
            } finally {
                Files.deleteIfExists(temp)
            }
        } finally {
            plain.fill(0)
        }
    }

    /**
     * Both a deleted key and a deleted ciphertext prevent recovery. Try both
     * independently; do not switch identities if neither can be removed.
     */
    @Synchronized
    fun clear(): Boolean {
        val clearedKey = runCatching { keys.clear() }.isSuccess
        val clearedFile = runCatching { Files.deleteIfExists(file.toPath()) }.isSuccess
        return clearedKey || clearedFile
    }

    private fun associatedData(profile: MainCloudProfile): ByteArray =
        ("cwc.android.cloud.session.1\u0000" + profile.origin.canonical + "\u0000" +
            (profile.trust?.fingerprint ?: "system")).toByteArray(Charsets.US_ASCII)
}
