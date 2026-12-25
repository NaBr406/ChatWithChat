package cn.nabr.chatwithchat.presentation.ui.chat

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import kotlin.math.exp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive

internal const val STREAMING_TEXT_SMOOTHING_ENABLED = true
private const val STREAMING_TEXT_FRAME_MILLIS = 24L
internal const val STREAMING_TEXT_COMPLETION_FRAME_COUNT = 80

internal data class SerializedStreamingText(
    val text: String,
    val thoughts: String,
    val isTextAnimating: Boolean,
    val isThoughtTextAnimating: Boolean
)

private enum class StreamingPresentationSide {
    THOUGHTS,
    TEXT
}

@Composable
internal fun rememberSmoothedStreamingText(
    targetText: String,
    isStreaming: Boolean,
    contentIdentity: Any
): String {
    var visibleText by remember(contentIdentity) {
        mutableStateOf(targetText)
    }
    var shouldAnimatePendingText by remember(contentIdentity) {
        mutableStateOf(false)
    }
    val latestTargetText by rememberUpdatedState(targetText)

    LaunchedEffect(contentIdentity, targetText, isStreaming) {
        if (isStreaming) {
            shouldAnimatePendingText = true
        }
        if (!isStreaming && !shouldAnimatePendingText) {
            visibleText = targetText
        } else if (visibleText.length > targetText.length || !targetText.startsWith(visibleText)) {
            visibleText = targetText.take(safeTextEnd(targetText, commonPrefixLength(visibleText, targetText)))
        }
    }

    LaunchedEffect(contentIdentity, isStreaming) {
        if (!isStreaming && !shouldAnimatePendingText) {
            visibleText = latestTargetText
            return@LaunchedEffect
        }

        var completionStartIndex = visibleText.length
        var completionFrame = 0
        while (isActive) {
            val target = latestTargetText
            when {
                target.isEmpty() -> visibleText = ""
                visibleText.length > target.length || !target.startsWith(visibleText) -> {
                    visibleText = target.take(safeTextEnd(target, commonPrefixLength(visibleText, target)))
                    completionStartIndex = visibleText.length
                    completionFrame = 0
                }
                visibleText.length < target.length -> {
                    if (!isStreaming) completionFrame++
                    visibleText = target.take(
                        if (isStreaming) {
                            nextStreamingTextEnd(
                                text = target,
                                currentIndex = visibleText.length
                            )
                        } else {
                            nextCompletedStreamingTextEnd(
                                text = target,
                                currentIndex = visibleText.length,
                                completionStartIndex = completionStartIndex,
                                completionFrame = completionFrame
                            )
                        }
                    )
                }
            }
            if (!isStreaming && visibleText == target) {
                shouldAnimatePendingText = false
                return@LaunchedEffect
            }
            delay(STREAMING_TEXT_FRAME_MILLIS)
        }
    }

    return visibleText
}

/**
 * Turns bursty provider arrivals into a smooth, low-latency flow of grapheme clusters.
 *
 * Coordinated with [StreamingRevealTimeline] so the pacer absorbs irregular network bursts
 * without stacking a second multi-hundred-millisecond queue on top of per-grapheme fade-in:
 * - First character arrives with zero artificial wait.
 * - Keeps a compact adaptive reserve ([bufferMillis]) to bridge 100-300ms network jitter.
 * - Smoothly ramps speed with EMA arrival estimation and catches up backlog within [maxLatencyMillis].
 * - Drains naturally during network pauses and finishes promptly after stream completion.
 */
