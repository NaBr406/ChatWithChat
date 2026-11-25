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
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ChatTaskStore @Inject constructor(
    private val db: ChatDatabaseV2,
    @param:ApplicationContext private val context: Context
) {
    private val dao get() = db.scheduledTaskDao()
    fun observe(chatId: Int?) = dao.observe(chatId)
    suspend fun list(chatId: Int) = dao.list(chatId)
    internal suspend fun get(id: String) = db.withTransaction { dao.get(id) }

    suspend fun restorePendingWork() {
        // Room can be restored from a backup independently of the system's pending jobs.
        dao.pending().forEach { enqueue(it) }
    }

    suspend fun create(chatId: Int, id: String, title: String, prompt: String, schedule: String): ChatScheduledTask =
        db.withTransaction {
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

    suspend fun update(
        chatId: Int,
        id: String,
        title: String? = null,
        prompt: String? = null,
        schedule: String? = null,
        enabled: Boolean? = null
    ): ChatScheduledTask = db.withTransaction {
        val old = requireNotNull(dao.get(id)?.takeIf { it.chatId == chatId }) { "当前会话中找不到任务" }
        val rule = schedule?.trim() ?: old.schedule
        val active = enabled ?: old.enabled
        val due = when {
            rule != old.schedule || active && !old.enabled -> futureRun(rule, ZoneId.of(old.zoneId)).takeIf { active }
            !active -> null
            else -> old.nextRunAt
        }
        val task = old.copy(
            title = title?.trim() ?: old.title,
            prompt = prompt?.trim() ?: old.prompt,
            schedule = rule,
            enabled = active,
            nextRunAt = due
        )
        validate(task)
        dao.update(task)
        if (due != old.nextRunAt) {
            enqueue(task)
            cancelPending(old)
        }
        task
    }

    suspend fun delete(chatId: Int?, id: String) = db.withTransaction {
        val task = dao.get(id)?.takeIf { it.chatId == chatId } ?: return@withTransaction
        dao.delete(chatId, id)
        cancelPending(task)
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
        task.copy(lastRunAt = due, lastStatus = RUNNING).also { dao.update(it) }
    }

    /** Append the pair and advance this occurrence in one commit. A stale worker cannot post twice. */
    internal suspend fun finish(id: String, due: Long, status: String, messages: List<MessageV2> = emptyList()): Boolean =
        db.withTransaction {
            val task = dao.get(id) ?: return@withTransaction false
            if (task.chatId == null || task.lastRunAt != due || task.lastStatus != RUNNING) return@withTransaction false
            if (messages.isNotEmpty()) {
                db.messageDao().addMessages(*messages.toTypedArray())
                dao.touchChat(task.chatId, Instant.now().epochSecond)
            }
            val next = if (task.enabled && task.nextRunAt == due) {
                nextChatTaskRun(task.schedule, ZoneId.of(task.zoneId), maxOf(Instant.now().epochSecond, due), due)
            } else {
                task.nextRunAt
            }
            val updated = task.copy(lastStatus = status, nextRunAt = next, enabled = task.enabled && next != null)
            dao.update(updated)
            enqueue(updated)
            true
        }

    private fun validate(task: ChatScheduledTask) {
        require(task.title.length in 1..200) { "任务标题应为 1 至 200 个字符" }
        require(task.prompt.length in 1..8000) { "执行指令应为 1 至 8000 个字符" }
    }

    private fun futureRun(rule: String, zone: ZoneId): Long =
        requireNotNull(nextChatTaskRun(rule, zone, Instant.now().epochSecond)) { "请选择将来的执行时间" }

    // WorkManager has a separate database. Wait for its durable enqueue before committing our row.
    // Workers always re-read the occurrence in Room, including after a rollback, pause or deletion.
    private suspend fun enqueue(task: ChatScheduledTask) {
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
    }
}
