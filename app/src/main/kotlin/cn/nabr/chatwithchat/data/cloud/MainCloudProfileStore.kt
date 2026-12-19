package cn.nabr.chatwithchat.data.cloud

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.security.MessageDigest
import java.util.Base64

internal const val MAIN_CLOUD_PROFILE_FILE = "cloud-profile-v1"

internal data class MainCloudProfile(val origin: CloudChatOrigin, val trust: CloudChatTlsTrust? = null)

internal sealed interface MainCloudProfileRead {
    data object Missing : MainCloudProfileRead
    data object Invalid : MainCloudProfileRead
    data class Valid(val profile: MainCloudProfile) : MainCloudProfileRead
}

/** One active profile in Android noBackupFilesDir. Contains no identity or session data. */
internal class MainCloudProfileStore(private val file: File) {
    fun read(): MainCloudProfileRead {
        return try {
            val path = file.toPath()
            if (Files.notExists(path, NOFOLLOW_LINKS)) return MainCloudProfileRead.Missing
            require(Files.isRegularFile(path, NOFOLLOW_LINKS))
            val bytes = Files.newInputStream(path, NOFOLLOW_LINKS).use { stream ->
                val buffer = ByteArray(MAX_BYTES + 1)
                var count = 0
                while (count < buffer.size) {
                    val received = stream.read(buffer, count, buffer.size - count)
                    if (received <= 0) break
                    count += received
                }
                buffer.copyOf(count)
            }
            require(bytes.size in 1..MAX_BYTES && bytes.all { it == 10.toByte() || it.toInt() in 32..126 })
            val lines = bytes.toString(Charsets.US_ASCII).split('\n')
            require(lines.size == 7 && lines.last().isEmpty() && lines[0] == VERSION)
            val body = lines.take(5).joinToString("\n", postfix = "\n")
            require(lines[5] == checksum(body))
            val origin = CloudChatOrigin.parse(lines[1])
            require(origin.canonical == lines[1])
            val trust = when (lines[2]) {
                "system" -> {
                    require(lines[3].isEmpty() && lines[4].isEmpty())
                    null
                }
                "pin" -> {
                    val pem = Base64.getDecoder().decode(lines[4])
                    require(Base64.getEncoder().encodeToString(pem) == lines[4])
                    CloudChatTlsTrust.parse(pem).also {
                        require(it.fingerprint == lines[3] && it.isValidFor(origin))
                    }
                }
                else -> error("Unknown profile trust mode")
            }
            MainCloudProfileRead.Valid(MainCloudProfile(origin, trust))
        } catch (_: Exception) {
            MainCloudProfileRead.Invalid
        }
    }

    fun write(profile: MainCloudProfile) {
        val trust = profile.trust
        require(trust == null || trust.isValidFor(profile.origin))
        val pem = trust?.publicPem()?.let { Base64.getEncoder().encodeToString(it) }.orEmpty()
        val body = listOf(VERSION, profile.origin.canonical, if (trust == null) "system" else "pin",
            trust?.fingerprint.orEmpty(), pem).joinToString("\n", postfix = "\n")
        val bytes = (body + checksum(body) + "\n").toByteArray(Charsets.US_ASCII)
        require(bytes.size <= MAX_BYTES)
        // Do not delete the old profile or substitute system trust when an atomic write fails.
        val path = file.toPath()
        val parent = path.parent ?: throw IOException("Invalid profile location")
        val temp = Files.createTempFile(parent, ".cloud-profile-", ".tmp")
        try {
            temp.toFile().outputStream().use { stream -> stream.write(bytes); stream.fd.sync() }
            Files.move(temp, path, ATOMIC_MOVE, REPLACE_EXISTING)
        } finally {
            Files.deleteIfExists(temp)
        }
    }

    private companion object {
        const val MAX_BYTES = 12500
        const val VERSION = "cwc-cloud-profile-v1"
        fun checksum(body: String): String = Base64.getEncoder().encodeToString(
            MessageDigest.getInstance("SHA-256").digest(body.toByteArray(Charsets.US_ASCII)))
    }
}