internal class StreamingTextPacer(
    private val bufferMillis: Float = 155f,
    private val catchUpMillis: Float = 480f,
    private val speedTimeConstantMillis: Float = 180f,
    private val maxLatencyMillis: Float = 480f,
    private val rateTimeConstantMillis: Float = 1_200f,
    private val minCharsPerMillis: Float = 0.02f
) {
    private var observedTotal = -1
    private var arrivedSinceStart = 0
    private var millisSinceStart = 0f
    private var arrivalCharsPerMillis = 0f
    private var releaseCharsPerMillis = 0f
    private var drainCharsPerMillis = 0f
    private var credit = 0f
    private var idleSinceLastArrivalMillis = 0f
    private var hasReleasedAny = false

    /** Returns how many UTF-16 code units to release in a step lasting [frameMillis]. */
    fun advance(frameMillis: Float, targetTotal: Int, backlog: Int, isStreaming: Boolean): Int {
        val elapsed = frameMillis.coerceAtLeast(1f)
        val dt = elapsed.coerceAtMost(32f)
        if (observedTotal < 0) observedTotal = targetTotal - backlog
        val targetChanged = targetTotal != observedTotal
        val arrived = (targetTotal - observedTotal).coerceAtLeast(0)
        observedTotal = targetTotal

        if (arrived > 0) {
            // After a long network pause (>1.2s), gently rebase arrival average so resumption ramps cleanly.
            if (idleSinceLastArrivalMillis > PAUSE_RESET_MILLIS && arrivedSinceStart > 0) {
                arrivalCharsPerMillis *= 0.7f
            }
            idleSinceLastArrivalMillis = 0f
        } else {
            idleSinceLastArrivalMillis += elapsed
        }

        if (
            isStreaming &&
            (arrived > 0 || (arrivedSinceStart > 0 && idleSinceLastArrivalMillis <= RESERVE_PAUSE_THRESHOLD_MILLIS))
        ) {
            arrivedSinceStart += arrived
            millisSinceStart += elapsed
            arrivalCharsPerMillis = if (millisSinceStart < rateTimeConstantMillis) {
                arrivedSinceStart / maxOf(millisSinceStart, WARM_UP_MIN_MILLIS)
            } else {
                arrivalCharsPerMillis + (arrived / elapsed - arrivalCharsPerMillis) *
                    (1f - exp(-elapsed / rateTimeConstantMillis))
            }
        }
        if (isStreaming || targetChanged || backlog <= 0) drainCharsPerMillis = 0f
        if (backlog <= 0) {
            credit = 0f
            // Smoothly decay release velocity across brief dry spells instead of cliff-resetting to 0,
            // preventing slow-then-surge stutters when high-speed bursts have short inter-packet gaps.
            releaseCharsPerMillis *= exp(-elapsed / IDLE_SPEED_DECAY_MILLIS)
            if (releaseCharsPerMillis < minCharsPerMillis * 0.5f) {
                releaseCharsPerMillis = 0f
            }
            return 0
        }

        // Immediate first-character response: never make the user wait for a buffer to fill.
        if (!hasReleasedAny && isStreaming && backlog > 0) {
            hasReleasedAny = true
            val firstBurst = minOf(backlog, 2)
            credit = 0f
            releaseCharsPerMillis = maxOf(releaseCharsPerMillis, minCharsPerMillis)
            return firstBurst
        }

        val perMillis = if (isStreaming) {
            releaseCharsPerMillis *= exp(-(elapsed - dt) / speedTimeConstantMillis)
            // Keep full reserve across normal 100-300ms burst gaps; relax only during genuine pauses (>420ms).
            val pauseOverMillis = (idleSinceLastArrivalMillis - RESERVE_PAUSE_THRESHOLD_MILLIS).coerceAtLeast(0f)
            val reserveDecay = exp(-pauseOverMillis / RESERVE_RELAX_MILLIS)
            val reserve = arrivalCharsPerMillis * bufferMillis * reserveDecay
            val wanted = (arrivalCharsPerMillis + (backlog - reserve) / catchUpMillis)
                .coerceAtLeast(maxOf(arrivalCharsPerMillis * 0.4f, minCharsPerMillis))
            releaseCharsPerMillis += (wanted - releaseCharsPerMillis) * (1f - exp(-dt / speedTimeConstantMillis))
            maxOf(releaseCharsPerMillis, backlog / maxLatencyMillis, minCharsPerMillis)
        } else {
            if (drainCharsPerMillis == 0f) {
                val liveSpeed = maxOf(releaseCharsPerMillis, MIN_DRAIN_CHARS_PER_MILLIS)
                val duration = (backlog / liveSpeed).coerceIn(MIN_DRAIN_MILLIS, MAX_DRAIN_MILLIS)
                drainCharsPerMillis = backlog / duration
            }
            drainCharsPerMillis
        }
        credit = (credit + perMillis * dt).coerceAtMost(backlog.toFloat())
        val release = credit.toInt()
        credit -= release
        if (release > 0) hasReleasedAny = true
        return release
    }

    private companion object {
        const val WARM_UP_MIN_MILLIS = 120f
        const val MIN_DRAIN_MILLIS = 120f
        const val MAX_DRAIN_MILLIS = 320f
        const val MIN_DRAIN_CHARS_PER_MILLIS = 0.25f
        const val PAUSE_RESET_MILLIS = 1_200f
        const val RESERVE_PAUSE_THRESHOLD_MILLIS = 420f
        const val RESERVE_RELAX_MILLIS = 260f
        const val IDLE_SPEED_DECAY_MILLIS = 380f
    }
}

