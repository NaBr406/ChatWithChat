package cn.nabr.chatwithchat.presentation.common

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import cn.nabr.chatwithchat.R
import cn.nabr.chatwithchat.data.cloud.LegacyProgress

@Composable
internal fun LegacyMigrationProgress(
    progress: LegacyProgress,
    modifier: Modifier = Modifier,
    title: String? = null
) {
    val colors = settingsMaterialColors()
    val counts = when {
        progress.totalNotes == 0 -> stringResource(
            R.string.legacy_progress_chats, progress.completedChats, progress.totalChats
        )
        progress.totalChats == 0 -> stringResource(
            R.string.legacy_progress_notes, progress.completedNotes, progress.totalNotes
        )
        else -> stringResource(
            R.string.legacy_progress_both,
            progress.completedChats, progress.totalChats, progress.completedNotes, progress.totalNotes
        )
    }
    Column(modifier = modifier.fillMaxWidth()) {
        if (title != null) {
            Text(text = title, style = MaterialTheme.typography.bodyMedium, color = colors.primaryLabel)
        }
        Text(text = counts, style = MaterialTheme.typography.bodySmall, color = colors.primaryLabel)
        LinearProgressIndicator(
            progress = { progress.fraction },
            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
            color = colors.primaryLabel,
            trackColor = colors.separatorStrong
        )
    }
}
