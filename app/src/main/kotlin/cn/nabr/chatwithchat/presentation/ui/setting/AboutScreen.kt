package cn.nabr.chatwithchat.presentation.ui.setting

import android.content.ClipData
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Article
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Feedback
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.SystemUpdateAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cn.nabr.chatwithchat.R
import cn.nabr.chatwithchat.presentation.common.AppleBlue
import cn.nabr.chatwithchat.presentation.common.AppleGray
import cn.nabr.chatwithchat.presentation.common.AppleGreen
import cn.nabr.chatwithchat.presentation.common.AppleIndigo
import cn.nabr.chatwithchat.presentation.common.AppleOrange
import cn.nabr.chatwithchat.presentation.common.ApplePurple
import cn.nabr.chatwithchat.presentation.common.AppleRed
import cn.nabr.chatwithchat.presentation.common.SettingsMaterialGroup
import cn.nabr.chatwithchat.presentation.common.SettingsTopAppBar
import cn.nabr.chatwithchat.presentation.common.settingsCanvasBackground
import cn.nabr.chatwithchat.presentation.common.settingsMaterialColors
import kotlinx.coroutines.launch

@Composable
fun AboutScreen(
    onNavigationClick: () -> Unit,
    onNavigationToLicense: () -> Unit,
    onNavigateToDeveloperDebug: () -> Unit
) {
    val scrollState = rememberScrollState()
    val context = LocalContext.current
    val version = context.packageManager.getPackageInfo(context.packageName, 0).versionName
    val clipboardManager = LocalClipboard.current
    val uriHandler = LocalUriHandler.current
    val githubLink = stringResource(R.string.github_link)
    val releasesLink = stringResource(R.string.f_droid_link)
    val actionsLink = stringResource(R.string.play_store_link)
    val bugReportLink = stringResource(R.string.bug_report_link)
    val feedbackLink = stringResource(R.string.feedback_link)
    val scope = rememberCoroutineScope()
    var versionTapCount by rememberSaveable { mutableIntStateOf(0) }

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .settingsCanvasBackground(),
        topBar = {
            SettingsTopAppBar(
                title = stringResource(R.string.about),
                onNavigationClick = onNavigationClick
            )
        },
        containerColor = Color.Transparent
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(innerPadding)
                .verticalScroll(scrollState)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            AboutCardRow(
                title = stringResource(R.string.version),
                trailingText = "v$version",
                leadingIcon = Icons.Outlined.Info,
                leadingIconTint = AppleBlue,
                showArrow = false,
                onClick = {
                    if (isPromptTraceUnlockTap(versionTapCount)) {
                        versionTapCount = 0
                        onNavigateToDeveloperDebug()
                    } else {
                        versionTapCount += 1
                        scope.launch {
                            clipboardManager.setClipEntry(
                                ClipEntry(ClipData.newPlainText("v$version", "v$version"))
                            )
                        }
                    }
                }
            )
            AboutCardRow(
                title = stringResource(R.string.license),
                leadingIcon = Icons.AutoMirrored.Outlined.Article,
                leadingIconTint = AppleGray,
                onClick = onNavigationToLicense
            )
            AboutCardRow(
                title = stringResource(R.string.github),
                leadingIcon = Icons.Outlined.Code,
                leadingIconTint = ApplePurple,
                onClick = { uriHandler.openUri(githubLink) }
            )
            AboutCardRow(
                title = stringResource(R.string.f_droid),
                leadingIcon = Icons.Outlined.SystemUpdateAlt,
                leadingIconTint = AppleGreen,
                onClick = { uriHandler.openUri(releasesLink) }
            )
            AboutCardRow(
                title = stringResource(R.string.play_store),
                leadingIcon = Icons.Outlined.AccountTree,
                leadingIconTint = AppleIndigo,
                onClick = { uriHandler.openUri(actionsLink) }
            )
            AboutCardRow(
                title = stringResource(R.string.bug_report),
                leadingIcon = Icons.Outlined.BugReport,
                leadingIconTint = AppleRed,
                onClick = { uriHandler.openUri(bugReportLink) }
            )
            AboutCardRow(
                title = stringResource(R.string.feedback),
                leadingIcon = Icons.Outlined.Feedback,
                leadingIconTint = AppleOrange,
                onClick = { uriHandler.openUri(feedbackLink) }
            )
            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

@Composable
private fun AboutCardRow(
    title: String,
    leadingIcon: ImageVector,
    leadingIconTint: Color,
    onClick: () -> Unit,
    trailingText: String? = null,
    showArrow: Boolean = true
) {
    val materialColors = settingsMaterialColors()
    SettingsMaterialGroup {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .defaultMinSize(minHeight = 48.dp)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier.size(28.dp),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = leadingIcon,
                    contentDescription = null,
                    modifier = Modifier.size(22.dp),
                    tint = leadingIconTint
                )
            }
            Spacer(modifier = Modifier.size(14.dp))
            Text(
                modifier = Modifier.weight(1f),
                text = title,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyLarge,
                color = materialColors.primaryLabel
            )
            if (trailingText != null) {
                Spacer(modifier = Modifier.size(8.dp))
                Text(
                    text = trailingText,
                    maxLines = 1,
                    style = MaterialTheme.typography.bodyMedium,
                    color = materialColors.secondaryLabel
                )
            }
            if (showArrow) {
                Spacer(modifier = Modifier.size(8.dp))
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = materialColors.tertiaryLabel
                )
            }
        }
    }
}

internal fun isPromptTraceUnlockTap(currentTapCount: Int): Boolean =
    currentTapCount == PROMPT_TRACE_UNLOCK_TAP_COUNT - 1

private const val PROMPT_TRACE_UNLOCK_TAP_COUNT = 7
