package cn.nabr.chatwithchat.presentation.ui.setting

import cn.nabr.chatwithchat.data.cloud.CloudScheduledTask
import cn.nabr.chatwithchat.data.cloud.CloudScheduledTaskExecution
import cn.nabr.chatwithchat.data.cloud.NormalizedCloudSchedule
import cn.nabr.chatwithchat.data.cloud.normalizeCloudScheduleInput
import cn.nabr.chatwithchat.data.schedule.ChatScheduledTask
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudScheduledTaskStatusTest {
    @Test
    fun addActionRoutesToCloudWhenConnectedAndLocalWhenDisconnected() {
        assertEquals(
            ScheduledTaskAddAction.OPEN_LOCAL_CHAT,
            resolveScheduledTaskAddAction(cloudConnected = false, hasCloudThreads = false)
        )
        assertEquals(
            ScheduledTaskAddAction.OPEN_LOCAL_CHAT,
            resolveScheduledTaskAddAction(cloudConnected = false, hasCloudThreads = true)
        )
        assertEquals(
            ScheduledTaskAddAction.OPEN_CLOUD_CREATE,
            resolveScheduledTaskAddAction(cloudConnected = true, hasCloudThreads = true)
        )
        assertEquals(
            ScheduledTaskAddAction.REQUIRE_CLOUD_THREAD,
            resolveScheduledTaskAddAction(cloudConnected = true, hasCloudThreads = false)
        )
    }

    @Test
    fun mcpAndSkillAddActionsRouteToCloudOnlyWhenCloudCapabilitiesAreActive() {
        assertTrue(shouldAddMcpToCloud(hasHostedMcp = true))
        assertFalse(shouldAddMcpToCloud(hasHostedMcp = false))
        assertTrue(shouldImportSkillToCloud(cloudConnected = true, accountSkillsAvailable = true))
        assertFalse(shouldImportSkillToCloud(cloudConnected = true, accountSkillsAvailable = false))
        assertFalse(shouldImportSkillToCloud(cloudConnected = false, accountSkillsAvailable = true))
        assertFalse(shouldImportSkillToCloud(cloudConnected = false, accountSkillsAvailable = false))
    }

    @Test
    fun taskCreationWaitsForCapabilityLoadAndAllowsRetryAfterSuccess() {
        assertFalse(cloudScheduledTaskCreateAllowed("run", "thread", CloudTaskCapabilityLoadState.LOADING))
        assertFalse(cloudScheduledTaskCreateAllowed("run", "thread", CloudTaskCapabilityLoadState.FAILED))
        assertFalse(cloudScheduledTaskCreateAllowed("run", null, CloudTaskCapabilityLoadState.LOADED))
        assertFalse(cloudScheduledTaskCreateAllowed("  ", "thread", CloudTaskCapabilityLoadState.LOADED))
        assertTrue(cloudScheduledTaskCreateAllowed("run", "thread", CloudTaskCapabilityLoadState.LOADED))
    }

    @Test
    fun statusShowsScheduleAndNextAndLastRunTimes() {
        val task = CloudScheduledTask(
            id = "task-1", owner = "account", threadId = "thread", prompt = "summarize",
            schedule = "@every 1d", timezone = "UTC", enabled = true,
            nextRunAt = "2026-12-22T08:00:00Z", lastRunAt = "2026-12-21T08:00:00Z",
            revision = 1, status = "idle"
        )
        val times = cloudScheduledTaskTimes(task, ZoneId.of("UTC"))
        assertTrue(task.schedule == "@every 1d")
        assertTrue(times.next == "2026-12-22 08:00")
        assertTrue(times.last == "2026-12-21 08:00")
        assertTrue(cloudScheduledTaskState(task) == CloudScheduledTaskState.ENABLED)
    }

    @Test
    fun failureStatusIsVisible() {
        val task = CloudScheduledTask(
            id = "task-2", owner = "account", threadId = "thread", prompt = "run",
            schedule = "0 9 * * *", timezone = "UTC", enabled = false,
            revision = 2, status = "failed"
        )
        assertTrue(cloudScheduledTaskState(task) == CloudScheduledTaskState.FAILED)
    }

    @Test
    fun executionHistorySummaryKeepsRunTimesIdentityAndFailureOrResult() {
        val failed = CloudScheduledTaskExecution(
            id = "execution-1", owner = "account", taskId = "task-1", runId = "run-1",
            status = "failed", scheduledAt = "2026-12-21T08:00:00Z",
            startedAt = "2026-12-21T08:00:02Z", finishedAt = "2026-12-21T08:00:05Z",
            error = "provider unavailable", resultText = "ignored"
        )
        val failedText = cloudScheduledTaskExecutionSummary(failed, ZoneId.of("UTC"))
        assertTrue(failedText.contains("failed"))
        assertTrue(failedText.contains("2026-12-21 08:00"))
        assertTrue(failedText.contains("开始 2026-12-21 08:00"))
        assertTrue(failedText.contains("结束 2026-12-21 08:00"))
        assertTrue(failedText.contains("Run run-1"))
        assertTrue(failedText.contains("provider unavailable"))
        assertTrue(!failedText.contains("ignored"))

        val succeeded = failed.copy(status = "succeeded", error = null, resultText = "answer")
        assertTrue(cloudScheduledTaskExecutionSummary(succeeded, ZoneId.of("UTC")).contains("answer"))
    }

    @Test
    fun cloudTaskFilterMapsEnabledPausedAndCompletedConsistently() {
        val base = CloudScheduledTask(
            id = "task-1", owner = "account", threadId = "thread", prompt = "diary",
            schedule = "daily 22:00", timezone = "Asia/Shanghai", enabled = true,
            nextRunAt = "2026-12-23T14:00:00Z", lastRunAt = "2026-12-22T14:00:00Z",
            revision = 1, status = "idle"
        )
        assertEquals(TaskFilter.Enabled, cloudScheduledTaskFilter(base))
        assertEquals(TaskFilter.Enabled, cloudScheduledTaskFilter(base.copy(status = "succeeded")))
        assertEquals(TaskFilter.Enabled, cloudScheduledTaskFilter(base.copy(status = "failed")))
        assertEquals(TaskFilter.Paused, cloudScheduledTaskFilter(base.copy(enabled = false, status = "paused")))
        assertEquals(TaskFilter.Paused, cloudScheduledTaskFilter(base.copy(enabled = false, nextRunAt = null, status = "failed")))
        assertEquals(
            TaskFilter.Completed,
            cloudScheduledTaskFilter(base.copy(enabled = false, nextRunAt = null, status = "completed"))
        )
        assertEquals(
            TaskFilter.Completed,
            cloudScheduledTaskFilter(base.copy(enabled = false, nextRunAt = null, status = "succeeded"))
        )
    }

    @Test
    fun nonDuplicateLocalTasksExcludeSyncedCloudCopiesWhenConnected() {
        val localSynced = ChatScheduledTask(
            taskId = "shared-id", chatId = 1, title = "Write diary", prompt = "Full prompt",
            schedule = "daily 22:00", zoneId = "Asia/Shanghai", enabled = true, nextRunAt = 100L
        )
        val localOnly = localSynced.copy(taskId = "local-only-id", title = "Local task")
        val cloudTask = CloudScheduledTask(
            id = "shared-id", owner = "account", threadId = "thread", prompt = "Full prompt",
            schedule = "daily 22:00", timezone = "Asia/Shanghai", enabled = true,
            revision = 1, status = "idle"
        )

        val connectedResult = filterNonDuplicateLocalTasks(listOf(localSynced, localOnly), listOf(cloudTask), cloudConnected = true)
        assertEquals(listOf(localOnly), connectedResult)

        val disconnectedResult = filterNonDuplicateLocalTasks(listOf(localSynced, localOnly), listOf(cloudTask), cloudConnected = false)
        assertEquals(listOf(localSynced, localOnly), disconnectedResult)

        assertEquals("Write diary", cloudScheduledTaskDisplayTitle(cloudTask, localSynced))
        assertEquals("Full prompt", cloudScheduledTaskDisplayTitle(cloudTask, null))
    }

    @Test
    fun cloudScheduleCadenceParsesLocalAndServerExpressions() {
        assertEquals(CloudScheduleCadence.Daily, parseCloudScheduleCadence("daily 22:00", "Asia/Shanghai"))
        assertEquals(CloudScheduleCadence.Weekly(DayOfWeek.MONDAY), parseCloudScheduleCadence("weekly MONDAY 08:00", "UTC"))
        assertEquals(CloudScheduleCadence.IntervalMinutes(45), parseCloudScheduleCadence("interval 45", "UTC"))
        assertEquals(CloudScheduleCadence.Once, parseCloudScheduleCadence("@once", "UTC"))
        assertEquals(CloudScheduleCadence.Daily, parseCloudScheduleCadence("@every 1d", "UTC"))
        assertEquals(CloudScheduleCadence.Daily, parseCloudScheduleCadence("@every 24h", "UTC"))
        assertEquals(CloudScheduleCadence.IntervalMinutes(120), parseCloudScheduleCadence("@every 2h", "UTC"))
        assertEquals(CloudScheduleCadence.IntervalMinutes(30), parseCloudScheduleCadence("@every 30m", "UTC"))
        assertEquals(CloudScheduleCadence.Raw("0 9 * * *"), parseCloudScheduleCadence("0 9 * * *", "UTC"))
    }

    @Test
    fun normalizeCloudScheduleInputConvertsLocalShorthandsToCanonicalServerExpressions() {
        val now = Instant.parse("2026-12-21T00:00:00Z")
        assertEquals(NormalizedCloudSchedule("0 9 * * *"), normalizeCloudScheduleInput("daily 09:00", "Asia/Shanghai", now))
        assertEquals(NormalizedCloudSchedule("30 8 * * 1"), normalizeCloudScheduleInput("weekly MONDAY 08:30", "UTC", now))
        assertEquals(NormalizedCloudSchedule("5 7 * * 0"), normalizeCloudScheduleInput("weekly SUNDAY 07:05", "UTC", now))
        assertEquals(NormalizedCloudSchedule("@every 60m"), normalizeCloudScheduleInput("interval 60", "UTC", now))
        assertEquals(
            NormalizedCloudSchedule("@once", "2027-05-01T01:00:00Z"),
            normalizeCloudScheduleInput("once 2027-05-01T09:00", "Asia/Shanghai", now)
        )
        assertEquals(NormalizedCloudSchedule("0 9 * * *"), normalizeCloudScheduleInput("0 9 * * *", "UTC", now))
        assertEquals(NormalizedCloudSchedule("@every 2h"), normalizeCloudScheduleInput("@every 2h", "UTC", now))
        assertEquals(NormalizedCloudSchedule("@once"), normalizeCloudScheduleInput("@once", "UTC", now))

        assertTrue(runCatching { normalizeCloudScheduleInput("once 2026-12-20T09:00", "UTC", now) }.isFailure)
        assertTrue(runCatching { normalizeCloudScheduleInput("daily 25:00", "UTC", now) }.isFailure)
        assertTrue(runCatching { normalizeCloudScheduleInput("interval 0", "UTC", now) }.isFailure)
        assertTrue(runCatching { normalizeCloudScheduleInput("not a schedule", "UTC", now) }.isFailure)
    }
}
