package cn.nabr.chatwithchat.presentation.ui.account

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.core.content.FileProvider
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import cn.nabr.chatwithchat.data.cloud.CloudChatClient
import cn.nabr.chatwithchat.data.cloud.CloudChatOrigin
import cn.nabr.chatwithchat.data.cloud.CloudChatTlsTrust
import cn.nabr.chatwithchat.data.cloud.CloudRegistrationOffer
import cn.nabr.chatwithchat.data.cloud.MainCloudProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.Base64
import java.util.UUID
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

class AccountAvatarInstrumentedTest {
    @Test
    fun selectedWidePhotoIsCroppedToSquarePng() {
        croppedPhoto()
    }

    @Test
    fun avatarRoundTripOnDisposableAccountServer() = runBlocking<Unit> {
        val params = InstrumentationRegistry.getArguments()
        assumeTrue(params.getString("cwcQaMode") == "synthetic-local-only")
        val pem = Base64.getUrlDecoder().decode(checkNotNull(params.getString("cwcQaPem")))
        val trust = CloudChatTlsTrust.parse(pem)
        check(trust.isLegacyLoopbackLeaf && trust.matchesFingerprint(checkNotNull(params.getString("cwcQaPin"))))
        val port = params.getString("cwcAvatarQaPort")?.toInt() ?: 28787
        val profile = MainCloudProfile(CloudChatOrigin.parse("https://127.0.0.1:$port"), trust)
        val email = "avatar-${UUID.randomUUID()}@example.invalid"
        val password = "synthetic-${UUID.randomUUID()}"
        val png = croppedPhoto()
        withTimeout(60_000) {
            val client = CloudChatClient.registerAccount(profile, "Avatar", email, password, null, CloudRegistrationOffer.Open)
            try {
                assertTrue(client.avatarEditable)
                assertNull(client.getAvatar())
                client.updateAvatar(png)
                val peer = CloudChatClient.signInAccount(email, password, profile.origin, trust, trust.fingerprint)
                try {
                    val stored = checkNotNull(peer.getAvatar())
                    val image = BitmapFactory.decodeByteArray(stored, 0, stored.size)
                    assertEquals(Color.RED, image.getPixel(128, 128))
                    peer.updateAvatar(null)
                    assertNull(client.getAvatar())
                } finally {
                    peer.clearSession()
                }
            } finally {
                client.clearSession()
            }
        }
    }

    private fun croppedPhoto(): ByteArray {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val file = File.createTempFile("avatar-test", ".png", context.getExternalFilesDir(null))
        try {
            val original = Bitmap.createBitmap(1800, 600, Bitmap.Config.ARGB_8888)
            original.eraseColor(Color.BLUE)
            Canvas(original).drawRect(600f, 0f, 1200f, 600f, Paint().apply { color = Color.RED })
            file.outputStream().use { check(original.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val png = readAccountAvatar(context.contentResolver, uri)
            assertTrue(png.size in 1..307_200)
            val image = BitmapFactory.decodeByteArray(png, 0, png.size)
            assertEquals(256, image.width)
            assertEquals(256, image.height)
            assertEquals(Color.RED, image.getPixel(10, 128))
            assertEquals(Color.RED, image.getPixel(245, 128))
            file.writeText("invalid image")
            assertTrue(runCatching { readAccountAvatar(context.contentResolver, uri) }.isFailure)
            return png
        } finally {
            file.delete()
        }
    }
}
