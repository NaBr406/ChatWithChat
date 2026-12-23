package cn.nabr.chatwithchat.presentation.ui.chat

import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import kotlin.math.exp

/**
 * Unified visual generation lifecycle for a chat screen.
 *
 * Network completion (`isIdle`) does not mean visual generation has finished: the text pacer may
 * still be draining buffered characters, per-grapheme reveal animations may still be fading in,
 * and Markdown/MathJax/OpenUI layout may still be settling. The auto-scroll controller observes
 * this single lifecycle instead of relying on fixed post-idle delays or conflicting jump callbacks.
 */
@Stable
internal class ChatVisualLifecycle {
    private val activePacerTokens = mutableSetOf<Any>()
    private val activeRevealTokens = mutableSetOf<Any>()

    var isNetworkStreaming: Boolean by mutableStateOf(false)
        private set
    var isPacerDraining: Boolean by mutableStateOf(false)
        private set
    var isRevealAnimating: Boolean by mutableStateOf(false)
        private set
    var layoutMutationSignal: Int by mutableIntStateOf(0)
        private set
    var lastLayoutMutationMs: Long by mutableLongStateOf(0L)
        private set

    val isVisuallyActive: Boolean
        get() = isNetworkStreaming || isPacerDraining || isRevealAnimating

    fun updateNetworkStreaming(streaming: Boolean) {
        if (isNetworkStreaming != streaming) {
            isNetworkStreaming = streaming
        }
    }

    fun setPacerDraining(token: Any, draining: Boolean) {
        val changed = if (draining) activePacerTokens.add(token) else activePacerTokens.remove(token)
        if (changed) {
            isPacerDraining = activePacerTokens.isNotEmpty()
        }
    }

    fun setRevealAnimating(token: Any, animating: Boolean) {
        val changed = if (animating) activeRevealTokens.add(token) else activeRevealTokens.remove(token)
        if (changed) {
            isRevealAnimating = activeRevealTokens.isNotEmpty()
        }
    }

    fun notifyContentLayoutChanged(nowMs: Long = monotonicMillis()) {
        lastLayoutMutationMs = nowMs
        layoutMutationSignal++
    }
}

internal val LocalChatVisualLifecycle = staticCompositionLocalOf<ChatVisualLifecycle?> { null }

/**
 * Closed-form critically damped spring for smooth, refresh-rate-independent bottom following.
 *
 * Properties:
 * - Velocity-continuous across line wraps and sudden block expansions.
 * - Zero overshoot and zero reverse bounce (delta is always in `0f..gapPx`).
 * - Identical physical trajectory at 60Hz, 90Hz, and 120Hz.
 * - Smoothly absorbs small growth while catching up rapidly on large gaps (tables, tool cards, bursts).
 */
internal class CriticallyDampedScrollSpring(
    private val baseTimeConstantMs: Float = DEFAULT_TIME_CONSTANT_MS,
    private val fastCatchUpTimeConstantMs: Float = FAST_CATCH_UP_TIME_CONSTANT_MS
) {
    var velocityPxPerMs: Float = 0f
        private set

    fun reset() {
        velocityPxPerMs = 0f
    }

    fun step(gapPx: Float, frameMillis: Float): Float {
        if (gapPx <= SNAP_THRESHOLD_PX) {
            velocityPxPerMs = 0f
            return gapPx.coerceAtLeast(0f)
        }
        val dt = frameMillis.coerceIn(1f, MAX_STEP_FRAME_MS)
        // For very large gaps (e.g. a large table or burst arriving), slightly shorten the time
        // constant so we catch up swiftly while preserving continuous velocity and zero overshoot.
        val largeGapBlend = ((gapPx - LARGE_GAP_START_PX) / LARGE_GAP_SPAN_PX).coerceIn(0f, 1f)
        val tau = baseTimeConstantMs + (fastCatchUpTimeConstantMs - baseTimeConstantMs) * largeGapBlend
        val omega = 1f / tau
        val gapRate = -velocityPxPerMs
        val decay = exp(-omega * dt)
        val nextGap = (gapPx + (gapRate + omega * gapPx) * dt) * decay
        val nextGapRate = (gapRate - omega * (gapRate + omega * gapPx) * dt) * decay
        velocityPxPerMs = (-nextGapRate).coerceAtLeast(0f)
        return (gapPx - nextGap).coerceIn(0f, gapPx)
    }

    companion object {
        const val DEFAULT_TIME_CONSTANT_MS = 60f
        const val FAST_CATCH_UP_TIME_CONSTANT_MS = 38f
        const val SNAP_THRESHOLD_PX = 0.5f
        private const val MAX_STEP_FRAME_MS = 50f
        private const val LARGE_GAP_START_PX = 240f
        private const val LARGE_GAP_SPAN_PX = 960f
    }
}

