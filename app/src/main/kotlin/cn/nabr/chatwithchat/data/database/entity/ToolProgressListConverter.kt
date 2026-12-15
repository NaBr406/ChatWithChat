package cn.nabr.chatwithchat.data.database.entity

import androidx.room.TypeConverter
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

class ToolProgressListConverter {
    private val json = Json { ignoreUnknownKeys = true }

    @TypeConverter
    fun fromString(value: String): List<ToolProgressState> = try {
        json.decodeFromString(value)
    } catch (_: SerializationException) {
        emptyList()
    }

    @TypeConverter
    fun fromList(value: List<ToolProgressState>): String = json.encodeToString(value)
}
