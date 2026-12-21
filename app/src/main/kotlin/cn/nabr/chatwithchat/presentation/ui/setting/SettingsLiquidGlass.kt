package cn.nabr.chatwithchat.presentation.ui.setting

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import cn.nabr.chatwithchat.presentation.common.isSettingsDarkTheme
import cn.nabr.chatwithchat.presentation.common.rememberDeviceSupportsLiquidGlass
import cn.nabr.chatwithchat.presentation.common.settingsMaterialColors

@Composable
internal fun Modifier.settingsLiquidGlass(
    backdrop: LayerBackdrop,
    shape: CornerBasedShape = CircleShape,
    emphasized: Boolean = false
): Modifier {
    val colors = settingsMaterialColors()
    val isDark = isSettingsDarkTheme()
    if (!rememberDeviceSupportsLiquidGlass()) {
        val fallbackFill = if (emphasized) colors.controlFill else colors.grouped
        return background(fallbackFill, shape).border(0.5.dp, colors.separatorStrong, shape)
    }
    val tint = if (emphasized) {
        colors.controlFill.copy(alpha = if (isDark) 0.68f else 0.58f)
    } else {
        colors.grouped.copy(alpha = if (isDark) 0.36f else 0.48f)
    }
    return drawBackdrop(
        backdrop = backdrop,
        shape = { shape },
        effects = {
            vibrancy()
            blur(2.dp.toPx())
            lens(12.dp.toPx(), 24.dp.toPx())
        },
        onDrawSurface = { drawRect(tint) }
    )
}

@Composable
internal fun SettingsGlassFab(
    backdrop: LayerBackdrop,
    label: String,
    icon: @Composable () -> Unit,
    onClick: () -> Unit,
    shape: CornerBasedShape = CircleShape
) {
    ExtendedFloatingActionButton(
        text = { Text(label) },
        icon = icon,
        onClick = onClick,
        modifier = Modifier
            .semantics { contentDescription = label }
            .settingsLiquidGlass(backdrop, shape, emphasized = true),
        shape = shape,
        containerColor = Color.Transparent,
        contentColor = settingsMaterialColors().primaryLabel,
        elevation = FloatingActionButtonDefaults.elevation(0.dp, 0.dp, 0.dp, 0.dp)
    )
}
