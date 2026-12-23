package cn.nabr.chatwithchat.presentation.ui.chat

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yogesharc.thinkingorbs.Orb
import com.yogesharc.thinkingorbs.OrbState
import cn.nabr.chatwithchat.R
import cn.nabr.chatwithchat.data.database.entity.ToolProgressState
import cn.nabr.chatwithchat.data.database.entity.ToolProgressStatus
import cn.nabr.chatwithchat.presentation.common.settingsMaterialColors
import cn.nabr.chatwithchat.presentation.theme.ChatWithChatTheme

internal const val THINKING_HEADER_TEST_TAG = "thinking-header"
internal const val THINKING_CONTENT_TEST_TAG = "thinking-content"

@Composable
fun ThinkingBlock(
    modifier: Modifier = Modifier,
    thoughts: String,
    contentIdentity: Any = thoughts,
    isLoading: Boolean = false,
    isThinking: Boolean = isLoading,
    isAnswerVisible: Boolean = false,
    initiallyExpanded: Boolean = isLoading
) {
    if (thoughts.isBlank()) return

    val visibleThoughts = rememberSmoothedStreamingText(
        targetText = thoughts,
        isStreaming = isThinking,
        contentIdentity = contentIdentity
    )
    ThinkingBlockContent(
        modifier = modifier,
        thoughts = thoughts,
        visibleThoughts = visibleThoughts,
        isThoughtTextAnimating = isThinking || visibleThoughts != thoughts,
        isThinking = isThinking,
        contentIdentity = contentIdentity,
        isLoading = isLoading,
        isAnswerVisible = isAnswerVisible,
        initiallyExpanded = initiallyExpanded
    )
}

@Composable
internal fun ThinkingBlockContent(
    modifier: Modifier,
    thoughts: String,
    visibleThoughts: String,
    isThoughtTextAnimating: Boolean,
    /**
     * Whether the model is reasoning right now, as reported by the stream (see `handleStates`'
     * `onThinkingChanged`). Drives the header only: the animated orb and "thinking" label while true,
     * the settled orb and "finished" label otherwise, including for every message loaded from history.
     */
    isThinking: Boolean,
    contentIdentity: Any,
    isLoading: Boolean,
    isAnswerVisible: Boolean,
    initiallyExpanded: Boolean,
    toolProgress: List<ToolProgressState> = emptyList(),
    showToolCards: Boolean = false,
    onRetryAfterToolPermission: (() -> Unit)? = null
) {
    if (thoughts.isBlank() && toolProgress.isEmpty()) return

    val materialColors = settingsMaterialColors()
    val runningTool = toolProgress.lastOrNull {
        it.status == ToolProgressStatus.Running || it.status == ToolProgressStatus.Waiting
    }.takeIf { isLoading }
    val isActive = isThinking || runningTool != null
    val headerLabel = runningTool?.primaryText() ?: stringResource(
        if (isThinking) R.string.thinking_in_progress_compact else R.string.thinking_complete
    )
    // MathJax 要等整条回复收尾才接管。分步执行时推理会中断又恢复，跟着 isThoughtTextAnimating 开关
    // 会让公式在原生降级渲染和 WebView 渲染之间来回切，回填的高度反复改写 heightIn，把下方正文顶乱。
    val useMathJax = !isLoading && !isThoughtTextAnimating
    // 正文已经在下面了就不要展开着进场：模型也可能先吐正文再吐 <thinking>，
    // 那种顺序下"先展开再自动收起"会闪一下。
    var isExpanded by rememberSaveable(contentIdentity) {
        mutableStateOf(initiallyExpanded && (!isAnswerVisible || runningTool != null))
    }
    val rotationAngle by animateFloatAsState(
        targetValue = if (isExpanded) 180f else 0f,
        animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing),
        label = "thinking_expansion"
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 44.dp)
                .clickable {
                    isExpanded = !isExpanded
                }
                .padding(horizontal = 4.dp, vertical = 8.dp)
                .testTag(THINKING_HEADER_TEST_TAG),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val orbColor by animateColorAsState(
                targetValue = if (isActive) materialColors.primaryLabel else materialColors.secondaryLabel,
                animationSpec = tween(durationMillis = THINKING_STATE_CROSSFADE_MILLIS),
                label = "thinking_orb_color"
            )
            Orb(
                state = runningTool?.orbState() ?: if (isActive) OrbState.Reasoning else OrbState.Idle,
                paused = !isActive,
                color = orbColor
            )
            Spacer(modifier = Modifier.width(8.dp))
            AnimatedContent(
                targetState = headerLabel,
                transitionSpec = {
                    fadeIn(tween(THINKING_STATE_CROSSFADE_MILLIS)) togetherWith
                        fadeOut(tween(THINKING_STATE_CROSSFADE_MILLIS / 2))
                },
                label = "thinking_label",
                modifier = Modifier.weight(1f, fill = false)
            ) { label ->
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = 14.sp,
                        lineHeight = 20.sp,
                        fontWeight = FontWeight.Medium,
                        letterSpacing = 0.sp
                    ),
                    color = materialColors.secondaryLabel,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.thinkingShimmer(active = isActive, highlight = materialColors.primaryLabel)
                )
            }
            Spacer(modifier = Modifier.width(4.dp))
            Icon(
                imageVector = Icons.Rounded.KeyboardArrowDown,
                contentDescription = if (isExpanded) {
                    stringResource(R.string.collapse)
                } else {
                    stringResource(R.string.expand)
                },
                tint = materialColors.tertiaryLabel,
                modifier = Modifier
                    .size(18.dp)
                    .rotate(rotationAngle)
            )
        }

        AnimatedVisibility(
            visible = isExpanded,
            enter = expandVertically(
                animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing),
                expandFrom = Alignment.Top,
                clip = true
            ) + fadeIn(
                animationSpec = tween(durationMillis = 120),
                initialAlpha = 0.72f
            ),
            exit = shrinkVertically(
                animationSpec = tween(durationMillis = 140, easing = FastOutLinearInEasing),
                shrinkTowards = Alignment.Top,
                clip = true
            ) + fadeOut(
                animationSpec = tween(durationMillis = 90)
            )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 30.dp, end = 4.dp)
                    .testTag(THINKING_CONTENT_TEST_TAG),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                var start = 0
                for (index in 0..toolProgress.size) {
                    val state = toolProgress.getOrNull(index)
                    val anchor = state?.thoughtOffset?.coerceIn(start, thoughts.length) ?: visibleThoughts.length
                    val isWaitingForText = anchor > visibleThoughts.length
                    val isTail = state == null || isWaitingForText
                    val end = minOf(anchor, visibleThoughts.length)
                    if (end > start) {
                        key(start) {
                            ThinkingParagraphs(
                                text = visibleThoughts.substring(start, end),
                                isStreaming = isTail && (isLoading || isThoughtTextAnimating),
                                isAnimating = isTail && isThoughtTextAnimating,
                                contentIdentity = contentIdentity,
                                useMathJax = useMathJax,
                                contentColor = materialColors.secondaryLabel
                            )
                        }
                    }
                    if (state == null || isWaitingForText) break
                    key(index) { ToolActivityLine(state, onRetryAfterToolPermission, showToolCards) }
                    start = end
                }
            }
        }
    }
}

