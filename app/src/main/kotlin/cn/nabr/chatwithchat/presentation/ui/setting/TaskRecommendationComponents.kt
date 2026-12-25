package cn.nabr.chatwithchat.presentation.ui.setting

import androidx.annotation.DrawableRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.Info
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import cn.nabr.chatwithchat.R
import cn.nabr.chatwithchat.data.cloud.CloudTaskRecommendation
import cn.nabr.chatwithchat.presentation.common.AppleBlue
import cn.nabr.chatwithchat.presentation.common.AppleOrange
import cn.nabr.chatwithchat.presentation.common.ApplePurple
import cn.nabr.chatwithchat.presentation.common.AppleTeal
import cn.nabr.chatwithchat.presentation.common.HigActionDialog
import cn.nabr.chatwithchat.presentation.common.OverflowMenu
import cn.nabr.chatwithchat.presentation.common.OverflowMenuItem

internal data class RecommendationVisual(
    @param:DrawableRes val icon: Int,
    val tint: Color
)

internal fun recommendationVisualForCategory(category: String): RecommendationVisual = when (category.lowercase()) {
    "learning" -> RecommendationVisual(R.drawable.ic_settings_memory, ApplePurple)
    "tracking" -> RecommendationVisual(R.drawable.ic_settings_search, AppleTeal)
    "plan" -> RecommendationVisual(R.drawable.ic_settings_event, AppleBlue)
    "followup" -> RecommendationVisual(R.drawable.ic_settings_clock, AppleBlue)
    else -> RecommendationVisual(R.drawable.ic_settings_scheduled, AppleOrange)
}

@Composable
internal fun TaskRecommendationContextMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    onWhyRecommended: () -> Unit,
    onNotInterested: () -> Unit
) {
    OverflowMenu(expanded = expanded, onDismissRequest = onDismissRequest) {
        OverflowMenuItem(
            label = R.string.task_recommendation_why,
            icon = Icons.Outlined.Info
        ) {
            onDismissRequest()
            onWhyRecommended()
        }
        OverflowMenuItem(
            label = R.string.task_recommendation_not_interested,
            icon = Icons.Outlined.Block
        ) {
            onDismissRequest()
            onNotInterested()
        }
    }
}

@Composable
internal fun TaskRecommendationWhyDialog(
    recommendation: CloudTaskRecommendation,
    canOpenSourceThread: Boolean,
    onOpenSourceThread: (() -> Unit)?,
    onDismissRequest: () -> Unit
) {
    val detail = recommendation.sourceThreadTitle?.takeIf { it.isNotBlank() }
    if (canOpenSourceThread && onOpenSourceThread != null) {
        HigActionDialog(
            title = stringResource(R.string.task_recommendation_why_title),
            message = recommendation.reason,
            detail = detail,
            primaryActionLabel = stringResource(R.string.task_recommendation_open_source),
            onPrimaryAction = {
                onDismissRequest()
                onOpenSourceThread()
            },
            secondaryActionLabel = stringResource(R.string.done),
            onSecondaryAction = onDismissRequest,
            onDismissRequest = onDismissRequest
        )
    } else {
        HigActionDialog(
            title = stringResource(R.string.task_recommendation_why_title),
            message = recommendation.reason,
            detail = detail,
            primaryActionLabel = stringResource(R.string.done),
            onPrimaryAction = onDismissRequest,
            onDismissRequest = onDismissRequest
        )
    }
}
