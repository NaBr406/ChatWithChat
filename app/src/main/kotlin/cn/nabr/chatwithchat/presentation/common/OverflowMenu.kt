package cn.nabr.chatwithchat.presentation.common

import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp

private val OverflowMenuShape = RoundedCornerShape(20.dp)
private val OverflowMenuWidth = Modifier.widthIn(min = 208.dp, max = 280.dp)
private val OverflowMenuShadowElevation = 12.dp

@Composable
internal fun OverflowMenuButton(
    contentDescription: String,
    content: @Composable (dismiss: () -> Unit) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val dismiss = { expanded = false }
    Box {
        IconButton(onClick = { expanded = true }) {
            OverflowMenuIcon(contentDescription, expanded)
        }
        OverflowMenu(expanded = expanded, onDismissRequest = dismiss) {
            content(dismiss)
        }
    }
}

@Composable
internal fun OverflowMenuIcon(contentDescription: String, expanded: Boolean) {
    val colors = settingsMaterialColors()
    Box(
        modifier = Modifier.size(36.dp).background(
            if (expanded) colors.controlFill.copy(alpha = 0.48f) else Color.Transparent,
            CircleShape
        ),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Rounded.MoreHoriz,
            contentDescription = contentDescription,
            tint = if (expanded) colors.primaryLabel else colors.secondaryLabel
        )
    }
}

@Composable
internal fun OverflowMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    val colors = settingsMaterialColors()
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        modifier = OverflowMenuWidth,
        offset = DpOffset(0.dp, 2.dp),
        shape = OverflowMenuShape,
        containerColor = colors.field.copy(alpha = 1f),
        tonalElevation = 0.dp,
        shadowElevation = OverflowMenuShadowElevation,
        border = BorderStroke(0.5.dp, colors.separator),
        content = content
    )
}

@Composable
internal fun OverflowMenuSurface(content: @Composable ColumnScope.() -> Unit) {
    val colors = settingsMaterialColors()
    Surface(
        modifier = OverflowMenuWidth,
        shape = OverflowMenuShape,
        color = colors.field.copy(alpha = 1f),
        shadowElevation = OverflowMenuShadowElevation,
        border = BorderStroke(0.5.dp, colors.separator)
    ) {
        Column(
            modifier = Modifier
                .width(IntrinsicSize.Max)
                .verticalScroll(rememberScrollState())
                .padding(vertical = 8.dp),
            content = content
        )
    }
}

@Composable
internal fun OverflowMenuItem(
    @StringRes label: Int,
    icon: ImageVector,
    enabled: Boolean = true,
    isDestructive: Boolean = false,
    supportingText: String? = null,
    onClick: () -> Unit
) {
    val colors = settingsDropdownMenuItemColors()
    val errorColor = MaterialTheme.colorScheme.error
    DropdownMenuItem(
        text = {
            Column {
                Text(stringResource(label), style = MaterialTheme.typography.bodyLarge)
                if (supportingText != null) {
                    Text(
                        text = supportingText,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (enabled) settingsMaterialColors().secondaryLabel else LocalContentColor.current
                    )
                }
            }
        },
        leadingIcon = { Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp)) },
        colors = if (isDestructive) colors.copy(textColor = errorColor, leadingIconColor = errorColor) else colors,
        contentPadding = PaddingValues(horizontal = 16.dp),
        enabled = enabled,
        onClick = onClick
    )
}

@Composable
internal fun OverflowMenuDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
        color = settingsMaterialColors().separator
    )
}
