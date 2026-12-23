package cn.nabr.chatwithchat.presentation.ui.chat

import cn.nabr.chatwithchat.data.cloud.CloudChatEvent
import cn.nabr.chatwithchat.data.cloud.CloudChatRun
import kotlin.math.abs
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatScrollControllerTest {
    @Test
    fun spring_isMonotonicNeverOvershootsAndConsistentAcrossRefreshRates() {
        fun simulate(fps: Int, initialGap: Float): Pair<Float, Int> {
            val spring = CriticallyDampedScrollSpring()
            var gap = initialGap
            val frameMs = 1_000f / fps
            var steps = 0
            while (gap > 0.5f && steps < fps * 3) {
                val delta = spring.step(gap, frameMs)
                assertTrue("delta must be non-negative: $delta", delta >= 0f)
                assertTrue("delta must never overshoot gap: $delta > $gap", delta <= gap + 0.001f)
                gap -= delta
                steps++
            }
            return gap to steps
        }

        val (gap60, steps60) = simulate(60, 400f)
        val (gap90, steps90) = simulate(90, 400f)
        val (gap120, steps120) = simulate(120, 400f)

        assertTrue(gap60 <= 0.5f)
        assertTrue(gap90 <= 0.5f)
        assertTrue(gap120 <= 0.5f)

        // Settling wall-clock duration should be virtually identical across 60Hz, 90Hz, and 120Hz
        val ms60 = steps60 * (1000f / 60f)
        val ms90 = steps90 * (1000f / 90f)
        val ms120 = steps120 * (1000f / 120f)
        assertTrue("60Hz=$ms60 vs 120Hz=$ms120", abs(ms60 - ms120) < 35f)
        assertTrue("90Hz=$ms90 vs 120Hz=$ms120", abs(ms90 - ms120) < 35f)
    }

    @Test
    fun spring_handlesLargeTableOrBurstGapWithoutStalling() {
        val spring = CriticallyDampedScrollSpring()
        var gap = 1_200f
        repeat(24) { // 400ms at 60Hz
            val delta = spring.step(gap, 16.67f)
            assertTrue(delta >= 0f && delta <= gap + 0.001f)
            gap -= delta
        }
        assertTrue("large gap should nearly settle within 400ms, remaining=$gap", gap < 15f)
    }

    @Test
    fun visualLifecycle_remainsActiveUntilNetworkPacerAndRevealAllComplete() {
        val lifecycle = ChatVisualLifecycle()
        assertFalse(lifecycle.isVisuallyActive)

        lifecycle.updateNetworkStreaming(true)
        lifecycle.setPacerDraining("p1", true)
        lifecycle.setRevealAnimating("r1", true)
        assertTrue(lifecycle.isVisuallyActive)

        // Network finishes first -> still visually active while pacer & reveal drain
        lifecycle.updateNetworkStreaming(false)
        assertTrue(lifecycle.isVisuallyActive)

        // Pacer finishes -> still visually active while reveal fades final characters
        lifecycle.setPacerDraining("p1", false)
        assertTrue(lifecycle.isVisuallyActive)

        // Reveal finishes -> now truly visually settled
        lifecycle.setRevealAnimating("r1", false)
        assertFalse(lifecycle.isVisuallyActive)
    }

    @Test
    fun cloudRunPublishThrottler_emitsFirstDeltaImmediatelyCoalescesBurstsAndFlushesTerminal() {
        var now = 100L
        val published = mutableListOf<CloudChatRun>()
        val throttler = CloudRunPublishThrottler(
            publish = { published += it },
            intervalMs = 40L,
            clockMs = { now }
        )
        val base = CloudChatRun(
            id = "run-1",
            clientTurnId = "turn-1",
            status = "running",
            input = "hi",
            text = "",
            lastSeq = 0
        )

        // First delta publishes immediately
        throttler.onEvent(
            CloudChatEvent("run-1", 1, "delta", buildJsonObject { put("text", "A") }),
            base.copy(text = "A", lastSeq = 1)
        )
        assertEquals(1, published.size)

        // Rapid deltas within 40ms are coalesced
        now = 110L
        throttler.onEvent(
            CloudChatEvent("run-1", 2, "delta", buildJsonObject { put("text", "B") }),
            base.copy(text = "AB", lastSeq = 2)
        )
        now = 125L
        throttler.onEvent(
            CloudChatEvent("run-1", 3, "delta", buildJsonObject { put("text", "C") }),
            base.copy(text = "ABC", lastSeq = 3)
        )
        assertEquals(1, published.size)

        // After 40ms window, next delta publishes accumulated state
        now = 145L
        throttler.onEvent(
            CloudChatEvent("run-1", 4, "delta", buildJsonObject { put("text", "D") }),
            base.copy(text = "ABCD", lastSeq = 4)
        )
        assertEquals(2, published.size)
        assertEquals("ABCD", published.last().text)

        // Non-delta event (e.g. status completed) publishes immediately
        now = 150L
        throttler.onEvent(
            CloudChatEvent("run-1", 5, "status", buildJsonObject { put("status", "succeeded") }),
            base.copy(text = "ABCD", status = "succeeded", lastSeq = 5)
        )
        assertEquals(3, published.size)
        assertEquals("succeeded", published.last().status)
    }
}
