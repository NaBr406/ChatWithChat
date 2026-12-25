package cn.nabr.chatwithchat.presentation.ui.chat

import android.os.PowerManager
import android.provider.Settings
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import cn.nabr.chatwithchat.presentation.common.settingsMaterialColors

@Composable
internal fun ChatLoadingSkeleton(
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val animate = remember(context) {
        val powerSave = context.getSystemService(PowerManager::class.java)?.isPowerSaveMode == true
        val scale = runCatching {
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        }.getOrDefault(1f)
        !powerSave && scale > 0f
    }
    val alpha = if (animate) {
        val transition = rememberInfiniteTransition(label = "chat-skeleton-pulse")
        val value by transition.animateFloat(
            initialValue = 0.42f,
            targetValue = 0.82f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1050, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "chat-skeleton-alpha"
        )
        value
    } else {
        0.62f
    }

    val colors = settingsMaterialColors()
    val bubbleColor = colors.controlFill.copy(alpha = alpha * 0.65f)
    val lineColor = colors.controlFill.copy(alpha = alpha * 0.55f)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) { contentDescription = "正在加载会话" }
            .padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp)
    ) {
        SkeletonRound(
            userWidthFraction = 0.54f,
            assistantLineFractions = listOf(0.92f, 0.84f, 0.62f),
            bubbleColor = bubbleColor,
            lineColor = lineColor
        )
        SkeletonRound(
            userWidthFraction = 0.68f,
            assistantLineFractions = listOf(0.88f, 0.94f, 0.76f, 0.48f),
            bubbleColor = bubbleColor,
            lineColor = lineColor
        )
    }
}

@Composable
private fun SkeletonRound(
    userWidthFraction: Float,
    assistantLineFractions: List<Float>,
    bubbleColor: Color,
    lineColor: Color
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 12.dp),
            contentAlignment = Alignment.CenterEnd
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(userWidthFraction)
                    .height(44.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(bubbleColor)
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            assistantLineFractions.forEachIndexed { index, fraction ->
                Box(
                    modifier = Modifier
                        .fillMaxWidth(fraction)
                        .height(if (index == 0) 16.dp else 14.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(lineColor)
                )
            }
            Spacer(modifier = Modifier.height(2.dp))
        }
    }
}
