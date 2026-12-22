package cn.nabr.chatwithchat.presentation.ui.setting

import cn.nabr.chatwithchat.data.cloud.CloudScheduledTask
import cn.nabr.chatwithchat.data.cloud.CloudScheduledTaskExecution
import java.time.ZoneId
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudScheduledTaskStatusTest {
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
}
