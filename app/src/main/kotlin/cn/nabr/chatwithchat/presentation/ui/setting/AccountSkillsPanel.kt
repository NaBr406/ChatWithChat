package cn.nabr.chatwithchat.presentation.ui.setting

import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import cn.nabr.chatwithchat.R
import cn.nabr.chatwithchat.data.textskill.InstalledSkillPackage
import cn.nabr.chatwithchat.data.textskill.sha256
import cn.nabr.chatwithchat.presentation.common.HigActionDialog
import cn.nabr.chatwithchat.presentation.common.settingsMaterialColors
import cn.nabr.chatwithchat.presentation.ui.chat.AccountSkillGrant
import cn.nabr.chatwithchat.presentation.ui.chat.AccountSkillLibrary
import cn.nabr.chatwithchat.presentation.ui.chat.AccountSkillPack
import cn.nabr.chatwithchat.presentation.ui.chat.CloudComposerEntryPoint
import cn.nabr.chatwithchat.presentation.ui.chat.MainCloudConversation
import cn.nabr.chatwithchat.presentation.ui.chat.MainCloudState
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val AccountSkillGrant.displayTitle: String get() = "$title · v$version"

private data class SkillReview(
    val pack: AccountSkillPack,
    val content: String,
    val expected: AccountSkillLibrary,
    val uploading: Boolean = false,
    val local: InstalledSkillPackage? = null,
    val grant: AccountSkillGrant? = null
)

internal class SkillControls(
    val header: @Composable () -> Unit,
    val onUpload: (InstalledSkillPackage) -> Unit,
    val onImportUri: (Uri) -> Unit,
    val enabled: Boolean
)