/**
 * Estimates the remaining forward scroll distance (px) from the viewport bottom to the bottom of
 * the list without requiring the 1dp bottom spacer item to be inside `visibleItemsInfo`.
 *
 * Previously, whenever the active turn grew by a single line and pushed the 1dp bottom spacer 1px
 * below the viewport, `lastVisible.index != lastIndex` triggered an abrupt `requestScrollToItem`
 * jump. Computing exact gap from the active turn (`lastIndex - 1`) eliminates all wrap teleports.
 */
internal fun estimateRemainingBottomGapPx(
    layoutInfo: LazyListLayoutInfo,
    bottomSpacerHeightPx: Float = 1f
): Float {
    val totalCount = layoutInfo.totalItemsCount
    if (totalCount <= 0) return 0f
    val visible = layoutInfo.visibleItemsInfo
    if (visible.isEmpty()) return 0f

    val contentEnd = layoutInfo.viewportEndOffset - layoutInfo.afterContentPadding
    val lastIndex = totalCount - 1
    val lastVisible = visible.last()

    return when {
        lastVisible.index == lastIndex -> {
            (lastVisible.offset + lastVisible.size - contentEnd).coerceAtLeast(0).toFloat()
        }
        lastVisible.index == lastIndex - 1 -> {
            // The active turn itself is visible; the 1dp bottom spacer sits immediately below it.
            val turnBottom = lastVisible.offset + lastVisible.size + bottomSpacerHeightPx
            (turnBottom - contentEnd).coerceAtLeast(0f)
        }
        else -> {
            val visibleTail = (lastVisible.offset + lastVisible.size - contentEnd).coerceAtLeast(0).toFloat()
            val avgItemSize = visible
                .map { it.size }
                .average()
                .toFloat()
                .coerceAtLeast(160f)
            val missingTurns = (lastIndex - 1 - lastVisible.index).coerceAtLeast(1)
            visibleTail + missingTurns * avgItemSize + bottomSpacerHeightPx
        }
    }
}

/**
 * Tracks a reading anchor while the user is scrolled up in [ChatScrollIntent.ReadingHistory] so
 * asynchronous height changes above the viewport (images, MathJax, OpenUI, tool cards, thinking
 * expand/collapse) can be compensated cleanly without shifting the paragraph the user is reading.
 */
internal class ReadingAnchorCompensator {
    private var anchorKey: Any? = null
    private var anchorOffsetPx: Int? = null

    fun reset() {
        anchorKey = null
        anchorOffsetPx = null
    }

    fun captureFrom(layoutInfo: LazyListLayoutInfo, bottomKey: Any) {
        val anchorItem = layoutInfo.visibleItemsInfo.firstOrNull { it.key != bottomKey }
        if (anchorItem == null) {
            reset()
        } else {
            anchorKey = anchorItem.key
            anchorOffsetPx = anchorItem.offset
        }
    }

    /**
     * Returns the scroll delta (positive = scroll down) needed to keep the anchored item at its
     * exact screen Y coordinate if items above it grew or shrank, or `0f` if unchanged.
     */
    fun computeCompensationDeltaPx(layoutInfo: LazyListLayoutInfo): Float {
        val key = anchorKey ?: return 0f
        val expectedOffset = anchorOffsetPx ?: return 0f
        val current = layoutInfo.visibleItemsInfo.firstOrNull { it.key == key } ?: return 0f
        val shift = current.offset - expectedOffset
        if (shift == 0) return 0f
        // If anchor shifted down (+shift px because something above grew), scrolling forward by
        // +shift brings it right back to expectedOffset.
        return shift.toFloat()
    }
}
