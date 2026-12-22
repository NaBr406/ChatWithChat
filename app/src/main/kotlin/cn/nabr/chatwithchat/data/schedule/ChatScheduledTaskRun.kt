package cn.nabr.chatwithchat.data.schedule

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "chat_scheduled_task_runs",
    foreignKeys = [
        ForeignKey(
            entity = ChatScheduledTask::class,
            parentColumns = ["taskId"],
            childColumns = ["taskId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("taskId"), Index(value = ["taskId", "startedAt"])]
)
data class ChatScheduledTaskRun(
    @PrimaryKey val runId: String,
    val taskId: String,
    val scheduledAt: Long,
    val startedAt: Long,
    val finishedAt: Long? = null,
    val status: String,
    val error: String? = null,
    val resultText: String? = null
)