/**
 * Reveals thinking and answer text through one serialized queue, coordinated with the visual
 * generation lifecycle so scroll following and completion actions wait for true visual settling.
 */
@Composable
internal fun rememberSerializedStreamingText(
    targetText: String,
    targetThoughts: String,
    isStreaming: Boolean,
    contentIdentity: Any,
    onVisibleContentChanged: () -> Unit = {}
): SerializedStreamingText {
    var visibleText by remember(contentIdentity) {
        mutableStateOf(targetText)
    }
    var visibleThoughts by remember(contentIdentity) {
        mutableStateOf(targetThoughts)
    }
    var activeSide by remember(contentIdentity) {
        mutableStateOf(
            if (targetThoughts.isNotBlank()) {
                StreamingPresentationSide.THOUGHTS
            } else {
                StreamingPresentationSide.TEXT
            }
        )
    }
    val pacer = remember(contentIdentity) { StreamingTextPacer() }
    var hasStreamed by remember(contentIdentity) { mutableStateOf(isStreaming) }
    val shouldPace = isStreaming || (hasStreamed && (visibleText != targetText || visibleThoughts != targetThoughts))
    SideEffect {
        if (isStreaming) {
            hasStreamed = true
        } else if (!hasStreamed) {
            visibleText = targetText
            visibleThoughts = targetThoughts
        }
    }
    val latestIsStreaming by rememberUpdatedState(isStreaming)
    val latestTargetText by rememberUpdatedState(targetText)
    val latestTargetThoughts by rememberUpdatedState(targetThoughts)
    val latestOnVisibleContentChanged by rememberUpdatedState(onVisibleContentChanged)

    val visualLifecycle = LocalChatVisualLifecycle.current
    val lifecycleToken = remember(contentIdentity) { "pacer:$contentIdentity" }
    val isDraining = shouldPace && (visibleText != targetText || visibleThoughts != targetThoughts)

    SideEffect {
        visualLifecycle?.setPacerDraining(lifecycleToken, isDraining)
    }
    DisposableEffect(visualLifecycle, lifecycleToken) {
        onDispose {
            visualLifecycle?.setPacerDraining(lifecycleToken, false)
        }
    }

    LaunchedEffect(contentIdentity, shouldPace) {
        if (!shouldPace) return@LaunchedEffect
        var observedText: String? = null
        var observedThoughts: String? = null
        var previousFrameNanos: Long? = null

        while (isActive) {
            if (visibleText == latestTargetText && visibleThoughts == latestTargetThoughts) {
                previousFrameNanos = null
                snapshotFlow { visibleText != latestTargetText || visibleThoughts != latestTargetThoughts }.first { it }
            }
            val frameNanos = withFrameNanos { it }
            val frameMillis = previousFrameNanos?.let { (frameNanos - it) / 1_000_000f } ?: 16f
            previousFrameNanos = frameNanos
            val previousVisibleTextLength = visibleText.length
            val previousVisibleThoughtsLength = visibleThoughts.length
            val textTarget = latestTargetText
            val thoughtsTarget = latestTargetThoughts
            val streaming = latestIsStreaming

            val thoughtsChanged = thoughtsTarget !== observedThoughts
            val textChanged = textTarget !== observedText
            if (textChanged && (visibleText.length > textTarget.length || !textTarget.startsWith(visibleText))) {
                visibleText = textTarget.take(
                    safeTextEnd(textTarget, commonPrefixLength(visibleText, textTarget))
                )
            }
            if (
                thoughtsChanged &&
                (visibleThoughts.length > thoughtsTarget.length || !thoughtsTarget.startsWith(visibleThoughts))
            ) {
                visibleThoughts = thoughtsTarget.take(
                    safeTextEnd(thoughtsTarget, commonPrefixLength(visibleThoughts, thoughtsTarget))
                )
            }

            when {
                thoughtsChanged -> activeSide = StreamingPresentationSide.THOUGHTS
                textChanged && visibleThoughts.length >= thoughtsTarget.length -> {
                    activeSide = StreamingPresentationSide.TEXT
                }
            }
            observedText = textTarget
            observedThoughts = thoughtsTarget

            val thoughtBacklog = thoughtsTarget.length - visibleThoughts.length
            val textBacklog = textTarget.length - visibleText.length
            if (activeSide == StreamingPresentationSide.THOUGHTS && thoughtBacklog <= 0 && textBacklog > 0) {
                activeSide = StreamingPresentationSide.TEXT
            } else if (activeSide == StreamingPresentationSide.TEXT && textBacklog <= 0 && thoughtBacklog > 0) {
                activeSide = StreamingPresentationSide.THOUGHTS
            }
            val release = pacer.advance(
                frameMillis = frameMillis,
                targetTotal = thoughtsTarget.length + textTarget.length,
                backlog = thoughtBacklog + textBacklog,
                isStreaming = streaming
            )
            if (release > 0) {
                when (activeSide) {
                    StreamingPresentationSide.THOUGHTS -> visibleThoughts = thoughtsTarget.take(
                        safeTextEnd(thoughtsTarget, visibleThoughts.length + minOf(release, thoughtBacklog))
                    )
                    StreamingPresentationSide.TEXT -> visibleText = textTarget.take(
                        safeTextEnd(textTarget, visibleText.length + minOf(release, textBacklog))
                    )
                }
            }

            if (
                visibleText.length > previousVisibleTextLength ||
                visibleThoughts.length > previousVisibleThoughtsLength
            ) {
                latestOnVisibleContentChanged()
            }
        }
    }

    return SerializedStreamingText(
        text = if (shouldPace) visibleText else targetText,
        thoughts = if (shouldPace) visibleThoughts else targetThoughts,
        isTextAnimating = shouldPace && visibleText != targetText,
        isThoughtTextAnimating = shouldPace && visibleThoughts != targetThoughts
    )
}

