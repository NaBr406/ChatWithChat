package cn.nabr.chatwithchat.presentation.ui.account

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.CloudSync
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.History
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.nabr.chatwithchat.R
import cn.nabr.chatwithchat.presentation.common.HigActionDialog
import cn.nabr.chatwithchat.presentation.common.LegacyMigrationProgress
import cn.nabr.chatwithchat.presentation.common.SettingsTopAppBar
import cn.nabr.chatwithchat.presentation.common.settingsCanvasBackground
import cn.nabr.chatwithchat.presentation.common.settingsMaterialColors
import cn.nabr.chatwithchat.presentation.ui.chat.MainCloudConversationHost
import kotlinx.coroutines.launch

@Composable
internal fun AccountSyncScreen(onBack: () -> Unit) {
    val session = MainCloudConversationHost.forApplication(LocalContext.current)
    val state by session.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var showMigrationDetail by remember(state.accountEpoch) { mutableStateOf(false) }

    LaunchedEffect(state.connected) {
        if (!state.connected) onBack()
    }

    val refreshAll = {
        session.refreshDrawer()
        if (state.byok) session.refreshCloudModels()
        if (state.accountSkillsAvailable) {
            scope.launch { runCatching { session.reloadAccountSkills() } }
        }
    }

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .settingsCanvasBackground(),
        containerColor = Color.Transparent,
        contentColor = settingsMaterialColors().primaryLabel,
        topBar = {
            SettingsTopAppBar(
                title = stringResource(R.string.account_cloud_sync),
                onNavigationClick = onBack,
                actions = {
                    AccountTopBarRefreshAction(
                        busy = state.busy || state.legacyRetrying,
                        onRefresh = refreshAll
                    )
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(padding)
                .consumeWindowInsets(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
        ) {
            if (state.legacyPending && !state.legacyRetrying) {
                Spacer(modifier = Modifier.height(8.dp))
                AccountNoticeBanner(
                    message = stringResource(R.string.account_migration_banner),
                    actionLabel = stringResource(R.string.account_view_details),
                    tone = AccountNoticeTone.Warning,
                    onClick = { showMigrationDetail = true }
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            AccountGroupContainer {
                AccountGroupRow(
                    title = stringResource(R.string.account_sync_status),
                    leadingIcon = Icons.Outlined.CloudSync,
                    statusText = stringResource(state.syncStatusLabelRes()),
                    showChevron = false
                )
                AccountGroupDivider(hasLeadingIcon = true)
                AccountGroupRow(
                    title = stringResource(R.string.account_sync_chats),
                    leadingIcon = Icons.Outlined.ChatBubbleOutline,
                    statusText = if (state.threadsLoaded) {
                        stringResource(R.string.account_sync_count_items, state.threads.size)
                    } else {
                        stringResource(R.string.cloud_unknown)
                    },
                    showChevron = false
                )
                if (state.byok) {
                    AccountGroupDivider(hasLeadingIcon = true)
                    AccountGroupRow(
                        title = stringResource(R.string.account_sync_models),
                        leadingIcon = Icons.Outlined.AutoAwesome,
                        statusText = stringResource(R.string.account_sync_count_items, state.cloudModels.size),
                        showChevron = false
                    )
                }
                if (state.accountSkillsAvailable) {
                    AccountGroupDivider(hasLeadingIcon = true)
                    val skillStatus = when {
                        state.skillSyncFailed -> stringResource(R.string.account_sync_skill_failed)
                        state.skillLibrary != null -> stringResource(
                            R.string.account_sync_count_items,
                            state.skillLibrary?.packages?.size ?: 0
                        )
                        else -> stringResource(R.string.cloud_unknown)
                    }
                    AccountGroupRow(
                        title = stringResource(R.string.account_sync_skills),
                        leadingIcon = Icons.Outlined.Extension,
                        statusText = skillStatus,
                        showChevron = false
                    )
                }
                val progress = state.legacyProgress
                if (state.legacyPending || state.legacyRetrying || progress != null) {
                    AccountGroupDivider(hasLeadingIcon = true)
                    AccountGroupRow(
                        title = stringResource(R.string.account_sync_legacy_migration),
                        leadingIcon = Icons.Outlined.History,
                        statusText = stringResource(
                            when {
                                state.legacyRetrying && state.legacyPending -> R.string.legacy_progress_retry
                                state.legacyRetrying -> R.string.account_sync_syncing
                                state.legacyPending -> R.string.account_sync_legacy_pending
                                else -> R.string.account_sync_legacy_done
                            }
                        ),
                        showChevron = state.legacyPending,
                        onClick = if (state.legacyPending) ({ showMigrationDetail = true }) else null
                    )
                    if (progress != null) {
                        LegacyMigrationProgress(
                            progress = progress,
                            modifier = Modifier.padding(start = 54.dp, end = 16.dp, bottom = 14.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(28.dp))
        }
    }

    if (showMigrationDetail && state.legacyPending) {
        val statusLine = stringResource(
            if (state.legacyRetrying) {
                R.string.account_migration_status_retrying
            } else {
                R.string.account_migration_status_waiting
            }
        )
        HigActionDialog(
            title = stringResource(R.string.account_migration_detail_title),
            message = stringResource(R.string.account_migration_detail_body),
            detail = statusLine,
            primaryActionLabel = stringResource(R.string.account_retry_now),
            isPrimaryActionEnabled = !state.legacyRetrying,
            onPrimaryAction = {
                showMigrationDetail = false
                session.retryLegacyMigration()
            },
            secondaryActionLabel = stringResource(R.string.cancel),
            onSecondaryAction = { showMigrationDetail = false },
            onDismissRequest = { showMigrationDetail = false }
        )
    }
}
