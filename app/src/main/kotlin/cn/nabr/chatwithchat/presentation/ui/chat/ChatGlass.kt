package cn.nabr.chatwithchat.presentation.ui.chat

import android.app.ActivityManager
import android.content.Context
import android.os.PowerManager
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import cn.nabr.chatwithchat.presentation.common.isSettingsDarkTheme
import cn.nabr.chatwithchat.presentation.common.settingsMaterialColors
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop

internal data class ChatGlassContext(
    val backdrop: Backdrop,
    val captureBackdrop: LayerBackdrop?,
    val windowOrigin: Offset
)

internal val LocalChatGlass = staticCompositionLocalOf<ChatGlassContext?> { null }

/**
 * What the small round glass buttons sample. Each one is its own offscreen layer that replays the whole
 * recorded chat subtree whenever it changes, so during generation, when the list changes on every frame,
 * three 40dp circles cost the render thread more than the composer bar does. A dynamic local, so
 * switching it at the start and end of a generation recomposes only these buttons.
 */
internal val LocalChatCompactGlassBackdrop = compositionLocalOf<Backdrop?> { null }

@Composable
internal fun Modifier.chatTopBarBackground(): Modifier {
    val canvas = settingsMaterialColors().canvas
    return drawWithCache {
        val scrim = Brush.verticalGradient(
            0f to canvas.copy(alpha = 0.96f),
            0.35f to canvas.copy(alpha = 0.85f),
            0.75f to canvas.copy(alpha = 0.3f),
            1f to canvas.copy(alpha = 0f)
        )
        onDrawBehind { drawRect(scrim) }
    }
}

private const val GLASS_MIN_TOTAL_MEMORY_BYTES = 3L * 1024 * 1024 * 1024

/**
 * Whether this device should draw the blurred glass at all.
 *
 * Every glass surface re-blurs the recorded chat layer on each frame the list changes, which during
 * streaming is every frame. Low-memory devices and battery saver use a fallback without blur.
 * Checked when the screen is composed, so toggling battery saver applies the next time it opens.
 */
internal fun deviceSupportsChatGlass(context: Context): Boolean {
    val activityManager = context.getSystemService(ActivityManager::class.java)
    val powerManager = context.getSystemService(PowerManager::class.java)
    if (activityManager?.isLowRamDevice == true) return false
    if (powerManager?.isPowerSaveMode == true) return false
    val memoryInfo = ActivityManager.MemoryInfo()
    activityManager?.getMemoryInfo(memoryInfo)
    return memoryInfo.totalMem == 0L || memoryInfo.totalMem >= GLASS_MIN_TOTAL_MEMORY_BYTES
}

@Composable
internal fun rememberDeviceSupportsChatGlass(): Boolean {
    val context = LocalContext.current
    return remember(context) { deviceSupportsChatGlass(context) }
}

@Composable
internal fun ChatGlassScope(
    backdrop: LayerBackdrop = rememberLayerBackdrop(),
    enabled: Boolean = true,
    liveCompactSurfaces: Boolean = true,
    content: @Composable () -> Unit
) {
    val glassActive = enabled && rememberDeviceSupportsChatGlass()
    val ambient = rememberAmbientChatBackdrop()
    var windowOrigin by remember { mutableStateOf(Offset.Zero) }
    Box(
        modifier = Modifier.onGloballyPositioned {
            windowOrigin = it.positionOnScreen() - it.positionInWindow()
        }
    ) {
        val context = if (glassActive) {
            ChatGlassContext(
                backdrop = backdrop,
                captureBackdrop = backdrop,
                windowOrigin = windowOrigin
            )
        } else {
            null
        }
        CompositionLocalProvider(
            LocalChatGlass provides context,
            LocalChatCompactGlassBackdrop provides context?.let { if (liveCompactSurfaces) it.backdrop else ambient }
        ) {
            content()
        }
    }
}

internal fun Modifier.captureChatBackdrop(backdrop: LayerBackdrop?, useOffscreenLayer: Boolean): Modifier {
    if (backdrop == null) return this
    val capture = layerBackdrop(backdrop)
    // Keep this inside the backdrop recorder so both passes draw the same viewport-sized texture.
    // Replaying WebView draw commands in each pass can produce flicker on its hardware renderer.
    return if (useOffscreenLayer) {
        capture.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    } else {
        capture
    }
}

