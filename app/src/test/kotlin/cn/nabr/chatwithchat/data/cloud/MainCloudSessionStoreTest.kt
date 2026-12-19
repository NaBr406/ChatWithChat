package cn.nabr.chatwithchat.data.cloud

import java.io.File
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import okhttp3.Cookie
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

internal class InMemorySessionKeys : CloudSessionKeyStore {
    private var secret: SecretKey? = null
    var unavailable = false

    override fun key(create: Boolean): SecretKey? {
        check(!unavailable)
        if (secret == null && create) secret = KeyGenerator.getInstance("AES").run { init(256); generateKey() }
        return secret
    }

    override fun clear() { secret = null }
}

class MainCloudSessionStoreTest {
    @get:Rule val temporary = TemporaryFolder()
    private val origin = CloudChatOrigin.parse("https://account.example.invalid:8443")
    private val profile = MainCloudProfile(origin)
    private val future = System.currentTimeMillis() + 60_000
    private val cookie = Cookie.Builder().name(CLOUD_SESSION_COOKIE_NAME)
        .value("dummy-unusable-test-cookie")
        .hostOnlyDomain(origin.host).path("/").secure().httpOnly()
        .expiresAt(future).build()
    private val active = MainCloudSavedSession("account:synthetic-a", cookie)

    @Test
    fun coldReadIsAuthenticatedAndBoundToExactOrigin() {
        val file = File(temporary.root, "session")
        val keys = InMemorySessionKeys()
        MainCloudSessionStore(file, keys).write(profile, active)
        val original = file.readBytes()
        assertFalse(original.toString(Charsets.ISO_8859_1).contains(cookie.value))
        assertFalse(original.toString(Charsets.ISO_8859_1).contains(active.accountScope))
        val newStore = MainCloudSessionStore(file, keys)
        val saved = newStore.read(profile) as MainCloudSessionRead.Valid
        assertEquals(active.accountScope, saved.value.accountScope)
        assertEquals(active.cookie.name, saved.value.cookie.name)
        assertEquals(active.cookie.value, saved.value.cookie.value)
        assertSame(MainCloudSessionRead.Invalid,
            newStore.read(MainCloudProfile(CloudChatOrigin.parse("https://account.example.invalid:9443"))))
        assertSame(MainCloudSessionRead.Invalid,
            newStore.read(MainCloudProfile(CloudChatOrigin.parse("https://other.example.invalid:8443"))))
        assertArrayEquals(original, file.readBytes())
        newStore.write(profile, active)
        assertFalse(original.contentEquals(file.readBytes()))
    }

    @Test
    fun modifiedOrExpiredRecordFailsClosedAndTransientKeyFailureKeepsBytes() {
        val file = File(temporary.root, "session")
        val keys = InMemorySessionKeys()
        val store = MainCloudSessionStore(file, keys)
        store.write(profile, active)
        val original = file.readBytes()
        keys.unavailable = true
        assertSame(MainCloudSessionRead.Unavailable, store.read(profile))
        keys.unavailable = false
        assertArrayEquals(original, file.readBytes())
        val altered = original.copyOf()
        altered[altered.lastIndex] = (altered.last().toInt() xor 1).toByte()
        file.writeBytes(altered)
        assertSame(MainCloudSessionRead.Invalid, store.read(profile))
        file.writeBytes(original)
        assertSame(MainCloudSessionRead.Invalid, MainCloudSessionStore(file, keys) { future + 2000 }.read(profile))
    }

    @Test
    fun removingSessionInvalidatesDiskReplayAndNewAccountCannotReuseOldSession() {
        val file = File(temporary.root, "session")
        val keys = InMemorySessionKeys()
        val store = MainCloudSessionStore(file, keys)
        store.write(profile, active)
        val old = file.readBytes()
        assertTrue(store.clear())
        assertSame(MainCloudSessionRead.Missing, store.read(profile))
        file.writeBytes(old)
        assertSame(MainCloudSessionRead.Invalid, store.read(profile))
        val second = MainCloudSavedSession("account:synthetic-b", cookie)
        store.write(profile, second)
        assertEquals(second.accountScope, (store.read(profile) as MainCloudSessionRead.Valid).value.accountScope)
        file.writeBytes(old)
        assertSame(MainCloudSessionRead.Invalid, store.read(profile))
    }
}
