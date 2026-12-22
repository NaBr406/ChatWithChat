package cn.nabr.chatwithchat.presentation.ui.account

import android.graphics.ImageDecoder
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.nabr.chatwithchat.R
import cn.nabr.chatwithchat.presentation.common.isSettingsDarkTheme
import cn.nabr.chatwithchat.presentation.common.settingsMaterialColors
import cn.nabr.chatwithchat.presentation.common.settingsSwitchColors
import cn.nabr.chatwithchat.presentation.ui.chat.MainCloudState
import java.nio.ByteBuffer
import java.text.BreakIterator
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal val AccountGroupShape = RoundedCornerShape(20.dp)
internal val AccountBannerShape = RoundedCornerShape(16.dp)
internal val AccountButtonShape = RoundedCornerShape(10.dp)
internal val AccountRowMinHeight = 58.dp
internal val AccountGroupSpacing = 14.dp

private val WarningContainerLight = Color(0xFFFFF5E5)
private val WarningContainerDark = Color(0xFF282115)
private val WarningContentLight = Color(0xFF9A5B00)
private val WarningContentDark = Color(0xFFFFB340)

private val ErrorContainerLight = Color(0xFFFDECEC)
private val ErrorContainerDark = Color(0xFF2A1919)

@Composable
internal fun AccountGroupContainer(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val colors = settingsMaterialColors()
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = AccountGroupShape,
        color = colors.grouped,
        contentColor = colors.primaryLabel,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Column(modifier = Modifier.fillMaxWidth(), content = content)
    }
}

@Composable
internal fun AccountGroupDivider(
    hasLeadingIcon: Boolean = true
) {
    val colors = settingsMaterialColors()
    HorizontalDivider(
        modifier = Modifier.padding(start = if (hasLeadingIcon) 54.dp else 16.dp, end = 16.dp),
        thickness = 0.5.dp,
        color = colors.separator
    )
}

@Composable
internal fun AccountGroupRow(
    title: String,
    modifier: Modifier = Modifier,
    leadingIcon: ImageVector? = null,
    statusText: String? = null,
    showChevron: Boolean = true,
    enabled: Boolean = true,
    destructive: Boolean = false,
    onClick: (() -> Unit)? = null
) {
    val colors = settingsMaterialColors()
    val clickModifier = if (onClick != null) {
        Modifier.clickable(enabled = enabled, role = Role.Button, onClick = onClick)
    } else {
        Modifier
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(clickModifier)
            .defaultMinSize(minHeight = AccountRowMinHeight)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (leadingIcon != null) {
            Box(
                modifier = Modifier.size(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = leadingIcon,
                    contentDescription = null,
                    modifier = Modifier.size(22.dp),
                    tint = when {
                        !enabled -> colors.tertiaryLabel
                        destructive -> MaterialTheme.colorScheme.error
                        else -> colors.primaryLabel
                    }
                )
            }
            Spacer(modifier = Modifier.width(14.dp))
        }
        Text(
            text = title,
            modifier = Modifier.weight(1f),
            fontSize = 16.sp,
            lineHeight = 22.sp,
            fontWeight = FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            color = when {
                !enabled -> colors.tertiaryLabel
                destructive -> MaterialTheme.colorScheme.error
                else -> colors.primaryLabel
            }
        )
        if (!statusText.isNullOrBlank()) {
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = statusText,
                modifier = Modifier.widthIn(max = if (showChevron) 180.dp else 230.dp),
                fontSize = 14.sp,
                lineHeight = 20.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = if (enabled) colors.secondaryLabel else colors.tertiaryLabel
            )
        }
        if (showChevron) {
            Spacer(modifier = Modifier.width(4.dp))
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
                tint = colors.tertiaryLabel
            )
        }
    }
}

@Composable
internal fun AccountSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: ImageVector? = null,
    enabled: Boolean = true
) {
    val colors = settingsMaterialColors()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .toggleable(
                value = checked,
                enabled = enabled,
                role = Role.Switch,
                onValueChange = onCheckedChange
            )
            .defaultMinSize(minHeight = AccountRowMinHeight)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (leadingIcon != null) {
            Box(
                modifier = Modifier.size(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = leadingIcon,
                    contentDescription = null,
                    modifier = Modifier.size(22.dp),
                    tint = if (enabled) colors.primaryLabel else colors.tertiaryLabel
                )
            }
            Spacer(modifier = Modifier.width(14.dp))
        }
        Text(
            text = title,
            modifier = Modifier.weight(1f),
            fontSize = 16.sp,
            lineHeight = 22.sp,
            fontWeight = FontWeight.Normal,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            color = if (enabled) colors.primaryLabel else colors.tertiaryLabel
        )
        Spacer(modifier = Modifier.width(12.dp))
        CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 0.dp) {
            Switch(
                checked = checked,
                enabled = enabled,
                onCheckedChange = null,
                colors = settingsSwitchColors()
            )
        }
    }
}

