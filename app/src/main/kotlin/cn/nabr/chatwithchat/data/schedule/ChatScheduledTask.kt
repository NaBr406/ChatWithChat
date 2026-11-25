package cn.nabr.chatwithchat.data.schedule

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import cn.nabr.chatwithchat.data.database.entity.ChatRoomV2

@Entity(
    tableName = "chat_scheduled_tasks",
    foreignKeys = [
        ForeignKey(
            entity = ChatRoomV2::class,
            parentColumns = ["chat_id"],
            childColumns = ["chatId"],
            onDelete = ForeignKey.SET_NULL
        )
    ],
    indices = [Index("chatId")]
)
data class ChatScheduledTask(
    @PrimaryKey val taskId: String,
    val chatId: Int?,
    val title: String,
    val prompt: String,
    val schedule: String,
    val zoneId: String,
    val enabled: Boolean,
    val nextRunAt: Long?,
    val lastRunAt: Long? = null,
    val lastStatus: String? = null
)