@Composable
private fun ThinkingParagraphs(
    text: String,
    isStreaming: Boolean,
    isAnimating: Boolean,
    contentIdentity: Any,
    useMathJax: Boolean,
    contentColor: Color
) {
    if (text.isBlank()) return
    StreamingRevealContent(
        content = text,
        identity = contentIdentity,
        isStreaming = isStreaming,
        style = ChatMarkdownStyle.THINKING
    ) {
        IncrementalThinkingMarkdown(
            thoughts = text,
            isStreaming = isStreaming,
            isPendingAnimating = isAnimating,
            contentIdentity = contentIdentity,
            useMathJax = useMathJax,
            contentColor = contentColor,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

/**
 * A light band sweeping across the "thinking" label, after thinking-orbs' demo pills.
 *
 * The sweep is drawn over the already-drawn glyphs with SrcAtop in an offscreen layer, so it only ever
 * tints the text, and its progress is read in the draw phase: each frame is a redraw, not a recomposition.
 */
@Composable
private fun Modifier.thinkingShimmer(active: Boolean, highlight: Color): Modifier {
    if (!active) return this
    val transition = rememberInfiniteTransition(label = "thinking_shimmer")
    val progress = transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(durationMillis = THINKING_SHIMMER_MILLIS, easing = LinearEasing)),
        label = "thinking_shimmer_progress"
    )
    return this
        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithContent {
            drawContent()
            val band = size.width.coerceAtLeast(1f) * 0.7f
            val start = -band + (size.width + band * 2f) * progress.value - band
            drawRect(
                brush = Brush.horizontalGradient(
                    colors = listOf(Color.Transparent, highlight, Color.Transparent),
                    startX = start,
                    endX = start + band * 2f
                ),
                blendMode = BlendMode.SrcAtop
            )
        }
}

private const val THINKING_STATE_CROSSFADE_MILLIS = 220
private const val THINKING_SHIMMER_MILLIS = 1700

@Preview(name = "Thinking - Completed", widthDp = 390)
@Composable
private fun ThinkingBlockPreview() {
    ChatWithChatTheme {
        ThinkingBlock(
            thoughts = """
                1. First, identify the user's goal.
                2. Check the available context and constraints.
                3. Produce a concise final answer.
            """.trimIndent(),
            isLoading = false,
            initiallyExpanded = true,
            modifier = Modifier.padding(16.dp)
        )
    }
}

@Preview(name = "Thinking - Streaming", widthDp = 390)
@Composable
private fun ThinkingBlockLoadingPreview() {
    ChatWithChatTheme {
        ThinkingBlock(
            thoughts = """
                1. Analyzing the request and the current project style.
                2. Comparing the reasoning hierarchy with the final response.
                3. Checking the streaming layout behavior.
            """.trimIndent(),
            isLoading = true,
            modifier = Modifier.padding(16.dp)
        )
    }
}
