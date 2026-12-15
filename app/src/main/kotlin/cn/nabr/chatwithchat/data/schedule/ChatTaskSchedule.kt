package cn.nabr.chatwithchat.data.schedule

import java.time.DayOfWeek
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/** Persist a wall-clock rule and its zone separately, so travel does not move an existing task. */
internal fun nextChatTaskRun(schedule: String, zone: ZoneId, now: Long, anchor: Long = now): Long? =
    ScheduleCalculator.nextRunAt(parseChatTaskSchedule(schedule, zone, anchor), now, zone)

internal fun parseChatTaskSchedule(schedule: String, zone: ZoneId, anchor: Long = 0): ScheduleSpec {
    val parts = schedule.trim().split(Regex("\\s+"))
    return when (parts.first()) {
        "once" -> {
            require(parts.size == 2)
            ScheduleSpec.OneShotAt(LocalDateTime.parse(parts[1]).atZone(zone).toEpochSecond())
        }
        "daily", "weekly" -> {
            val weekly = parts.first() == "weekly"
            require(parts.size == if (weekly) 3 else 2)
            val time = LocalTime.parse(parts.last())
            require(time.second == 0 && time.nano == 0)
            if (weekly) {
                ScheduleSpec.WeeklyLocalTime(DayOfWeek.valueOf(parts[1].uppercase()), time.hour, time.minute)
            } else {
                ScheduleSpec.DailyLocalTime(time.hour, time.minute)
            }
        }
        "interval" -> {
            require(parts.size == 2)
            val minutes = parts[1].toLong()
            require(minutes in 1..525600)
            ScheduleSpec.Interval(anchor, minutes * 60)
        }
        else -> throw IllegalArgumentException("未知时间规则")
    }
}