@Composable
internal fun rememberAccountSkillsPanel(
    session: MainCloudConversation,
    state: MainCloudState,
    viewModel: SkillsViewModel,
    local: List<InstalledSkillPackage>,
    report: (String) -> Unit
): SkillControls? {
    val app = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val settings = remember(app) { EntryPointAccessors.fromApplication(app, CloudComposerEntryPoint::class.java).skillSettings() }
    val sync = session.accountSkills ?: return null
    var busy by remember { mutableStateOf(false) }
    var review by remember { mutableStateOf<SkillReview?>(null) }
    var revoke by remember { mutableStateOf<Pair<AccountSkillLibrary, AccountSkillGrant>?>(null) }
    val library = state.skillLibrary
    val colors = settingsMaterialColors()
    fun current() = session.accountSkills === sync && session.state.value.accountEpoch == state.accountEpoch
    fun perform(error: Int = R.string.skill_sync_failed, action: suspend () -> Unit) {
        if (busy || !current()) return
        busy = true
        scope.launch {
            try {
                action()
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                if (current()) report(app.getString(error))
            } finally {
                busy = false
            }
        }
    }
    LaunchedEffect(sync) { perform { sync.refresh() } }
    val header: @Composable () -> Unit = {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.skill_account_library), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = colors.secondaryLabel)
            IconButton(onClick = { perform { session.reloadAccountSkills() } }, enabled = !busy) {
                Icon(Icons.Outlined.Refresh, stringResource(R.string.cloud_refresh), tint = colors.primaryLabel)
            }
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = colors.primaryLabel)
        if (!busy && library == null) Text(stringResource(R.string.skill_sync_failed), color = MaterialTheme.colorScheme.error)
        if (library != null) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                library.packages.sortedByDescending { it.version }.forEach { grant ->
                    SettingsRow(
                        title = if (grant.variants.all { it.dependencies.isNotEmpty() }) {
                            stringResource(R.string.skill_backup_only, grant.displayTitle)
                        } else grant.displayTitle,
                        enabled = !busy,
                        onClick = {
                            perform {
                                val pack = sync.preview(grant, settings)
                                if (current()) review = SkillReview(pack, "", library, grant = grant)
                            }
                        },
                        trailingContent = {
                            IconButton(modifier = Modifier.size(48.dp), enabled = !busy, onClick = { revoke = library to grant }) {
                                Icon(Icons.Outlined.Delete, stringResource(R.string.skill_remove_named, grant.displayTitle), tint = colors.secondaryLabel)
                            }
                        }
                    )
                }
            }
            if (library.packages.isEmpty()) {
                Text(
                    text = stringResource(if (local.isEmpty()) R.string.skill_import_first else R.string.skill_account_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.secondaryLabel
                )
            }
        }
        if (local.isNotEmpty()) {
            Text(stringResource(R.string.skill_on_device), modifier = Modifier.padding(top = 16.dp, bottom = 8.dp), style = MaterialTheme.typography.titleSmall, color = colors.secondaryLabel)
        }
    }
    review?.let { plan ->
        val uploading = plan.uploading
        val previous = plan.expected.packages.filter { it.title == plan.pack.title }.maxByOrNull { it.version }
        val recipient = listOfNotNull(state.accountEmail, state.origin).joinToString("\n")
        HigActionDialog(
            title = when {
                !uploading -> plan.grant?.displayTitle ?: plan.pack.title
                previous != null -> stringResource(R.string.skill_update_title, previous.displayTitle)
                plan.local == null -> stringResource(R.string.skill_cloud_import_title)
                else -> stringResource(R.string.skill_sync_title)
            },
            detail = if (uploading && previous != null) stringResource(R.string.skill_update_notice) else null,
            message = if (uploading) stringResource(R.string.skill_sync_notice, recipient) else null,
            primaryActionLabel = stringResource(
                when {
                    !uploading -> R.string.close
                    plan.local == null -> R.string.confirm
                    else -> R.string.cloud_sync
                }
            ),
            isPrimaryActionEnabled = !busy && (!uploading || (plan.expected == library && (plan.local == null || plan.local in local))),
            onPrimaryAction = {
                review = null
                if (uploading) perform {
                    val content = if (plan.local != null) {
                        val latest = viewModel.reviewAccountPack(plan.local)
                        withContext(Dispatchers.IO) { latest.checkedContent(settings.fetchPlatformV2s()) }
                    } else {
                        plan.content
                    }
                    check(current() && content == plan.content && plan.expected == session.state.value.skillLibrary)
                    sync.upload(plan.expected, content, previous?.id)
                    if (plan.local == null && current()) {
                        report(app.getString(R.string.skills_imported, plan.pack.variants.size))
                    }
                }
            },
            onDismissRequest = { review = null },
            secondaryActionLabel = if (uploading) stringResource(R.string.cancel) else null,
            onSecondaryAction = { review = null },
            maxWidth = 440.dp
        ) {
            plan.pack.variants.forEach { variant ->
                SkillContentBlock(variant.name, variant.body)
                variant.references.forEach { SkillContentBlock(it.path, it.text) }
                if (variant.dependencies.isNotEmpty()) {
                    val dependencies = variant.dependencies.map { dependency ->
                        stringResource(when (dependency) {
                            "mcp" -> R.string.skill_dep_mcp
                            "script" -> R.string.skill_dep_scripts
                            else -> R.string.skill_dep_tools
                        })
                    }
                    Text(
                        text = stringResource(R.string.skill_needs_device, dependencies.joinToString(" · ")),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        }
    }
    revoke?.let { (expected, grant) ->
        HigActionDialog(
            title = stringResource(R.string.skill_revoke_title, grant.displayTitle),
            message = stringResource(R.string.skill_revoke_notice),
            primaryActionLabel = stringResource(R.string.delete),
            primaryActionColor = MaterialTheme.colorScheme.error,
            isPrimaryActionEnabled = !busy && library == expected,
            onPrimaryAction = {
                revoke = null
                perform {
                    sync.revoke(expected, grant)
                    if (current()) session.reloadAccountSkills()
                }
            },
            onDismissRequest = { revoke = null },
            secondaryActionLabel = stringResource(R.string.cancel),
            onSecondaryAction = { revoke = null }
        )
    }
    val upload: (InstalledSkillPackage) -> Unit = { item ->
        perform(R.string.skill_upload_unavailable) {
            val expected = checkNotNull(library)
            val pack = viewModel.reviewAccountPack(item)
            val content = withContext(Dispatchers.IO) { pack.checkedContent(settings.fetchPlatformV2s()) }
            if (current()) {
                if (expected.packages.any { it.digest == sha256(content) }) {
                    report(app.getString(R.string.skill_already_saved))
                } else review = SkillReview(pack, content, expected, uploading = true, local = item)
            }
        }
    }
    val importToCloud: (Uri) -> Unit = { uri ->
        if (!busy && current()) {
            busy = true
            scope.launch {
                try {
                    val expected = session.state.value.skillLibrary ?: run {
                        try {
                            sync.refresh()
                        } catch (cancel: CancellationException) {
                            throw cancel
                        } catch (_: Exception) {
                            if (current()) report(app.getString(R.string.skill_sync_failed))
                            return@launch
                        }
                        session.state.value.skillLibrary
                    }
                    if (expected == null || !current()) {
                        if (current()) report(app.getString(R.string.skill_sync_failed))
                        return@launch
                    }
                    val pack = try {
                        viewModel.inspectAccountPack(uri)
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (error: Exception) {
                        if (current()) report(error.message ?: app.getString(R.string.skill_import_failed))
                        return@launch
                    }
                    val content = try {
                        withContext(Dispatchers.IO) { pack.checkedContent(settings.fetchPlatformV2s()) }
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (_: Exception) {
                        if (current()) report(app.getString(R.string.skill_upload_unavailable))
                        return@launch
                    }
                    if (current()) {
                        if (expected.packages.any { it.digest == sha256(content) }) {
                            report(app.getString(R.string.skill_already_saved))
                        } else {
                            review = SkillReview(pack, content, expected, uploading = true)
                        }
                    }
                } finally {
                    busy = false
                }
            }
        }
    }
    return SkillControls(header, upload, importToCloud, !busy && library != null)
}