@Composable
internal fun Modifier.chatSelectionGlass(shape: Shape, tintAlpha: Float? = null): Modifier {
    val context = LocalChatGlass.current
    val backdrop = remember(context) {
        context?.backdrop?.let { backdrop ->
            if (backdrop.isCoordinatesDependent) {
                WindowAlignedBackdrop(backdrop, context.windowOrigin)
            } else {
                backdrop
            }
        }
    }
    return composerGlass(backdrop, shape, tintAlpha)
}

/** Glass for small round buttons, using the backdrop selected by [ChatGlassScope]. */
@Composable
private fun Modifier.chatCompactGlass(): Modifier {
    val windowOrigin = LocalChatGlass.current?.windowOrigin ?: Offset.Zero
    val source = LocalChatCompactGlassBackdrop.current
    val backdrop = remember(source, windowOrigin) {
        source?.let { if (it.isCoordinatesDependent) WindowAlignedBackdrop(it, windowOrigin) else it }
    }
    return compactComposerGlass(backdrop)
}

@Composable
private fun rememberAmbientChatBackdrop(): Backdrop {
    val colors = settingsMaterialColors()
    val isDark = isSettingsDarkTheme()
    return remember(colors, isDark) { AmbientChatBackdrop(colors.canvas, isDark) }
}

/**
 * The inexpensive backdrop for small glass buttons while the chat streams.
 */
private class AmbientChatBackdrop(
    private val canvas: Color,
    private val isDark: Boolean
) : Backdrop {
    override val isCoordinatesDependent: Boolean = false

    override fun DrawScope.drawBackdrop(
        density: Density,
        coordinates: LayoutCoordinates?,
        layerBlock: (GraphicsLayerScope.() -> Unit)?
    ) {
        drawRect(canvas)
        val radius = size.minDimension.coerceAtLeast(1f)
        val glowAlpha = if (isDark) 1f else 0.42f

        fun bloom(center: Offset, color: Color, alpha: Float, scale: Float) {
            drawCircle(
                brush = Brush.radialGradient(
                    colorStops = arrayOf(
                        0f to color.copy(alpha = alpha * glowAlpha),
                        0.48f to color.copy(alpha = alpha * 0.32f * glowAlpha),
                        1f to Color.Transparent
                    ),
                    center = center,
                    radius = radius * scale
                ),
                center = center,
                radius = radius * scale
            )
        }

        bloom(
            center = Offset(size.width * 0.08f, size.height * 0.12f),
            color = AMBIENT_BLUE,
            alpha = if (isDark) 0.26f else 0.12f,
            scale = 1.15f
        )
        bloom(
            center = Offset(size.width * 0.92f, size.height * 0.78f),
            color = AMBIENT_WARM,
            alpha = if (isDark) 0.13f else 0.08f,
            scale = 0.78f
        )
        bloom(
            center = Offset(size.width * 0.56f, size.height * 0.38f),
            color = AMBIENT_MINT,
            alpha = if (isDark) 0.11f else 0.055f,
            scale = 0.9f
        )
    }

    private companion object {
        val AMBIENT_BLUE = Color(0xFF2E6BFF)
        val AMBIENT_WARM = Color(0xFFFFA45B)
        val AMBIENT_MINT = Color(0xFF4DAA98)
    }
}

@Composable
internal fun ChatGlassIconButton(
    onClick: () -> Unit,
    content: @Composable () -> Unit
) {
    Box(modifier = Modifier.size(48.dp), contentAlignment = Alignment.Center) {
        Box(modifier = Modifier.size(40.dp).chatCompactGlass())
        IconButton(onClick = onClick, modifier = Modifier.size(48.dp), content = content)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChatGlassSelectionSheet(
    onDismissRequest: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        containerColor = Color.Transparent,
        dragHandle = null
    ) {
        Column(
            modifier = Modifier.fillMaxWidth()
                .chatSelectionGlass(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
        ) {
            BottomSheetDefaults.DragHandle(modifier = Modifier.align(Alignment.CenterHorizontally))
            content()
        }
    }
}
