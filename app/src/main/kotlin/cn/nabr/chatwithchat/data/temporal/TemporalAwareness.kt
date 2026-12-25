package cn.nabr.chatwithchat.data.temporal

import cn.nabr.chatwithchat.data.context.ConversationTurn
import cn.nabr.chatwithchat.data.database.entity.MessageV2
import cn.nabr.chatwithchat.data.database.entity.hasHistoricalRevisionSelected
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

internal object TemporalPolicy {
    // Minimum gap between adjacent historical turns before emitting a sparse break marker.
    const val GAP_MARKER_SECONDS: Long = 30L * 60L

    // Minimum gap before the current turn is treated as resuming a conversation (even across midnight).
    const val RESUME_GAP_SECONDS: Long = 30L * 60L

    // Minimum unbroken session span before reporting continuous conversation duration.
    const val CONTINUOUS_SESSION_NOTICE_SECONDS: Long = 30L * 60L

    // Small negative clock drift tolerance clamped to 0; larger negative skew degrades gracefully.
    const val CLOCK_SKEW_TOLERANCE_SECONDS: Long = 60L

    // Guard against epoch-0 / uninitialized / bogus timestamps (2020-01-01T00:00:00Z).
    const val MIN_VALID_EPOCH_SECONDS: Long = 1_577_836_800L

    // Maximum future drift beyond now for a historical timestamp to be considered trustworthy.
    const val MAX_FUTURE_SKEW_SECONDS: Long = 5L * 60L
}

internal data class TemporalSnapshot(
    val now: Instant,
    val zoneId: ZoneId,
    val lastExchangeAtSeconds: Long?,
    val elapsedSeconds: Long?,
    val calendarDaysPassed: Long?,
    val resumed: Boolean,
    val midnightContinuous: Boolean,
    val continuousDurationSeconds: Long?,
    val scheduledRunsSinceLastExchange: Int,
    val clockSkewed: Boolean
)

internal data class TemporalConversationPlan(
    val historicalUserAnchors: Map<Int, String> = emptyMap(),
    val currentTurnContextBlock: String = "",
    val snapshot: TemporalSnapshot? = null
) {
    fun prefixForUserTurn(turnIndex: Int, isCurrentTurn: Boolean): String? =
        if (isCurrentTurn) {
            currentTurnContextBlock.takeIf { it.isNotBlank() }
        } else {
            historicalUserAnchors[turnIndex]
        }

    fun estimatedAdditionalChars(): Int {
        var total = if (currentTurnContextBlock.isNotBlank()) currentTurnContextBlock.length + 2 else 0
        historicalUserAnchors.values.forEach { anchor ->
            total += anchor.length + 1
        }
        return total
    }
}

