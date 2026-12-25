package cn.nabr.chatwithchat.data.temporal

import cn.nabr.chatwithchat.data.context.ContextCompactionPrompt
import cn.nabr.chatwithchat.data.context.ContextTokenCounter
import cn.nabr.chatwithchat.data.context.ConversationContextSummarizer
import cn.nabr.chatwithchat.data.context.ConversationTurn
import cn.nabr.chatwithchat.data.database.entity.AssistantRevision
import cn.nabr.chatwithchat.data.database.entity.MessageV2
import cn.nabr.chatwithchat.data.database.entity.PlatformV2
import cn.nabr.chatwithchat.data.model.ClientType
import cn.nabr.chatwithchat.data.prompt.CoreSystemPrompt
import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TemporalAwarenessTest {
    private val shanghai = ZoneId.of("Asia/Shanghai")

    private fun epoch(iso: String): Long = Instant.parse(iso).epochSecond

    private fun turn(
        id: Int,
        userText: String,
        assistantText: String?,
        userIso: String?,
        assistantIso: String? = userIso,
        isCurrent: Boolean = false,
        revisions: List<AssistantRevision> = emptyList(),
        activeRevisionIndex: Int = -1
    ): ConversationTurn {
        val user = MessageV2(
            id = id,
            chatId = 1,
            content = userText,
            platformType = null,
            createdAt = userIso?.let(::epoch) ?: 0L
        )
        val assistant = assistantText?.let {
            MessageV2(
                id = id + 1000,
                chatId = 1,
                content = it,
                platformType = "openai",
                createdAt = assistantIso?.let(::epoch) ?: 0L,
                revisions = revisions,
                activeRevisionIndex = activeRevisionIndex
            )
        }
        return ConversationTurn(userMessage = user, assistantMessage = assistant, isCurrentTurn = isCurrent)
    }

    @Test
    fun scene1_sleepBeforeAndAfter_producesAccurateElapsedAndPeriodDifferences() {
        val hist = turn(1, "我先睡了，明天还要早八。", "晚安，早点休息。", "2026-12-25T15:00:00Z", "2026-12-25T15:00:30Z")
        val cur = turn(2, "早", null, "2026-12-25T15:03:30Z", isCurrent = true)

        val plus3m = TemporalAwareness.buildTemporalPlan(
            selectedTurns = listOf(hist, cur),
            now = Instant.parse("2026-12-25T15:03:30Z"),
            zoneId = shanghai
        )
        assertTrue(plus3m.currentTurnContextBlock.contains("2026-12-25 星期五 23:03 (深夜, Asia/Shanghai, +08:00)"))
        assertTrue(plus3m.currentTurnContextBlock.contains("距上轮: 3分钟 (连续交流)"))
        assertFalse(plus3m.snapshot!!.resumed)

        val plus2h = TemporalAwareness.buildTemporalPlan(
            selectedTurns = listOf(hist, cur),
            now = Instant.parse("2026-12-25T17:00:30Z"),
            zoneId = shanghai
        )
        assertTrue(plus2h.currentTurnContextBlock.contains("2026-12-26 星期六 01:00 (凌晨"))
        assertTrue(plus2h.currentTurnContextBlock.contains("上次交流: 2026-12-25 星期五 23:00 (昨晚)"))
        assertTrue(plus2h.currentTurnContextBlock.contains("已间隔: 2小时 (跨1个自然日)"))
        assertTrue(plus2h.snapshot!!.resumed)

        val plus8h = TemporalAwareness.buildTemporalPlan(
            selectedTurns = listOf(hist, cur),
            now = Instant.parse("2026-12-25T23:00:30Z"),
            zoneId = shanghai
        )
        assertTrue(plus8h.currentTurnContextBlock.contains("2026-12-26 星期六 07:00 (清晨"))
        assertTrue(plus8h.currentTurnContextBlock.contains("已间隔: 8小时 (跨1个自然日)"))

        val plus3d = TemporalAwareness.buildTemporalPlan(
            selectedTurns = listOf(hist, cur),
            now = Instant.parse("2026-12-28T00:30:30Z"),
            zoneId = shanghai
        )
        assertTrue(plus3d.currentTurnContextBlock.contains("2026-12-28 星期一 08:30 (上午"))
        assertTrue(plus3d.currentTurnContextBlock.contains("已间隔: 2天9小时 (跨3个自然日)"))
    }

    @Test
    fun scene2_examAndPromptCache_historicalAnchorIsImmutableAcrossTurns() {
        val hist = turn(1, "明天考数电，一点没学。", "先过重点题型。", "2026-12-25T14:00:00Z", "2026-12-25T14:01:00Z")
        val cur = turn(2, "我回来了", null, "2026-12-26T08:00:00Z", isCurrent = true)

        val planMorning = TemporalAwareness.buildTemporalPlan(
            selectedTurns = listOf(hist, cur),
            now = Instant.parse("2026-12-25T23:30:00Z"),
            zoneId = shanghai
        )
        val planAfternoon = TemporalAwareness.buildTemporalPlan(
            selectedTurns = listOf(hist, cur),
            now = Instant.parse("2026-12-26T08:00:00Z"),
            zoneId = shanghai
        )
        val planWeekLater = TemporalAwareness.buildTemporalPlan(
            selectedTurns = listOf(hist, cur),
            now = Instant.parse("2027-01-01T08:00:00Z"),
            zoneId = shanghai
        )

        // Prompt Cache invariant: historical anchor MUST be byte-identical regardless of `now`.
        assertEquals("[2026-12-25 星期五 22:00]", planMorning.historicalUserAnchors[0])
        assertEquals(planMorning.historicalUserAnchors, planAfternoon.historicalUserAnchors)
        assertEquals(planMorning.historicalUserAnchors, planWeekLater.historicalUserAnchors)
        assertTrue(planMorning.currentTurnContextBlock.contains("2026-12-26 星期六 07:30 (清晨"))
        assertTrue(planAfternoon.currentTurnContextBlock.contains("2026-12-26 星期六 16:00 (下午"))
        assertTrue(planWeekLater.currentTurnContextBlock.contains("跨7个自然日"))
    }

    @Test
    fun scene3_temporaryState_5mContinuousVs40m1d1moResumed() {
        val hist = turn(1, "我去吃饭了。", "去吧，慢慢吃。", "2026-12-25T04:00:00Z", "2026-12-25T04:00:20Z")
        val cur = turn(2, "我回来了", null, "2026-12-25T04:05:20Z", isCurrent = true)

        val p5m = TemporalAwareness.buildTemporalPlan(listOf(hist, cur), now = Instant.parse("2026-12-25T04:05:20Z"), zoneId = shanghai)
        assertFalse(p5m.snapshot!!.resumed)

        val p40m = TemporalAwareness.buildTemporalPlan(listOf(hist, cur), now = Instant.parse("2026-12-25T04:40:20Z"), zoneId = shanghai)
        assertTrue(p40m.snapshot!!.resumed)
        assertTrue(p40m.currentTurnContextBlock.contains("已间隔: 40分钟"))

        val p1d = TemporalAwareness.buildTemporalPlan(listOf(hist, cur), now = Instant.parse("2026-12-26T04:00:20Z"), zoneId = shanghai)
        assertTrue(p1d.currentTurnContextBlock.contains("已间隔: 1天 (跨1个自然日)"))

        val p1mo = TemporalAwareness.buildTemporalPlan(listOf(hist, cur), now = Instant.parse("2027-01-25T04:00:20Z"), zoneId = shanghai)
        assertTrue(p1mo.currentTurnContextBlock.contains("已间隔: 1个月1天"))
    }

    @Test
    fun scene6_crossMidnightContinuousChat_doesNotTriggerFalseResumption() {
        val t1 = turn(1, "还在写代码", "加油。", "2026-12-25T15:59:00Z", "2026-12-25T15:59:10Z")
        val t2 = turn(2, "刚跑完测试", null, "2026-12-25T16:01:00Z", isCurrent = true)

        val plan = TemporalAwareness.buildTemporalPlan(
            selectedTurns = listOf(t1, t2),
            now = Instant.parse("2026-12-25T16:01:00Z"),
            zoneId = shanghai
        )
        val snapshot = plan.snapshot!!
        assertFalse(snapshot.resumed)
        assertTrue(snapshot.midnightContinuous)
        assertEquals(1L, snapshot.calendarDaysPassed)
        assertTrue(plan.currentTurnContextBlock.contains("跨午夜连续交流，日期已进入次日，用户并未长时间离开"))
        assertFalse(plan.currentTurnContextBlock.contains("间隔后重新开始交流"))

        // Sparse anchor on subsequent turn across midnight vs continuous same-day turn.
        val t2Done = turn(2, "刚跑完测试", "太好了。", "2026-12-25T16:01:00Z", "2026-12-25T16:01:10Z")
        val t3 = turn(3, "再看下一个", "好的。", "2026-12-25T16:05:00Z", "2026-12-25T16:05:10Z")
        val cur = turn(4, "继续", null, "2026-12-25T16:06:00Z", isCurrent = true)
        val multi = TemporalAwareness.buildTemporalPlan(
            selectedTurns = listOf(t1, t2Done, t3, cur),
            now = Instant.parse("2026-12-25T16:06:00Z"),
            zoneId = shanghai
        )
        assertEquals("[2026-12-25 星期五 23:59]", multi.historicalUserAnchors[0])
        assertEquals("[2026-12-26 星期六 00:01 · 跨午夜连续对话]", multi.historicalUserAnchors[1])
        assertNull(multi.historicalUserAnchors[2])
    }

    @Test
    fun scene7_boundaries_scheduledExclusionRevisionsClockSkewMissingTimestampsDstAndCompaction() {
        // 1. Scheduled task turn excluded from resetting user lastExchangeAt.
        val userTurn = turn(10, "我先睡了", "晚安。", "2026-12-25T15:00:00Z", "2026-12-25T15:00:20Z")
        val scheduledTurn = turn(11, "每日早报", "今日晴。", "2026-12-25T23:00:00Z", "2026-12-25T23:00:15Z")
        val cur = turn(12, "早", null, "2026-12-26T00:00:20Z", isCurrent = true)
        val schedPlan = TemporalAwareness.buildTemporalPlan(
            selectedTurns = listOf(userTurn, scheduledTurn, cur),
            now = Instant.parse("2026-12-26T00:00:20Z"),
            zoneId = shanghai,
            scheduledMessageIds = setOf(11)
        )
        assertEquals("[2026-12-26 星期六 07:00 · 定时任务自动执行]", schedPlan.historicalUserAnchors[1])
        assertTrue(schedPlan.currentTurnContextBlock.contains("上次交流: 2026-12-25 星期五 23:00 (昨晚)"))
        assertTrue(schedPlan.currentTurnContextBlock.contains("已间隔: 9小时 (跨1个自然日)"))
        assertTrue(schedPlan.currentTurnContextBlock.contains("期间定时任务自动执行了 1 次，不计入用户上次交流时间"))

        // 2. Historical revision selection uses selected revision's createdAt.
        val revTurn = turn(
            id = 20,
            userText = "聊聊计划",
            assistantText = "最新编辑版本",
            userIso = "2026-12-25T12:00:00Z",
            assistantIso = "2026-12-26T10:00:00Z",
            revisions = listOf(
                AssistantRevision(content = "原始回复", createdAt = epoch("2026-12-25T12:01:00Z"))
            ),
            activeRevisionIndex = 0
        )
        assertEquals(epoch("2026-12-25T12:01:00Z"), TemporalAwareness.effectiveAssistantTimestampSeconds(revTurn.assistantMessage))

        // 3. Missing/zero timestamps degrade naturally without fabricating `now`.
        val undated = turn(30, "旧消息", "旧回复", userIso = null, assistantIso = null)
        val undatedPlan = TemporalAwareness.buildTemporalPlan(
            selectedTurns = listOf(undated, cur),
            now = Instant.parse("2026-12-26T00:00:20Z"),
            zoneId = shanghai
        )
        assertTrue(undatedPlan.historicalUserAnchors.isEmpty())
        assertFalse(undatedPlan.currentTurnContextBlock.contains("上次交流"))

        // 4. Clock jump backwards > 60s degrades cleanly.
        val skewedPlan = TemporalAwareness.buildTemporalPlan(
            selectedTurns = listOf(turn(40, "hi", "hello", "2026-12-26T04:00:00Z"), cur),
            now = Instant.parse("2026-12-26T03:50:00Z"),
            zoneId = shanghai
        )
        assertTrue(skewedPlan.snapshot!!.clockSkewed)
        assertTrue(skewedPlan.currentTurnContextBlock.contains("系统时钟可能发生回拨"))

        // 5. DST spring-forward in America/New_York (01:30 EST -> 03:30 EDT = 1 hour elapsed, same day).
        val ny = ZoneId.of("America/New_York")
        val dstTurn = turn(50, "before dst", "ok", "2026-03-08T06:30:00Z", "2026-03-08T06:30:00Z")
        val dstPlan = TemporalAwareness.buildTemporalPlan(
            selectedTurns = listOf(dstTurn, cur),
            now = Instant.parse("2026-03-08T07:30:00Z"),
            zoneId = ny
        )
        val dstSnapshot = dstPlan.snapshot!!
        assertEquals(3600L, dstSnapshot.elapsedSeconds)
        assertEquals(0L, dstSnapshot.calendarDaysPassed)

        // 6. Compaction prompt & deterministic summarizer retain absolute date anchors.
        val counter = ContextTokenCounter.forPlatform(
            PlatformV2(
                uid = "test-openai",
                name = "Test",
                compatibleType = ClientType.OPENAI,
                apiUrl = "https://api.openai.com/v1",
                model = "gpt-4o"
            )
        )
        val compactionPayload = ContextCompactionPrompt.buildUserPayload(null, listOf(userTurn), 2000, counter, shanghai)
        assertTrue(compactionPayload.contains("[轮次 1] (时间: 2026-12-25 星期五 23:00)"))
        assertTrue(ContextCompactionPrompt.SYSTEM_PROMPT.contains("关键时间锚点"))
        val summary = ConversationContextSummarizer.build(listOf(userTurn), 2000, 10, counter, shanghai)
        assertNotNull(summary)
        assertTrue(summary!!.contains("用户[2026-12-25 23:00]"))

        // 7. Static core prompts contain temporal rules and no dynamic wall-clock timestamps.
        assertTrue(CoreSystemPrompt.TEXT.contains("<temporal_context>"))
        assertTrue(CoreSystemPrompt.TEXT.contains("跨午夜的短间隔交流"))
        assertTrue(CoreSystemPrompt.CLOUD_TEXT.contains("<temporal_context>"))
        assertFalse(CoreSystemPrompt.TEXT.contains("当前本地日期："))
        assertFalse(CoreSystemPrompt.CLOUD_TEXT.contains("当前本地日期："))
    }
}