@Composable
internal fun AccountDestructiveCard(
    text: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = settingsMaterialColors()
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = AccountGroupShape,
        color = colors.grouped,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
                .heightIn(min = 56.dp)
                .padding(horizontal = 16.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = text,
                fontSize = 16.sp,
                lineHeight = 22.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = if (enabled) MaterialTheme.colorScheme.error else colors.tertiaryLabel
            )
        }
    }
}

@Composable
internal fun AccountAvatar(
    displayName: String,
    size: Dp = 64.dp,
    png: ByteArray? = null,
    modifier: Modifier = Modifier
) {
    val colors = settingsMaterialColors()
    val initial = firstGrapheme(displayName).uppercase(Locale.getDefault()).ifBlank { "?" }
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(colors.grouped)
            .border(BorderStroke(0.5.dp, colors.separator), CircleShape),
        contentAlignment = Alignment.Center
    ) {
        val image = key(png) {
            val decoded by produceState<ImageBitmap?>(null) {
                if (png != null) {
                    value = withContext(Dispatchers.Default) {
                        runCatching {
                            ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(png))) { _, info, _ ->
                                require(info.mimeType == "image/png" && info.size.width == AVATAR_SIDE && info.size.height == AVATAR_SIDE)
                            }.asImageBitmap()
                        }.getOrNull()
                    }
                }
            }
            decoded
        }
        if (image != null) {
            Image(image, contentDescription = null, modifier = Modifier.size(size))
        } else {
            Text(
                text = initial,
                fontSize = if (size >= 70.dp) 28.sp else 24.sp,
                fontWeight = FontWeight.Medium,
                color = colors.primaryLabel,
                maxLines = 1
            )
        }
    }
}

internal enum class AccountNoticeTone { Warning, Error }

@Composable
internal fun AccountNoticeBanner(
    message: String,
    actionLabel: String,
    tone: AccountNoticeTone = AccountNoticeTone.Warning,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isDark = isSettingsDarkTheme()
    val containerColor = when (tone) {
        AccountNoticeTone.Warning -> if (isDark) WarningContainerDark else WarningContainerLight
        AccountNoticeTone.Error -> if (isDark) ErrorContainerDark else ErrorContainerLight
    }
    val contentColor = when (tone) {
        AccountNoticeTone.Warning -> if (isDark) WarningContentDark else WarningContentLight
        AccountNoticeTone.Error -> MaterialTheme.colorScheme.error
    }
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = AccountBannerShape,
        color = containerColor,
        contentColor = contentColor,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button, onClick = onClick)
                .defaultMinSize(minHeight = 48.dp)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = if (tone == AccountNoticeTone.Warning) {
                    Icons.Outlined.Info
                } else {
                    Icons.Outlined.ErrorOutline
                },
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = contentColor
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = message,
                modifier = Modifier.weight(1f),
                fontSize = 14.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = contentColor
            )
            Spacer(modifier = Modifier.width(8.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = actionLabel,
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    color = contentColor
                )
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = contentColor
                )
            }
        }
    }
}

@Composable
internal fun AccountTopBarRefreshAction(
    busy: Boolean,
    onRefresh: () -> Unit
) {
    val colors = settingsMaterialColors()
    if (busy) {
        Box(
            modifier = Modifier.size(48.dp),
            contentAlignment = Alignment.Center
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(16.dp),
                strokeWidth = 2.dp,
                color = colors.secondaryLabel
            )
        }
    } else {
        IconButton(onClick = onRefresh) {
            Icon(
                imageVector = Icons.Outlined.Refresh,
                contentDescription = stringResource(R.string.cloud_refresh),
                tint = colors.primaryLabel
            )
        }
    }
}

@Composable
internal fun MainCloudState.resolvedDisplayName(): String {
    accountName?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
    accountEmail?.substringBefore('@')?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
    return stringResource(R.string.account_default_display_name)
}

internal fun MainCloudState.syncStatusLabelRes(): Int = when {
    legacyRetrying -> R.string.account_sync_syncing
    legacyPending || skillSyncFailed || syncConflicts.isNotEmpty() || syncMaterializationIssues.isNotEmpty() -> R.string.account_sync_attention
    busy -> R.string.account_sync_syncing
    else -> R.string.account_sync_synced
}

private fun firstGrapheme(text: String): String {
    val trimmed = text.trim()
    if (trimmed.isEmpty()) return ""
    val iterator = BreakIterator.getCharacterInstance()
    iterator.setText(trimmed)
    val end = iterator.next()
    return if (end == BreakIterator.DONE) trimmed.take(1) else trimmed.substring(0, end)
}