internal object TemporalAwareness {
    private val dateFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.ROOT)
    private val timeFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)
    private val offsetFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("XXX", Locale.ROOT)

    fun isValidEpochSeconds(epochSeconds: Long?, upperBoundSeconds: Long? = null): Boolean {
        if (epochSeconds == null || epochSeconds < TemporalPolicy.MIN_VALID_EPOCH_SECONDS) return false
        if (upperBoundSeconds != null && epochSeconds > upperBoundSeconds + TemporalPolicy.MAX_FUTURE_SKEW_SECONDS) {
            return false
        }
        return true
    }

    fun effectiveAssistantTimestampSeconds(assistant: MessageV2?): Long? {
        if (assistant == null) return null
        val selected = if (assistant.hasHistoricalRevisionSelected()) {
            assistant.revisions.getOrNull(assistant.activeRevisionIndex)?.createdAt
        } else {
            assistant.createdAt
        }
        return selected?.takeIf { isValidEpochSeconds(it) }
    }

    fun formatTurnTimestamp(epochSeconds: Long?, zoneId: ZoneId): String? {
        if (!isValidEpochSeconds(epochSeconds)) return null
        val zdt = Instant.ofEpochSecond(epochSeconds!!).atZone(zoneId)
        return "${zdt.format(dateFormatter)} ${weekdayZh(zdt.dayOfWeek)} ${zdt.format(timeFormatter)}"
    }

    fun formatCompactDateTime(epochSeconds: Long?, zoneId: ZoneId): String? {
        if (!isValidEpochSeconds(epochSeconds)) return null
        val zdt = Instant.ofEpochSecond(epochSeconds!!).atZone(zoneId)
        return "${zdt.format(dateFormatter)} ${zdt.format(timeFormatter)}"
    }

    fun weekdayZh(dayOfWeek: DayOfWeek): String = when (dayOfWeek) {
        DayOfWeek.MONDAY -> "星期一"
        DayOfWeek.TUESDAY -> "星期二"
        DayOfWeek.WEDNESDAY -> "星期三"
        DayOfWeek.THURSDAY -> "星期四"
        DayOfWeek.FRIDAY -> "星期五"
        DayOfWeek.SATURDAY -> "星期六"
        DayOfWeek.SUNDAY -> "星期日"
    }

    fun periodOfDayZh(hour: Int): String = when {
        hour < 5 -> "凌晨"
        hour < 8 -> "清晨"
        hour < 11 -> "上午"
        hour < 13 -> "中午"
        hour < 18 -> "下午"
        hour < 20 -> "傍晚"
        hour < 23 -> "晚上"
        else -> "深夜"
    }

    fun relativeDayPeriodZh(prev: ZonedDateTime, daysPassed: Long): String {
        val period = periodOfDayZh(prev.hour)
        return when {
            daysPassed == 0L -> "今天$period"
            daysPassed == 1L -> if (prev.hour >= 19) "昨晚" else "昨天$period"
            daysPassed == 2L -> "前天$period"
            daysPassed < 7L -> "${daysPassed}天前$period"
            else -> "${prev.format(dateFormatter)} $period"
        }
    }

    fun formatElapsedZh(elapsedSeconds: Long): String {
        val totalMinutes = elapsedSeconds.coerceAtLeast(0L) / 60L
        if (totalMinutes < 1L) return "不到1分钟"
        if (totalMinutes < 60L) return "${totalMinutes}分钟"
        val totalHours = totalMinutes / 60L
        val remMinutes = totalMinutes % 60L
        if (totalHours < 24L) {
            return if (remMinutes > 0L) "${totalHours}小时${remMinutes}分钟" else "${totalHours}小时"
        }
        val totalDays = totalHours / 24L
        val remHours = totalHours % 24L
        if (totalDays < 30L) {
            return if (remHours > 0L) "${totalDays}天${remHours}小时" else "${totalDays}天"
        }
        val months = totalDays / 30L
        val remDays = totalDays % 30L
        if (months < 12L) {
            return if (remDays > 0L) "${months}个月${remDays}天" else "${months}个月"
        }
        val years = totalDays / 365L
        val remMonths = (totalDays % 365L) / 30L
        return if (remMonths > 0L) "${years}年${remMonths}个月" else "${years}年"
    }

    /**
     * Builds sparse, cache-stable historical anchors for [selectedTurns] (depending ONLY on
     * historical timestamps and [zoneId], never on [now]) plus the dynamic `<temporal_context>`
     * block for the current turn (computed against [allHistoryTurns] so folding/trimming never
     * corrupts the elapsed time since the last user exchange).
     */
    fun buildTemporalPlan(
        selectedTurns: List<ConversationTurn>,
        allHistoryTurns: List<ConversationTurn> = selectedTurns,
        now: Instant,
        zoneId: ZoneId,
        scheduledMessageIds: Set<Int> = emptySet(),
        isScheduledExecution: Boolean = false
    ): TemporalConversationPlan {
        val anchors = buildHistoricalAnchors(
            selectedTurns = selectedTurns,
            zoneId = zoneId,
            scheduledMessageIds = scheduledMessageIds
        )
        val snapshot = analyzeTemporalState(
            historyTurns = allHistoryTurns.filterNot { it.isCurrentTurn },
            now = now,
            zoneId = zoneId,
            scheduledMessageIds = scheduledMessageIds,
            isScheduledExecution = isScheduledExecution
        )
        val contextBlock = formatTemporalContextBlock(snapshot, isScheduledExecution)
        return TemporalConversationPlan(
            historicalUserAnchors = anchors,
            currentTurnContextBlock = contextBlock,
            snapshot = snapshot
        )
    }

    /**
     * Sparse immutable anchors for historical user turns. Pure function of historical timestamps
     * and [zoneId] only — never uses `now`, preserving Prompt Cache across subsequent turns.
     */
    private fun buildHistoricalAnchors(
        selectedTurns: List<ConversationTurn>,
        zoneId: ZoneId,
        scheduledMessageIds: Set<Int>
    ): Map<Int, String> {
        val anchors = linkedMapOf<Int, String>()
        var prevTurnEndSeconds: Long? = null
        var seenFirstDatedUser = false

        selectedTurns.forEachIndexed { index, turn ->
            if (turn.isCurrentTurn) return@forEachIndexed
            val userSec = turn.userMessage.createdAt
            if (!isValidEpochSeconds(userSec)) return@forEachIndexed
            val isScheduled = turn.userMessage.id > 0 && turn.userMessage.id in scheduledMessageIds
            val anchor = formatHistoryAnchor(
                userSeconds = userSec,
                prevTurnEndSeconds = prevTurnEndSeconds,
                zoneId = zoneId,
                isFirstDated = !seenFirstDatedUser,
                isScheduled = isScheduled
            )
            if (!isScheduled) seenFirstDatedUser = true
            if (anchor != null) {
                anchors[index] = anchor
            }
            if (!isScheduled) {
                val assistantSec = effectiveAssistantTimestampSeconds(turn.assistantMessage)
                prevTurnEndSeconds = if (assistantSec != null && assistantSec >= userSec) assistantSec else userSec
            }
        }
        return anchors
    }

    private fun formatHistoryAnchor(
        userSeconds: Long,
        prevTurnEndSeconds: Long?,
        zoneId: ZoneId,
        isFirstDated: Boolean,
        isScheduled: Boolean
    ): String? {
        val cur = Instant.ofEpochSecond(userSeconds).atZone(zoneId)
        val dateStr = cur.format(dateFormatter)
        val weekday = weekdayZh(cur.dayOfWeek)
        val timeStr = cur.format(timeFormatter)
        if (isScheduled) {
            return "[$dateStr $weekday $timeStr · 定时任务自动执行]"
        }
        if (isFirstDated || prevTurnEndSeconds == null) {
            return "[$dateStr $weekday $timeStr]"
        }
        val prev = Instant.ofEpochSecond(prevTurnEndSeconds).atZone(zoneId)
        val rawDelta = userSeconds - prevTurnEndSeconds
        val elapsedSec = if (rawDelta < 0L && rawDelta >= -TemporalPolicy.CLOCK_SKEW_TOLERANCE_SECONDS) 0L else rawDelta
        val daysPassed = ChronoUnit.DAYS.between(prev.toLocalDate(), cur.toLocalDate())
        if (elapsedSec < 0L) {
            return "[$dateStr $weekday $timeStr]"
        }
        if (elapsedSec < TemporalPolicy.GAP_MARKER_SECONDS) {
            return if (daysPassed >= 1L) {
                "[$dateStr $weekday $timeStr · 跨午夜连续对话]"
            } else {
                null
            }
        }
        val elapsedText = formatElapsedZh(elapsedSec)
        return if (daysPassed >= 1L) {
            "[$dateStr $weekday $timeStr · 间隔 $elapsedText，跨${daysPassed}天]"
        } else {
            "[$dateStr $timeStr · 间隔 $elapsedText]"
        }
    }

    private fun analyzeTemporalState(
        historyTurns: List<ConversationTurn>,
        now: Instant,
        zoneId: ZoneId,
        scheduledMessageIds: Set<Int>,
        isScheduledExecution: Boolean
    ): TemporalSnapshot {
        val nowSeconds = now.epochSecond
        data class TurnTiming(val startSec: Long, val endSec: Long)

        val userTurns = mutableListOf<TurnTiming>()
        val scheduledTimestamps = mutableListOf<Long>()

        for (turn in historyTurns) {
            val startSec = turn.userMessage.createdAt
            if (!isValidEpochSeconds(startSec)) continue
            val assistantSec = effectiveAssistantTimestampSeconds(turn.assistantMessage)
            val endSec = if (assistantSec != null && assistantSec >= startSec) assistantSec else startSec
            val isScheduled = turn.userMessage.id > 0 && turn.userMessage.id in scheduledMessageIds
            if (isScheduled) {
                scheduledTimestamps += endSec
            } else {
                userTurns += TurnTiming(startSec = startSec, endSec = endSec)
            }
        }

        if (userTurns.isEmpty()) {
            return TemporalSnapshot(
                now = now,
                zoneId = zoneId,
                lastExchangeAtSeconds = null,
                elapsedSeconds = null,
                calendarDaysPassed = null,
                resumed = false,
                midnightContinuous = false,
                continuousDurationSeconds = null,
                scheduledRunsSinceLastExchange = scheduledTimestamps.size,
                clockSkewed = false
            )
        }

        val last = userTurns.last()
        val lastExchangeAt = last.endSec
        val scheduledSinceLast = scheduledTimestamps.count { ts ->
            ts > lastExchangeAt && ts <= nowSeconds + TemporalPolicy.CLOCK_SKEW_TOLERANCE_SECONDS
        }
        val rawDelta = nowSeconds - lastExchangeAt
        if (rawDelta < -TemporalPolicy.CLOCK_SKEW_TOLERANCE_SECONDS) {
            return TemporalSnapshot(
                now = now,
                zoneId = zoneId,
                lastExchangeAtSeconds = lastExchangeAt,
                elapsedSeconds = null,
                calendarDaysPassed = null,
                resumed = false,
                midnightContinuous = false,
                continuousDurationSeconds = null,
                scheduledRunsSinceLastExchange = scheduledSinceLast,
                clockSkewed = true
            )
        }

        val elapsedSec = rawDelta.coerceAtLeast(0L)
        val nowDate: LocalDate = now.atZone(zoneId).toLocalDate()
        val lastDate: LocalDate = Instant.ofEpochSecond(lastExchangeAt).atZone(zoneId).toLocalDate()
        val calendarDaysPassed = ChronoUnit.DAYS.between(lastDate, nowDate).coerceAtLeast(0L)
        val resumed = !isScheduledExecution && elapsedSec >= TemporalPolicy.RESUME_GAP_SECONDS
        val midnightContinuous = !isScheduledExecution && !resumed && calendarDaysPassed >= 1L

        var continuousDuration: Long? = null
        if (!resumed && !isScheduledExecution) {
            var sessionStart = last.startSec
            for (i in userTurns.lastIndex - 1 downTo 0) {
                val prev = userTurns[i]
                val next = userTurns[i + 1]
                val gap = next.startSec - prev.endSec
                if (gap >= TemporalPolicy.RESUME_GAP_SECONDS || gap < -TemporalPolicy.CLOCK_SKEW_TOLERANCE_SECONDS) {
                    break
                }
                sessionStart = prev.startSec
            }
            val span = nowSeconds - sessionStart
            if (span >= TemporalPolicy.CONTINUOUS_SESSION_NOTICE_SECONDS) {
                continuousDuration = span
            }
        }

        return TemporalSnapshot(
            now = now,
            zoneId = zoneId,
            lastExchangeAtSeconds = lastExchangeAt,
            elapsedSeconds = elapsedSec,
            calendarDaysPassed = calendarDaysPassed,
            resumed = resumed,
            midnightContinuous = midnightContinuous,
            continuousDurationSeconds = continuousDuration,
            scheduledRunsSinceLastExchange = scheduledSinceLast,
            clockSkewed = false
        )
    }

    private fun formatTemporalContextBlock(snapshot: TemporalSnapshot, isScheduledExecution: Boolean): String {
        val nowZdt = snapshot.now.atZone(snapshot.zoneId)
        val nowPeriod = periodOfDayZh(nowZdt.hour)
        val offset = nowZdt.format(offsetFormatter)
        val nowLine = "当前时间: ${nowZdt.format(dateFormatter)} ${weekdayZh(nowZdt.dayOfWeek)} " +
            "${nowZdt.format(timeFormatter)} ($nowPeriod, ${snapshot.zoneId.id}, $offset)"

        val lines = mutableListOf<String>()
        when {
            isScheduledExecution -> {
                lines += "$nowLine | 来源: 后台定时任务"
            }
            snapshot.clockSkewed -> {
                lines += "$nowLine | 备注: 时间差不可靠（系统时钟可能发生回拨）"
            }
            snapshot.lastExchangeAtSeconds == null ||
                snapshot.elapsedSeconds == null ||
                snapshot.calendarDaysPassed == null -> {
                lines += nowLine
            }
            snapshot.midnightContinuous -> {
                val durationSuffix = snapshot.continuousDurationSeconds?.let {
                    " | 已连续交流: ${formatElapsedZh(it)}"
                }.orEmpty()
                lines += "$nowLine | 距上轮: ${formatElapsedZh(snapshot.elapsedSeconds)} " +
                    "(跨午夜连续交流，日期已进入次日，用户并未长时间离开)$durationSuffix"
            }
            !snapshot.resumed -> {
                val durationSuffix = snapshot.continuousDurationSeconds?.let {
                    " | 已连续交流: ${formatElapsedZh(it)}"
                }.orEmpty()
                lines += "$nowLine | 距上轮: ${formatElapsedZh(snapshot.elapsedSeconds)} (连续交流)$durationSuffix"
            }
            else -> {
                val lastZdt = Instant.ofEpochSecond(snapshot.lastExchangeAtSeconds).atZone(snapshot.zoneId)
                val prevPeriod = relativeDayPeriodZh(lastZdt, snapshot.calendarDaysPassed)
                val daySuffix = if (snapshot.calendarDaysPassed >= 1L) {
                    " (跨${snapshot.calendarDaysPassed}个自然日)"
                } else {
                    ""
                }
                lines += nowLine
                lines += "上次交流: ${lastZdt.format(dateFormatter)} ${weekdayZh(lastZdt.dayOfWeek)} " +
                    "${lastZdt.format(timeFormatter)} ($prevPeriod) | " +
                    "已间隔: ${formatElapsedZh(snapshot.elapsedSeconds)}$daySuffix | 状态: 间隔后重新开始交流"
            }
        }

        if (!isScheduledExecution && snapshot.scheduledRunsSinceLastExchange > 0) {
            lines += "后台记录: 期间定时任务自动执行了 ${snapshot.scheduledRunsSinceLastExchange} 次，不计入用户上次交流时间。"
        }

        return "<temporal_context>\n${lines.joinToString("\n")}\n</temporal_context>"
    }

    fun prependTemporalPrefix(baseText: String, prefix: String?, isCurrentTurn: Boolean): String {
        if (prefix.isNullOrBlank()) return baseText
        if (baseText.isBlank()) return prefix
        val separator = if (isCurrentTurn) "\n\n" else "\n"
        return "$prefix$separator$baseText"
    }
}
