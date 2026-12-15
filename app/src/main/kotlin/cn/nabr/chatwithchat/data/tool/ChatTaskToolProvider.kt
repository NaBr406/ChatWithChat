package cn.nabr.chatwithchat.data.tool

import cn.nabr.chatwithchat.data.schedule.ChatScheduledTask
import cn.nabr.chatwithchat.data.schedule.ChatTaskStore
import java.util.UUID
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

internal val chatTaskIntentTags = setOf("定时", "每天", "每周", "每隔", "提醒", "任务", "早报", "scheduled", "schedule", "daily", "weekly", "remind")

internal enum class ChatTaskAction(val toolName: String, val guidance: String) {
    CREATE("create_scheduled_task", "在当前会话创建 AI 定时任务。根据用户要求和相关上下文撰写可独立执行的完整 prompt，保留范围、来源和输出要求，解开“那个、照旧”等指代。关键信息不明确时询问用户。"),
    LIST("list_scheduled_tasks", "读取当前会话的定时任务和完整执行指令。可按 taskId 查询，或用 offset 翻页。"),
    UPDATE("update_scheduled_task", "修改当前会话已有的定时任务。先读取其 taskId 和现有 prompt，只传要改的字段。改 prompt 时提供保留其余要求的完整新指令。")
}

internal class ChatTaskToolProvider(
    private val action: ChatTaskAction,
    private val store: ChatTaskStore
) : ToolProvider {
    override val definition = ToolDefinition(
        action.toolName,
        action.guidance,
        ToolDefinition.Parameters(
            properties = buildMap {
                if (action != ChatTaskAction.CREATE) put("taskId", ToolDefinition.Parameter("string", "当前会话内的任务 ID"))
                if (action == ChatTaskAction.LIST) {
                    put("offset", ToolDefinition.Parameter("integer", "从零开始的分页偏移", minimum = 0.0))
                } else {
                    put("title", ToolDefinition.Parameter("string", "简短的任务名称", minLength = 1, maxLength = 200))
                    put("prompt", ToolDefinition.Parameter("string", "到期交给模型的完整执行指令", minLength = 1, maxLength = 8000))
                    put("schedule", ToolDefinition.Parameter("string", "创建时的设备时区。格式示例：once 2027-05-01T09:00、daily 08:00、weekly MONDAY 08:00、interval 60（分钟）。"))
                    if (action == ChatTaskAction.UPDATE) put("enabled", ToolDefinition.Parameter("boolean", "启用或暂停"))
                }
            },
            required = when (action) {
                ChatTaskAction.CREATE -> listOf("title", "prompt", "schedule")
                ChatTaskAction.UPDATE -> listOf("taskId")
                ChatTaskAction.LIST -> emptyList()
            }
        )
    )
    override val settingsMetadata = ToolSettingsMetadata(
        category = ToolCategory.Utility,
        defaultEnabled = true,
        isSensitive = false,
        allowDefaultReadOnlyPrivate = true,
        presentationKey = action.toolName
    )
    override val securityPolicy = if (action == ChatTaskAction.LIST) {
        ToolSecurityPolicy.ReadOnlyPrivate
    } else {
        ToolSecurityPolicy(ToolEffect.LOCAL_WRITE, ToolApprovalPolicy.REQUIRE_EACH_CALL)
    }
    override val discoveryMetadata = ToolDiscoveryMetadata(
        intentTags = chatTaskIntentTags,
        priority = 35
    )

    override fun approvalArgumentSummary(call: ToolCall): String {
        val args = call.argumentsObject().getOrThrow()
        val fields = listOf("title", "taskId", "schedule", "enabled", "prompt")
            .mapNotNull { key -> args[key]?.jsonPrimitive?.content }
        return (if (action == ChatTaskAction.CREATE) "创建定时任务 " else "修改定时任务 ") + fields.joinToString(" · ")
    }

    override suspend fun execute(call: ToolCall, config: ToolLoopConfig): ToolResult =
        call.errorResult("需要已保存的会话", "chat_required")

    override suspend fun execute(call: ToolCall, config: ToolLoopConfig, executionContext: ToolExecutionContext): ToolResult {
        val chatId = executionContext.chatId
        if (chatId <= 0) return execute(call, config)
        val args = call.argumentsObject().getOrThrow()
        fun field(key: String) = args[key]?.jsonPrimitive?.content
        val result = when (action) {
            ChatTaskAction.CREATE -> {
                val id = UUID.nameUUIDFromBytes("$chatId/${executionContext.turnKey}/${call.id}/${executionContext.operationHash}".toByteArray()).toString()
                store.create(chatId, id, field("title").orEmpty(), field("prompt").orEmpty(), field("schedule").orEmpty()).json()
            }
            ChatTaskAction.UPDATE -> {
                require(args.keys.any { it != "taskId" }) { "请选择要修改的字段" }
                store.update(
                    chatId,
                    field("taskId").orEmpty(),
                    field("title"),
                    field("prompt"),
                    field("schedule"),
                    args["enabled"]?.jsonPrimitive?.boolean
                ).json()
            }
            ChatTaskAction.LIST -> {
                val id = field("taskId")
                val tasks = store.list(chatId).filter { id == null || it.taskId == id }
                val offset = args["offset"]?.jsonPrimitive?.int ?: 0
                val page = tasks.drop(offset).take(2)
                buildJsonObject {
                    put("tasks", JsonArray(page.map { it.json() }))
                    if (page.size < tasks.size - offset) put("nextOffset", offset + page.size)
                }
            }
        }
        return ToolResult(call.id, call.name, result.toString())
    }

    private fun ChatScheduledTask.json() = buildJsonObject {
        put("taskId", taskId)
        put("title", title)
        put("prompt", prompt)
        put("schedule", schedule)
        put("timeZone", zoneId)
        put("enabled", enabled)
        nextRunAt?.let { put("nextRunAt", it) }
    }
}
