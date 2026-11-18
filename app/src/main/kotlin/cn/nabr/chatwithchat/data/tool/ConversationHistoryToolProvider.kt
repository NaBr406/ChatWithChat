package cn.nabr.chatwithchat.data.tool

import cn.nabr.chatwithchat.data.database.dao.ChatRoomV2Dao
import cn.nabr.chatwithchat.data.database.dao.MessageV2Dao
import cn.nabr.chatwithchat.data.database.entity.effectiveContent
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

private val historyDiscoveryTags = setOf("历史对话", "之前聊", "聊天记录", "history", "conversation")

class SearchConversationsToolProvider(private val chats: ChatRoomV2Dao) : ToolProvider {
    override val definition = ToolDefinition.SearchConversations
    override val securityPolicy = ToolSecurityPolicy.ReadOnlyPrivate
    override val settingsMetadata = ToolSettingsMetadata(
        userVisible = false,
        userOverrideAllowed = false,
        category = ToolCategory.Utility,
        enablementGroup = ToolEnablementGroup.Memory
    )
    override val discoveryMetadata = ToolDiscoveryMetadata(
        intentTags = historyDiscoveryTags,
        requiredCompanionToolNames = setOf(ToolDefinition.ReadConversations.name),
        priority = 80,
        supersedesWebSearch = true
    )
    override fun progressLabel(call: ToolCall) = "正在搜索历史对话"

    override suspend fun execute(call: ToolCall, config: ToolLoopConfig): ToolResult {
        val args = call.argumentsObject().getOrElse { return call.errorResult("参数无效", "tool_arguments_invalid") }
        val query = (args["query"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
        val offset = (args["offset"] as? JsonPrimitive)?.intOrNull ?: 0
        val limit = (args["limit"] as? JsonPrimitive)?.intOrNull ?: 20
        val dates = runCatching {
            val start = (args["start_date"] as? JsonPrimitive)?.contentOrNull?.let(LocalDate::parse)
            val end = (args["end_date"] as? JsonPrimitive)?.contentOrNull?.let(LocalDate::parse)
            require(start == null || end == null || !start.isAfter(end))
            val zone = ZoneId.systemDefault()
            start?.atStartOfDay(zone)?.toEpochSecond() to end?.plusDays(1)?.atStartOfDay(zone)?.toEpochSecond()
        }.getOrElse { return call.errorResult("日期无效，请使用 YYYY-MM-DD", "tool_arguments_invalid") }
        if (query.length > 120 || offset < 0 || limit !in 1..50) {
            return call.errorResult("参数超出范围", "tool_arguments_invalid")
        }
        val found = chats.searchHistory(query, dates.first, dates.second, limit + 1, offset)
        val result = buildJsonObject {
            put("conversations", JsonArray(found.take(limit).map { chat ->
                buildJsonObject {
                    put("id", chat.id)
                    put("title", chat.title)
                    put("created_at", chat.createdAt)
                    put("updated_at", chat.updatedAt)
                }
            }))
            if (found.size > limit) put("next_offset", offset + limit)
            put("timestamp_unit", "unix_seconds")
        }
        return ToolResult(call.id, call.name, result.toString(), structuredContent = result)
    }
}

class ReadConversationsToolProvider(
    private val chats: ChatRoomV2Dao,
    private val messages: MessageV2Dao
) : ToolProvider {
    override val definition = ToolDefinition.ReadConversations
    override val securityPolicy = ToolSecurityPolicy.ReadOnlyPrivate
    override val settingsMetadata = ToolSettingsMetadata(
        userVisible = false,
        userOverrideAllowed = false,
        category = ToolCategory.Utility,
        enablementGroup = ToolEnablementGroup.Memory
    )
    override val discoveryMetadata = ToolDiscoveryMetadata(
        intentTags = historyDiscoveryTags,
        requiredCompanionToolNames = setOf(ToolDefinition.SearchConversations.name),
        priority = 80,
        supersedesWebSearch = true
    )
    override fun progressLabel(call: ToolCall) = "正在读取历史对话"

    override suspend fun execute(call: ToolCall, config: ToolLoopConfig): ToolResult {
        val args = call.argumentsObject().getOrElse { return call.errorResult("参数无效", "tool_arguments_invalid") }
        val rawIds = args["chat_ids"] as? JsonArray
            ?: return call.errorResult("需要对话 ID", "tool_arguments_invalid")
        val ids = rawIds.map { (it as? JsonPrimitive)?.intOrNull }
        val messageOffset = (args["message_offset"] as? JsonPrimitive)?.intOrNull ?: 0
        val charOffset = (args["char_offset"] as? JsonPrimitive)?.intOrNull ?: 0
        if (ids.isEmpty() || ids.size > 5 || ids.any { it == null || it <= 0 } || messageOffset < 0 || charOffset < 0) {
            return call.errorResult("参数超出范围", "tool_arguments_invalid")
        }
        val requestedIds = ids.filterNotNull().distinct()
        val byId = chats.getHistoryByIds(requestedIds).associateBy { it.id }
        val items = requestedIds.map { id ->
            val chat = byId[id]
            val page = if (chat != null) messages.getHistoryMessages(id, messageOffset) else emptyList()
            buildJsonObject {
                put("id", id)
                if (chat == null) {
                    put("error", "conversation_not_found")
                } else {
                    put("title", chat.title)
                    if (page.isEmpty()) {
                        put("end", true)
                    } else {
                        var remaining = 1800
                        var nextMessage = messageOffset
                        var nextChar = charOffset
                        val entries = mutableListOf<kotlinx.serialization.json.JsonObject>()
                        for (message in page.take(20)) {
                            val content = message.effectiveContent()
                            val start = nextChar.coerceAtMost(content.length)
                            val end = (start + remaining).coerceAtMost(content.length)
                            entries.add(buildJsonObject {
                                put("message_id", message.id)
                                put("role", if (message.platformType == null) "user" else "assistant")
                                put("created_at", message.createdAt)
                                put("content", content.substring(start, end))
                                put("attachment_count", message.attachments.size)
                            })
                            remaining -= end - start
                            if (end < content.length) {
                                nextChar = end
                                break
                            }
                            nextMessage++
                            nextChar = 0
                            if (remaining == 0) break
                        }
                        put("messages", JsonArray(entries))
                        if (nextMessage - messageOffset < page.size || nextChar != 0) {
                            put("next_message_offset", nextMessage)
                            put("next_char_offset", nextChar)
                        } else {
                            put("end", true)
                        }
                    }
                }
            }
        }
        val result = buildJsonObject { put("conversations", JsonArray(items)) }
        return ToolResult(call.id, call.name, result.toString(), structuredContent = result)
    }
}