internal fun nextStreamingTextEnd(
    text: String,
    currentIndex: Int
): Int {
    if (currentIndex >= text.length) return text.length

    val remaining = text.length - currentIndex
    val baseStep = when {
        remaining > 180 -> 12
        remaining > 72 -> 8
        remaining > 24 -> 5
        else -> 3
    }
    val hardEnd = safeTextEnd(text, (currentIndex + baseStep).coerceAtMost(text.length))
    val searchEnd = (currentIndex + baseStep + 4).coerceAtMost(text.length)
    val naturalEnd = (hardEnd..searchEnd).firstOrNull { index ->
        index > currentIndex && isStreamingBreakChar(text[index - 1])
    }
    return safeTextEnd(text, naturalEnd ?: hardEnd).coerceAtLeast((currentIndex + 1).coerceAtMost(text.length))
}

internal fun nextCompletedStreamingTextEnd(
    text: String,
    currentIndex: Int,
    completionStartIndex: Int,
    completionFrame: Int
): Int {
    if (currentIndex >= text.length) return text.length

    val stableEnd = nextStreamingTextEnd(text, currentIndex)
    if (completionFrame <= 1) return stableEnd
    if (completionFrame >= STREAMING_TEXT_COMPLETION_FRAME_COUNT) return text.length

    val safeStart = completionStartIndex.coerceIn(0, currentIndex)
    val progress = completionFrame.toDouble() / STREAMING_TEXT_COMPLETION_FRAME_COUNT
    val easedProgress = progress * progress
    val scheduledEnd = safeStart + kotlin.math.ceil((text.length - safeStart) * easedProgress).toInt()
    return safeTextEnd(
        text,
        maxOf(stableEnd, scheduledEnd).coerceAtMost(text.length)
    )
}

private fun commonPrefixLength(first: String, second: String): Int {
    val limit = minOf(first.length, second.length)
    var index = 0
    while (index < limit && first[index] == second[index]) {
        index++
    }
    return index
}

private fun safeTextEnd(text: String, end: Int): Int = snapToGraphemeBoundary(text, end)

private fun isStreamingBreakChar(char: Char): Boolean =
    char.isWhitespace() || char in ",.;:!?，。！？；、)]}）】》"
