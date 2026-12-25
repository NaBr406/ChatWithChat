package cn.nabr.chatwithchat.data.schedule

import android.content.Context
import androidx.room.withTransaction
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.await
import androidx.work.workDataOf
import cn.nabr.chatwithchat.data.database.ChatDatabaseV2
import cn.nabr.chatwithchat.data.database.entity.MessageV2
import cn.nabr.chatwithchat.data.cloud.AccountSyncLocalRecorder
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ChatTaskStore @Inject constructor(
    private val db: ChatDatabaseV2,
    @param:ApplicationContext private val context: Context,
    private val accountSyncLocalRecorder: AccountSyncLocalRecorder? = null
) {
    private val dao get() = db.scheduledTaskDao()
    fun observe(chatId: Int?) = dao.observe(chatId)
    fun observeRuns(taskId: String) = db.scheduledTaskRunDao().observe(taskId)
    suspend fun list(chatId: Int) = dao.list(chatId)
    internal suspend fun get(id: String) = db.withTransaction { dao.get(id) }

    internal suspend fun isCloudDelegated(taskId: String): Boolean {
        val accountKey = accountSyncLocalRecorder?.activeAccountKey()?.takeIf { it.isNotBlank() } ?: return false
        return db.accountSyncDao().remoteById(accountKey, "scheduled_task", taskId) != null
    }

    suspend fun cancelLocalWork(taskId: String) {
        val task = db.withTransaction { dao.get(taskId) } ?: return
        cancelPending(task)
    }

    suspend fun restorePendingWork(): List<ChatScheduledTask> {
        // Room can be restored from a backup independently of the system's pending jobs.
        // If the process died after claim(), WorkManager may have lost the unique work record.
        // Reconcile that case here instead of leaving a permanent "执行中" row behind.
        val recovered = mutableListOf<ChatScheduledTask>()
        val workManager = WorkManager.getInstance(context)
        dao.pending().forEach { task ->
            val due = task.nextRunAt ?: return@forEach
            if (isCloudDelegated(task.taskId)) {
                cancelPending(task)
                return@forEach
            }
            val workActive = runCatching {
                workManager.getWorkInfosForUniqueWork(workName(task.taskId, due)).get()
                    .any { !it.state.isFinished }
            }.getOrDefault(true)
            if (task.lastRunAt == due && task.lastStatus == RUNNING && !workActive) {
                if (finish(task.taskId, due, STATUS_INTERRUPTED)) {
                    recovered += task
                }
            } else {
                enqueue(task)
            }
        }
        return recovered
    }

    suspend fun create(chatId: Int, id: String, title: String, prompt: String, schedule: String): ChatScheduledTask {
        val task = db.withTransaction {
            dao.get(id)?.let {
                require(it.chatId == chatId)
                return@withTransaction it
            }
            val zone = ZoneId.systemDefault()
            val due = futureRun(schedule, zone)
            val task = ChatScheduledTask(id, chatId, title.trim(), prompt.trim(), schedule.trim(), zone.id, true, due)
            validate(task)
            dao.insert(task)
            enqueue(task)
            task
        }
        accountSyncLocalRecorder?.recordScheduledTask(task)
        return task
    }

    suspend fun update(
        chatId: Int,
        id: String,
        title: String? = null,
        prompt: String? = null,
        schedule: String? = null,
        enabled: Boolean? = null
    ): ChatScheduledTask {
        val task = db.withTransaction {
            val old = requireNotNull(dao.get(id)?.takeIf { it.chatId == chatId }) { "当前会话中找不到任务" }
            val rule = schedule?.trim() ?: old.schedule
            val active = enabled ?: old.enabled
            val due = when {
                rule != old.schedule || active && !old.enabled -> futureRun(rule, ZoneId.of(old.zoneId)).takeIf { active }
                !active -> null
                else -> old.nextRunAt
            }
            val updated = old.copy(
                title = title?.trim() ?: old.title,
                prompt = prompt?.trim() ?: old.prompt,
                schedule = rule,
                enabled = active,
                nextRunAt = due
            )
            validate(updated)
            dao.update(updated)
            if (due != old.nextRunAt) {
                enqueue(updated)
                cancelPending(old)
            }
            updated
        }
        accountSyncLocalRecorder?.recordScheduledTask(task)
        return task
    }

    suspend fun delete(chatId: Int?, id: String) {
        val task = db.withTransaction {
            dao.get(id)?.takeIf { it.chatId == chatId } ?: return@withTransaction null
        }
        if (task == null) return
        db.withTransaction { dao.delete(chatId, id) }
        cancelPending(task)
        accountSyncLocalRecorder?.deleteScheduledTask(task)
    }

    /** Applies a server task without creating a new outbox operation. */
    suspend fun applyMaterializedRemote(task: ChatScheduledTask) {
        val previous = db.withTransaction {
            val old = dao.get(task.taskId)
            if (old == null) dao.insert(task) else dao.update(task)
            old
        }
        if (isCloudDelegated(task.taskId)) {
            previous?.let { cancelPending(it) }
            cancelPending(task)
        } else if (task.enabled && task.nextRunAt != null) {
            enqueue(task)
        } else {
            previous?.let { cancelPending(it) }
        }
    }

    /** Removes a server task without echoing the delete back to the server. */
    suspend fun removeMaterializedRemote(taskId: String) {
        val previous = db.withTransaction {
            val old = dao.get(taskId) ?: return@withTransaction null
            dao.delete(old.chatId, taskId)
            old
        }
        previous?.let { cancelPending(it) }
    }

    private suspend fun cancelPending(task: ChatScheduledTask) {
        val due = task.nextRunAt ?: return
        if (task.lastRunAt == due && task.lastStatus == RUNNING) return
        WorkManager.getInstance(context).cancelUniqueWork(workName(task.taskId, due)).await()
    }

    private fun workName(id: String, due: Long) = "chat-task/$id/$due"

    internal suspend fun claim(id: String, due: Long): ChatScheduledTask? = db.withTransaction {
        val task = dao.get(id) ?: return@withTransaction null
        if (task.chatId == null || !task.enabled || task.nextRunAt != due || task.lastRunAt == due) return@withTransaction null
        val startedAt = Instant.now().epochSecond
        db.scheduledTaskRunDao().insert(
            ChatScheduledTaskRun(
                runId = runId(id, due),
                taskId = id,
                scheduledAt = due,
                startedAt = startedAt,
                status = RUNNING
            )
        )
        task.copy(lastRunAt = due, lastStatus = RUNNING).also { dao.update(it) }
    }

    /**
     * Schedules an explicit user retry as a new durable occurrence.
     *
     * The failed occurrence remains in execution history. A new due second gives the retry its own
     * idempotency key, so a notification tap cannot overwrite the failure record or append the same
     * messages twice.
     */
    suspend fun retry(id: String): ChatScheduledTask? {
        val task = db.withTransaction {
            val current = dao.get(id) ?: return@withTransaction null
            if (current.chatId == null || !current.enabled || current.lastStatus == RUNNING) {
                return@withTransaction null
            }
            val now = Instant.now().epochSecond
            val due = maxOf(now, (current.lastRunAt ?: 0L) + 1)
            val updated = current.copy(
                nextRunAt = due,
                lastStatus = STATUS_RETRY_SCHEDULED
            )
            dao.update(updated)
            updated
        }
        task?.let { enqueue(it) }
        return task
    }

    /** Append the pair and advance this occurrence in one commit. A stale worker cannot post twice. */
    internal suspend fun finish(id: String, due: Long, status: String, messages: List<MessageV2> = emptyList()): Boolean {
        val updated = db.withTransaction {
            val task = dao.get(id) ?: return@withTransaction false
            if (task.chatId == null || task.lastRunAt != due || task.lastStatus != RUNNING) return@withTransaction false
            val finishedAt = Instant.now().epochSecond
            if (messages.isNotEmpty()) {
                db.messageDao().addMessages(*messages.toTypedArray())
                dao.touchChat(task.chatId, finishedAt)
            }
            val resultText = messages.lastOrNull()?.content?.take(MAX_RUN_RESULT_LENGTH)
            val error = status.takeUnless { it == STATUS_COMPLETED || it == STATUS_CANCELLED }
            val historyUpdated = db.scheduledTaskRunDao().updateOutcome(
                runId = runId(id, due),
                finishedAt = finishedAt,
                status = status,
                error = error,
                resultText = resultText
            )
            if (historyUpdated == 0) {
                db.scheduledTaskRunDao().insert(
                    ChatScheduledTaskRun(
                        runId = runId(id, due),
                        taskId = id,
                        scheduledAt = due,
                        startedAt = due,
                        finishedAt = finishedAt,
                        status = status,
                        error = error,
                        resultText = resultText
                    )
                )
            }
            val next = if (task.enabled && task.nextRunAt == due) {
                nextChatTaskRun(task.schedule, ZoneId.of(task.zoneId), maxOf(Instant.now().epochSecond, due), due)
            } else {
                task.nextRunAt
            }
            val nextTask = task.copy(lastStatus = status, nextRunAt = next, enabled = task.enabled && next != null)
            dao.update(nextTask)
            enqueue(nextTask)
            true
        }
        if (updated) {
            dao.get(id)?.let { task ->
                accountSyncLocalRecorder?.recordScheduledTask(task)
                task.chatId?.let { chatId -> accountSyncLocalRecorder?.recordMessages(chatId) }
            }
        }
        return updated
    }

    private fun runId(taskId: String, due: Long): String = "$taskId:$due"

    private fun validate(task: ChatScheduledTask) {
        require(task.title.length in 1..200) { "任务标题应为 1 至 200 个字符" }
        require(task.prompt.length in 1..8000) { "执行指令应为 1 至 8000 个字符" }
    }

    private fun futureRun(rule: String, zone: ZoneId): Long =
        requireNotNull(nextChatTaskRun(rule, zone, Instant.now().epochSecond)) { "请选择将来的执行时间" }

    // WorkManager has a separate database. Wait for its durable enqueue before committing our row.
    // Workers always re-read the occurrence in Room, including after a rollback, pause or deletion.
    private suspend fun enqueue(task: ChatScheduledTask) {
        if (isCloudDelegated(task.taskId)) {
            cancelPending(task)
            return
        }
        val due = task.nextRunAt ?: return
        val request = OneTimeWorkRequestBuilder<ChatTaskWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setInitialDelay((due - Instant.now().epochSecond).coerceAtLeast(0), TimeUnit.SECONDS)
            .setInputData(workDataOf("task" to task.taskId, "due" to due))
            .build()
        WorkManager.getInstance(context)
            .enqueueUniqueWork(workName(task.taskId, due), ExistingWorkPolicy.KEEP, request).await()
    }

    companion object {
        internal const val RUNNING = "执行中"
        internal const val STATUS_COMPLETED = "已完成"
        internal const val STATUS_CANCELLED = "已停止"
        internal const val STATUS_INTERRUPTED = "上次执行中断"
        internal const val STATUS_RETRY_SCHEDULED = "等待重试"
        private const val MAX_RUN_RESULT_LENGTH = 2000
    }
}
