package cn.nabr.chatwithchat.data.cloud

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.nio.file.Files
import java.util.UUID
import okhttp3.Cookie
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Runs against a separate temporary alias and file, never the application's active session. */
@RunWith(AndroidJUnit4::class)
class AndroidCloudSessionKeystoreTest {
    @Test
    fun cannotExportKeyAndOldCiphertextCannotRestoreAfterAliasDeletion() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val folder = Files.createTempDirectory(context.noBackupFilesDir.toPath(), "cwc-test-session-").toFile()
        val keys = AndroidCloudSessionKeys("cwc.cloud.androidtest." + UUID.randomUUID().toString())
        try {
            val file = File(folder, "test")
            val profile = MainCloudProfile(CloudChatOrigin.parse("https://fixture.example.invalid"))
            val cookie = Cookie.Builder().hostOnlyDomain(profile.origin.host).path("/").secure().httpOnly()
                .name(CLOUD_SESSION_COOKIE_NAME).value("unusable-synthetic-keystore-test")
                .expiresAt(System.currentTimeMillis() + 60_000).build()
            val store = MainCloudSessionStore(file, keys)
            store.write(profile, MainCloudSavedSession("account:synthetic", cookie))
            assertNull(checkNotNull(keys.key(create = false)).encoded)
            assertEquals("account:synthetic",
                (MainCloudSessionStore(file, keys).read(profile) as MainCloudSessionRead.Valid).value.accountScope)
            val old = file.readBytes()
            assertTrue(store.clear())
            file.writeBytes(old)
            assertSame(MainCloudSessionRead.Invalid, store.read(profile))
        } finally {
            keys.clear()
            folder.deleteRecursively()
        }
    }
}
