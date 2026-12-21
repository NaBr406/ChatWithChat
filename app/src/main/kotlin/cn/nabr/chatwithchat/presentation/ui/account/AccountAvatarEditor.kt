package cn.nabr.chatwithchat.presentation.ui.account

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.Rect
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import cn.nabr.chatwithchat.R
import cn.nabr.chatwithchat.presentation.common.HigActionDialog
import cn.nabr.chatwithchat.presentation.common.settingsMaterialColors
import cn.nabr.chatwithchat.presentation.common.settingsTextButtonColors
import cn.nabr.chatwithchat.presentation.ui.chat.MainCloudState
import java.io.ByteArrayOutputStream
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal const val AVATAR_SIDE = 256

internal fun readAccountAvatar(resolver: ContentResolver, uri: Uri): ByteArray {
    require(uri.scheme == ContentResolver.SCHEME_CONTENT)
    val source = ImageDecoder.createSource(resolver, uri)
    val decoded = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
        val width = info.size.width
        val height = info.size.height
        require(width.toLong() * height in 1..100_000_000L)
        val scale = minOf(1.0, AVATAR_SIDE.toDouble() / minOf(width, height), 2048.0 / maxOf(width, height))
        decoder.setTargetSize(maxOf(1, (width * scale).roundToInt()), maxOf(1, (height * scale).roundToInt()))
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
    }
    // Render onto a new sRGB bitmap so the original file, EXIF and location never leave the phone.
    val square = Bitmap.createBitmap(AVATAR_SIDE, AVATAR_SIDE, Bitmap.Config.ARGB_8888)
    val side = minOf(decoded.width, decoded.height)
    val x = (decoded.width - side) / 2
    val y = (decoded.height - side) / 2
    Canvas(square).drawBitmap(
        decoded,
        Rect(x, y, x + side, y + side),
        Rect(0, 0, AVATAR_SIDE, AVATAR_SIDE),
        Paint(Paint.FILTER_BITMAP_FLAG)
    )
    decoded.recycle()
    return ByteArrayOutputStream().use { output ->
        check(square.compress(Bitmap.CompressFormat.PNG, 100, output))
        output.toByteArray()
    }
}

@Composable
internal fun AccountAvatarEditor(
    state: MainCloudState,
    onSave: (ByteArray?) -> Unit,
    onError: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    val resolver = LocalContext.current.contentResolver
    val displayName = state.resolvedDisplayName()
    val readFailure = stringResource(R.string.account_avatar_read_failed)
    var draft by remember { mutableStateOf<ByteArray?>(null) }
    var reading by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf(false) }
    var awaitingPick by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        val accept = awaitingPick
        awaitingPick = false
        if (accept && uri != null) {
            scope.launch {
                reading = true
                try {
                    draft = withContext(Dispatchers.IO) { readAccountAvatar(resolver, uri) }
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                    onError(readFailure)
                } finally {
                    reading = false
                }
            }
        }
    }
    val enabled = !state.busy && !reading && !awaitingPick
    val colors = settingsMaterialColors()
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(16.dp))
            .clickable(enabled = enabled, role = Role.Button) {
                awaitingPick = true
                picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            }
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        AccountAvatar(displayName = displayName, size = 76.dp, png = state.avatarPng)
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(
                when {
                    state.avatarSaving -> R.string.account_avatar_saving
                    reading -> R.string.account_avatar_reading
                    else -> R.string.account_avatar_change
                }
            ),
            style = MaterialTheme.typography.labelLarge,
            color = if (enabled) colors.primaryLabel else colors.secondaryLabel
        )
    }
    if (state.avatarPng != null) {
        TextButton(
            enabled = enabled,
            colors = settingsTextButtonColors(),
            onClick = { removing = true }
        ) { Text(stringResource(R.string.account_avatar_reset)) }
    }
    val selected = draft
    if (selected != null || removing) {
        val title = stringResource(if (removing) R.string.account_avatar_reset else R.string.account_avatar_change)
        val dismiss = { draft = null; removing = false }
        HigActionDialog(
            title = title,
            message = null,
            primaryActionLabel = stringResource(R.string.save),
            isPrimaryActionEnabled = enabled,
            onPrimaryAction = {
                onSave(selected)
                dismiss()
            },
            secondaryActionLabel = stringResource(R.string.cancel),
            onSecondaryAction = dismiss,
            onDismissRequest = dismiss
        ) {
            Spacer(Modifier.height(16.dp))
            AccountAvatar(displayName = displayName, size = 120.dp, png = selected)
        }
    }
}
