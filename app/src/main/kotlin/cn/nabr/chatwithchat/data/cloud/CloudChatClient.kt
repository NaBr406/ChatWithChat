package cn.nabr.chatwithchat.data.cloud

import cn.nabr.chatwithchat.data.tool.ToolSource
import java.io.IOException
import java.net.Proxy
import java.security.MessageDigest
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Base64
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.contentOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.Dispatcher
import okhttp3.ConnectionPool
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.BufferedSource

@Serializable
internal data class CloudChatSourceRef(val threadId: String, val runId: String, val role: String, val revision: Int)

@Serializable
internal data class CloudChatSourceQuote(val source: CloudChatSourceRef, val text: String)

@Serializable
internal data class CloudMemorySelection(val grantId: String, val sourceThreadId: String)

@Serializable
internal data class CloudMemoryQuestionAnswer(val grantId: String, val answer: String, val source: CloudChatSourceRef?)

internal const val MAX_SOURCE_QUESTION = 512
internal fun validSourceQuestion(question: String): Boolean =
    question.isNotBlank() && question.length <= MAX_SOURCE_QUESTION &&
        0.toChar() !in question && Charsets.UTF_8.newEncoder().canEncode(question)

@Serializable private data class SourceList(val sources: List<CloudChatSourceRef>)
@Serializable private data class SourcePick(val expectedRevision: Int, val sourceThreadId: String, val sourceRevision: Int, val sourceRunId: String, val role: String)
@Serializable private data class SelectionRead(val selection: CloudMemorySelection?)
@Serializable private data class SelectionPick(val expectedRevision: Int, val sourceThreadId: String, val sourceRevision: Int)
@Serializable private data class GrantReply(val grantId: String)
@Serializable private data class GrantRevoke(val grantId: String)
@Serializable private data class GrantRevoked(val revoked: Boolean)
@Serializable private data class GrantQuestion(val expectedRevision: Int, val grantId: String, val question: String)
@Serializable private data class DeleteThread(val expectedRevision: Int)
@Serializable private data class DeleteReply(val deleted: Boolean)

@Serializable
internal data class CloudChatThread(
    val id: String,
    val title: String,
    val revision: Int,
    val archived: Boolean = false,
    val memoryEnabled: Boolean? = null,
    val temporary: Boolean = false,
    val updatedAt: Long? = null
)

@Serializable
internal data class CloudScheduledSkillBinding(val id: String, val digest: String, val index: Int, val enabled: Boolean)

@Serializable
internal data class CloudScheduledTask(
    val id: String,
    val owner: String,
    val threadId: String,
    val prompt: String,
    val schedule: String,
    val timezone: String,
    val enabled: Boolean,
    val nextRunAt: String? = null,
    val lastRunAt: String? = null,
    val endAt: String? = null,
    val revision: Int,
    val status: String,
    val modelConfigId: String? = null,
    val mcpTools: List<String> = emptyList(),
    val skillBindings: List<CloudScheduledSkillBinding> = emptyList(),
    val lastExecutionId: String? = null,
    val lastRunId: String? = null,
    val lastRunStatus: String? = null,
    val lastRunError: String? = null
)

@Serializable
internal data class CloudScheduledTaskExecution(
    val id: String,
    val owner: String,
    val taskId: String,
    val runId: String? = null,
    val status: String,
    val scheduledAt: String,
    val startedAt: String? = null,
    val finishedAt: String? = null,
    val error: String? = null,
    val resultText: String = "",
    val runStatus: String? = null,
    val runLastSeq: Int? = null
)

@Serializable
private data class CloudScheduledTaskExecutionList(val executions: List<CloudScheduledTaskExecution>)

@Serializable
private data class CloudScheduledTaskList(val tasks: List<CloudScheduledTask>)

internal fun cloudScheduledTaskSelectionPayload(
    mcpTools: List<String>,
    skillBindings: List<CloudScheduledSkillBinding>
) = buildJsonObject {
    put("mcpTools", kotlinx.serialization.json.JsonArray(mcpTools.map(::JsonPrimitive)))
    put("skillBindings", cloudJson.encodeToJsonElement(ListSerializer(CloudScheduledSkillBinding.serializer()), skillBindings))
}

@Serializable
private data class CloudScheduledTaskReply(val task: CloudScheduledTask)

@Serializable
internal data class CloudTaskRecommendationScheduleSpec(
    val type: String = "daily",
    val time: String = "09:00",
    val date: String? = null,
    val weekday: String? = null,
    val weekdays: List<String> = emptyList(),
    val endDate: String? = null
)

@Serializable
internal data class CloudTaskRecommendationSourceRef(
    val refId: String,
    val kind: String = "run",
    val threadId: String? = null,
    val runId: String? = null,
    val threadTitle: String? = null,
    val timestamp: String? = null
)

@Serializable
internal data class CloudTaskRecommendation(
    val id: String,
    val status: String = "pending",
    val title: String,
    val category: String = "recurring",
    val reason: String = "",
    val prompt: String,
    val scheduleSpec: CloudTaskRecommendationScheduleSpec = CloudTaskRecommendationScheduleSpec(),
    val schedule: String,
    val timezone: String = "UTC",
    val nextRunAt: String? = null,
    val endAt: String? = null,
    val sourceThreadId: String? = null,
    val sourceThreadTitle: String? = null,
    val sourceRefs: List<CloudTaskRecommendationSourceRef> = emptyList(),
    val requiredCapabilities: List<String> = emptyList(),
    val suggestedMcpTools: List<String> = emptyList(),
    val confidence: Double = 0.0,
    val priorityScore: Double = 0.0,
    val expiresAt: String = "",
    val acceptedTaskId: String? = null,
    val createdAt: String = ""
)

@Serializable
internal data class CloudTaskRecommendationSettings(
    val enabled: Boolean = false,
    val modelConfigId: String? = null,
    val effectiveModelConfigId: String? = null,
    val hasAvailableModel: Boolean = false,
    val timezone: String = "UTC",
    val revision: Int = 0,
    val refreshing: Boolean = false,
    val lastGeneratedAt: String? = null,
    val lastError: String? = null
)

@Serializable
internal data class CloudTaskRecommendationsResponse(
    val enabled: Boolean = false,
    val settings: CloudTaskRecommendationSettings = CloudTaskRecommendationSettings(),
    val recommendations: List<CloudTaskRecommendation> = emptyList(),
    val refreshing: Boolean = false,
    val lastGeneratedAt: String? = null
)

@Serializable
private data class CloudTaskRecommendationSettingsReply(val settings: CloudTaskRecommendationSettings)

@Serializable
internal data class CloudTaskRecommendationRefreshReply(
    val status: String,
    val settings: CloudTaskRecommendationSettings = CloudTaskRecommendationSettings(),
    val recommendations: List<CloudTaskRecommendation> = emptyList()
)

@Serializable
private data class CloudTaskRecommendationDismissReply(
    val dismissed: Boolean = false,
    val recommendation: CloudTaskRecommendation? = null
)

@Serializable
internal data class CloudTaskRecommendationAcceptReply(
    val task: CloudScheduledTask,
    val recommendation: CloudTaskRecommendation,
    val alreadyAccepted: Boolean = false
)

internal data class NormalizedCloudSchedule(val schedule: String, val nextRunAt: String? = null)

private val cloudEverySchedulePattern = Regex("^@every\\s+(\\d+)\\s*([smhd])$", RegexOption.IGNORE_CASE)
private val cloudDailyShorthandPattern = Regex("^daily\\s+(\\d{1,2}):(\\d{2})$", RegexOption.IGNORE_CASE)
private val cloudWeeklyShorthandPattern = Regex(
    "^weekly\\s+(sunday|monday|tuesday|wednesday|thursday|friday|saturday)\\s+(\\d{1,2}):(\\d{2})$",
    RegexOption.IGNORE_CASE
)
private val cloudIntervalShorthandPattern = Regex("^interval\\s+(\\d+)$", RegexOption.IGNORE_CASE)
private val cloudOnceShorthandPattern = Regex("^once\\s+(.+)$", RegexOption.IGNORE_CASE)
private const val CLOUD_SCHEDULE_ERROR =
    "时间规则格式不正确，请使用例如 daily 08:00、weekly MONDAY 08:00、interval 60、once 2027-05-01T09:00 或 5 段 Cron（如 0 8 * * *）"

internal fun normalizeCloudScheduleInput(
    schedule: String,
    timezone: String,
    now: Instant = Instant.now()
): NormalizedCloudSchedule {
    val trimmed = schedule.trim()
    require(trimmed.isNotEmpty() && trimmed.length <= 128) { CLOUD_SCHEDULE_ERROR }
    val zone = runCatching { ZoneId.of(timezone) }.getOrNull()
        ?: throw IllegalArgumentException("时区无效")

    cloudDailyShorthandPattern.matchEntire(trimmed)?.let { match ->
        val hour = match.groupValues[1].toIntOrNull()
        val minute = match.groupValues[2].toIntOrNull()
        require(hour != null && hour in 0..23 && minute != null && minute in 0..59) { CLOUD_SCHEDULE_ERROR }
        return NormalizedCloudSchedule("$minute $hour * * *")
    }

    cloudWeeklyShorthandPattern.matchEntire(trimmed)?.let { match ->
        val dow = DayOfWeek.valueOf(match.groupValues[1].uppercase())
        val hour = match.groupValues[2].toIntOrNull()
        val minute = match.groupValues[3].toIntOrNull()
        require(hour != null && hour in 0..23 && minute != null && minute in 0..59) { CLOUD_SCHEDULE_ERROR }
        val cronDow = if (dow == DayOfWeek.SUNDAY) 0 else dow.value
        return NormalizedCloudSchedule("$minute $hour * * $cronDow")
    }

    cloudIntervalShorthandPattern.matchEntire(trimmed)?.let { match ->
        val minutes = match.groupValues[1].toLongOrNull()
        require(minutes != null && minutes in 1..525_600) { CLOUD_SCHEDULE_ERROR }
        return NormalizedCloudSchedule("@every ${minutes}m")
    }

    cloudOnceShorthandPattern.matchEntire(trimmed)?.let { match ->
        val localDateTime = runCatching { LocalDateTime.parse(match.groupValues[1].trim()) }.getOrNull()
            ?: throw IllegalArgumentException(CLOUD_SCHEDULE_ERROR)
        val instant = localDateTime.atZone(zone).toInstant()
        require(instant.isAfter(now)) { "请选择将来的执行时间" }
        return NormalizedCloudSchedule("@once", instant.toString())
    }

    if (trimmed.equals("@once", ignoreCase = true)) {
        return NormalizedCloudSchedule("@once")
    }

    cloudEverySchedulePattern.matchEntire(trimmed)?.let { match ->
        val amount = match.groupValues[1].toLongOrNull()
        val unitMs = when (match.groupValues[2].lowercase()) {
            "s" -> 1_000L
            "m" -> 60_000L
            "h" -> 3_600_000L
            "d" -> 86_400_000L
            else -> 0L
        }
        val maxMs = 366L * 86_400_000L
        require(amount != null && amount >= 1L && unitMs > 0L && amount <= maxMs / unitMs) { CLOUD_SCHEDULE_ERROR }
        return NormalizedCloudSchedule(trimmed)
    }

    val parts = trimmed.split(Regex("\\s+"))
    if (parts.size == 5) {
        return NormalizedCloudSchedule(trimmed)
    }

    throw IllegalArgumentException(CLOUD_SCHEDULE_ERROR)
}

@Serializable
internal data class CloudChatRun(
    val id: String,
    val clientTurnId: String,
    val status: String,
    val input: String,
    val text: String,
    val lastSeq: Int,
    val memoryState: String? = null,
    // Deliberately live SSE-only until the server defines a persisted success receipt.
    @kotlinx.serialization.Transient val accountMemoryUsed: Boolean? = null,
    val modelConfigId: String? = null,
    val reasoning: String = "",
    val toolEvents: List<CloudToolEvent> = emptyList(),
    val attachments: JsonArray = JsonArray(emptyList()),
    val versions: CloudTurnVersions? = null,
    val usage: CloudActualUsage? = null
)

@Serializable
internal data class CloudActualUsage(
    val input: Int? = null,
    val output: Int? = null,
    val cached: Int? = null,
    val reasoning: Int? = null
)

@Serializable
internal data class CloudTurnVersions(
    val position: Int,
    val total: Int,
    val previous: String? = null,
    val next: String? = null
)

@Serializable
private data class VersionChange(
    val expectedRevision: Int,
    val runId: String,
    val targetId: String? = null,
    val text: String? = null,
    val thoughts: String? = null
)

@Serializable
private data class ThreadRevision(val revision: Int)

@Serializable
internal data class CloudToolEvent(
    val id: String,
    val name: String,
    val status: String,
    val result: String? = null,
    val sources: List<ToolSource.PublicUrl> = emptyList(),
    val thoughtOffset: Int? = null,
    val sticker: DeviceSticker? = null
)

@Serializable
internal data class CloudChatDraft(val clientTurnId: String, val expectedRevision: Int, val input: String,
    val modelConfigId: String? = null, val mcpTools: List<String>? = null, val context: JsonObject? = null,
    val replaceRunId: String? = null, val deviceInference: Boolean? = null,
    val modelConfigIds: List<String>? = null, val sourceRunId: String? = null)

@Serializable
private data class BranchRequest(val expectedRevision: Int, val runId: String, val inclusive: Boolean)

@Serializable
internal data class CloudChatSnapshot(val thread: CloudChatThread, val runs: List<CloudChatRun>)

private val missingCloudRun = CloudChatRun("", "", "", "", "", 0)

@Serializable
internal data class CloudChatStart(
    // The default keeps source compatibility for legacy single-run callers. It is ignored when runs is supplied.
    val run: CloudChatRun = missingCloudRun,
    val revision: Int,
    val runs: List<CloudChatRun> = emptyList(),
    val turnGroupId: String? = null
) {
    val acceptedRuns: List<CloudChatRun> get() = if (runs.isNotEmpty()) runs else listOf(run)
}

@Serializable
internal data class CloudChatEvent(val runId: String, val seq: Int, val type: String, val payload: JsonObject)

private val cloudEventTypes = setOf("delta", "reasoning", "tool", "status")
private val cloudToolStatuses = setOf("running", "waiting", "succeeded", "failed")

private fun CloudChatEvent.requiredString(key: String): String =
    (payload[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
        ?: throw IOException("Invalid cloud stream event")

// The decision is an optional status field. Later deltas, terminal status
// and a cancel reply may omit it; they do not undo the earlier decision.
internal fun CloudChatRun.applyEvent(event: CloudChatEvent): CloudChatRun {
    check(id == event.runId && event.seq == lastSeq + 1)
    return when (event.type) {
        "delta" -> copy(text = text + event.requiredString("text"), lastSeq = event.seq)
        "reasoning" -> copy(
            reasoning = reasoning + event.requiredString("text"),
            // Pin recovered tools before appending new reasoning; they must not drift with the tail.
            toolEvents = if (toolEvents.isNotEmpty() && toolEvents.first().thoughtOffset == null) {
                toolEvents.map { it.copy(thoughtOffset = it.thoughtOffset ?: reasoning.length) }
            } else toolEvents,
            lastSeq = event.seq
        )
        "tool" -> {
            val tool = cloudJson.decodeFromJsonElement(CloudToolEvent.serializer(), event.payload)
            if (tool.id.isBlank() || tool.name.isBlank() || tool.status !in cloudToolStatuses) {
                throw IOException("Invalid cloud tool event")
            }
            copy(toolEvents = toolEvents + tool.copy(thoughtOffset = tool.thoughtOffset ?: reasoning.length), lastSeq = event.seq)
        }
        "status" -> copy(
            status = event.requiredString("status"),
            lastSeq = event.seq,
            memoryState = (event.payload["memoryState"] as? JsonPrimitive)
                ?.takeIf { it.isString }?.content ?: memoryState,
            accountMemoryUsed = when (event.payload["accountMemoryUsed"]) {
                JsonPrimitive(true) -> true
                JsonPrimitive(false) -> false
                else -> accountMemoryUsed
            }
        )
        else -> throw IOException("Invalid cloud stream event")
    }
}

internal fun CloudChatRun.applyCancellation(reply: CloudChatRun): CloudChatRun =
    if (id == reply.id && reply.lastSeq >= lastSeq) {
        reply.copy(
            memoryState = reply.memoryState ?: memoryState,
            accountMemoryUsed = accountMemoryUsed,
            reasoning = reply.reasoning.ifEmpty { reasoning },
            toolEvents = reply.toolEvents.ifEmpty { toolEvents },
            attachments = reply.attachments.ifEmpty { attachments }
        )
    } else this

internal class CloudChatHttpException(val status: Int, val code: String? = null) : IOException("Cloud chat HTTP " + status)

private val knownCloudErrors = setOf(
    "account_changed", "revision_conflict", "archived_thread", "idempotency_conflict", "active_run", "archive_active_runs",
    "archive_invalid", "archive_checksum_mismatch", "archive_too_large", "not_found",
    "invalid_password", "invalid_schedule"
)

private fun cloudHttpFailure(response: Response): CloudChatHttpException {
    val code = runCatching {
        val reader = response.body.source()
        if (reader.request(4097)) null else
            (cloudJson.decodeFromString<JsonObject>(reader.readUtf8())["error"] as? JsonPrimitive)?.contentOrNull
    }.getOrNull()?.takeIf { it in knownCloudErrors }
    return CloudChatHttpException(response.code, code)
}

@Serializable
private data class ThreadList(val threads: List<CloudChatThread>, val accountScope: String? = null)

@Serializable
internal data class CloudArchiveRun(val input: String, val text: String, val status: String)

@Serializable
internal data class CloudArchiveThread(val title: String, val runs: List<CloudArchiveRun>)

@Serializable
internal data class CloudAccountArchive(
    val format: String,
    val threads: List<CloudArchiveThread>,
    val sha256: String
)

@Serializable
internal data class CloudArchiveSummary(
    val threads: Int,
    val runs: Int,
    val alreadyImported: Boolean = false
)

@Serializable
private data class CloudArchivePayload(val format: String, val threads: List<CloudArchiveThread>)

@Serializable
private data class ArchiveChange(val expectedRevision: Int, val archived: Boolean)

@Serializable
private data class AuthMode(
    val mode: String,
    val memoryAvailable: Boolean? = null, val deleteAvailable: Boolean? = null,
    val renameAvailable: Boolean = false,
    val continuationAvailable: Boolean? = null, val accountRecallAvailable: Boolean? = null,
    val accountMemoryControls: Boolean? = null,
    val atomicTemporaryThreads: Boolean = false,
    val runInputMaxUtf8Bytes: JsonElement? = null,
    val accountAuth: String? = null,
    val accountBootstrap: String? = null,
    val registration: String? = null,
    val devicesAvailable: Boolean = false,
    val accountByok: String? = null,
    val chatTurnContext: String? = null,
    val temporalAwareness: String? = null,
    val accountSkills: String? = null,
    val attachmentUploads: JsonObject? = null,
    val turnVersions: Boolean = false,
    val deviceInference: String? = null,
    val contextCheckpoints: Boolean = false,
    val deviceCompaction: Boolean = false,
    val accountByokProtocols: List<String>? = null,
    val accountByokRoles: List<String>? = null,
    val accountByokIdempotentImport: Boolean = false,
    val accountMcp: String? = null,
    val deviceToolClaims: String? = null,
    val cloudScheduledTaskTools: String? = null,
    val cloudMemoryTools: String? = null,
    val automaticLegacyImport: Boolean = false,
    val accountNativeMemory: String? = null,
    val accountNativeRoles: List<String>? = null,
    val accountMemoryOverview: String? = null,
    val accountUsage: String? = null,
    val autoTitle: String? = null,
    val taskRecommendations: String? = null,
    val scheduledTaskEndAt: Boolean = false
)

internal enum class CloudRegistrationOffer { Open, Invite }


@Serializable
private data class CloudCurrentAccount(
    val accountScope: String,
    val email: String? = null,
    val name: String? = null,
    val avatarEditable: Boolean = false,
    val profileEditable: Boolean = false,
    val passwordChangeAvailable: Boolean = false
)

@Serializable
private class AccountAvatarReply(val accountScope: String, val avatarPng: String?)

@Serializable
private class AccountAvatarUpdate(val avatarPng: String?)

@Serializable
private class AccountProfileUpdate(val name: String)

@Serializable
private class AccountPasswordUpdate(
    val currentPassword: String,
    val newPassword: String,
    val revokeOtherSessions: Boolean = false
)

@Serializable
internal data class CloudBootstrapPayload(
    val accountScope: String,
    val account: CloudBootstrapAccount,
    val threads: List<CloudChatThread> = emptyList(),
    val models: CloudModels? = null,
    val answerRole: CloudAnswerRole? = null,
    val nativeMemory: CloudNativeMemory? = null,
    val accountRecall: CloudAccountRecall? = null,
    val skillLibrary: JsonObject? = null
)

@Serializable
internal data class CloudBootstrapAccount(
    val accountScope: String,
    val email: String? = null,
    val name: String? = null,
    val avatarEditable: Boolean = false,
    val profileEditable: Boolean = false,
    val passwordChangeAvailable: Boolean = false
)

internal sealed interface CloudBootstrapFetch {
    data class NotModified(val etag: String?) : CloudBootstrapFetch
    data class Updated(val payload: CloudBootstrapPayload, val etag: String?) : CloudBootstrapFetch
}

private const val DEVICE_AUTH_V1 = "better-auth-device-v1"

internal class CloudSessionRejected : IOException("Cloud session is no longer valid for this account")

@Serializable
internal data class CloudAccountRecall(val enabled: Boolean, val revision: Int)

@Serializable
private data class AccountRecallUpdate(
    val enabled: Boolean,
    val expectedRevision: Int,
    val includeNotes: Boolean? = null
)

@Serializable
internal data class CloudAccountMemoryNote(
    val id: String,
    val kind: String = "fact",
    val content: String,
    val revision: Int,
    val createdAt: String = "",
    val updatedAt: String = ""
)

@Serializable
internal data class CloudAccountMemorySource(
    val threadId: String,
    val title: String,
    val updatedAt: String = "",
    val hasProfile: Boolean = false,
    val hasObservations: Boolean = false,
    val excerpt: String = ""
)

@Serializable
internal data class CloudAccountMemorySummary(
    val enabled: Boolean,
    val paused: Boolean = false,
    val sourceRecall: Boolean = false,
    val revision: Int,
    val fingerprint: String,
    val canGenerateOverview: Boolean = false,
    val notes: List<CloudAccountMemoryNote> = emptyList(),
    val sources: List<CloudAccountMemorySource> = emptyList(),
    val hasLegacyProfile: Boolean = false
)

@Serializable
internal data class CloudAccountMemoryOverviewSection(
    val title: String,
    val items: List<String> = emptyList()
)

@Serializable
internal data class CloudAccountMemoryOverview(
    val fingerprint: String,
    val generatedAt: String,
    val overview: String = "",
    val sections: List<CloudAccountMemoryOverviewSection> = emptyList(),
    val sourceCount: Int = 0,
    val noteCount: Int = 0
)

@Serializable
private data class AccountMemoryOverviewRequest(val language: String)

@Serializable
private data class AccountMemoryNoteCreate(val kind: String, val content: String)

@Serializable
private data class AccountMemoryNoteUpdate(val expectedRevision: Int, val kind: String, val content: String)

@Serializable
private data class AccountMemoryNoteDelete(val expectedRevision: Int)

@Serializable
internal data class CloudAccountMemoryNoteMutation(
    val note: CloudAccountMemoryNote,
    val fingerprint: String
)

@Serializable
internal data class CloudAccountMemoryDeleteReply(
    val deleted: Boolean = false,
    val removed: Boolean = false,
    val fingerprint: String
)

@Serializable
private class AccountLogin(val email: String, val password: String)

@Serializable
private class AccountSignup(val name: String, val email: String, val password: String, val inviteCode: String? = null)


@Serializable
private data class AuthReply(val ok: Boolean)

private const val PRIVATE_ACCOUNT_ORIGIN = "https://127.0.0.1:8787"
private val fixtureEmail = Regex("[a-z0-9][a-z0-9._-]{0,62}@example\\.invalid")

@Serializable
private data class ThreadReply(val thread: CloudChatThread)

@Serializable
private data class RunReply(val run: CloudChatRun)

@Serializable
private data class NewThread(val title: String, val temporary: Boolean = false)

@Serializable
private data class MemoryChange(val expectedRevision: Int, val enabled: Boolean)

@Serializable
private data class TitleChange(val expectedRevision: Int, val title: String)


private val cloudJson = Json { ignoreUnknownKeys = true }
private val archiveJson = Json { ignoreUnknownKeys = false; encodeDefaults = true }
private const val CLOUD_ARCHIVE_V1 = "cwc.account-archive.v1"
private const val CLOUD_ARCHIVE_V2 = "cwc.account-archive.v2"
private const val CLOUD_ARCHIVE_MAX_BYTES = 1_048_576
private const val CLOUD_ARCHIVE_MAX_THREADS = 128
private const val CLOUD_ARCHIVE_MAX_RUNS = 1_024
private const val CLOUD_ARCHIVE_MAX_INPUT_UTF8_BYTES = 20_000
private const val CLOUD_ARCHIVE_MAX_TITLE_LENGTH = 120
private val cloudArchiveStatuses = setOf("succeeded", "failed", "cancelled", "interrupted")

private fun sha256Hex(value: String): String = MessageDigest.getInstance("SHA-256")
    .digest(value.toByteArray(Charsets.UTF_8))
    .joinToString("") { byte -> "%02x".format(byte.toInt() and 0xff) }

private fun validateCloudArchiveText(value: String, maxLength: Int? = null, allowEmpty: Boolean = false): String {
    if ((!allowEmpty && value.isBlank()) || value.contains('\u0000') || !Charsets.UTF_8.newEncoder().canEncode(value) ||
        (maxLength != null && value.length > maxLength)
    ) throw IOException("Invalid cloud archive text")
    return value
}

private fun checkedCloudArchiveThreads(threads: List<CloudArchiveThread>): List<CloudArchiveThread> {
    if (threads.size > CLOUD_ARCHIVE_MAX_THREADS) throw IOException("Cloud archive is too large")
    var runCount = 0
    var contentBytes = 0L
    return threads.map { thread ->
        val title = validateCloudArchiveText(thread.title, CLOUD_ARCHIVE_MAX_TITLE_LENGTH)
        runCount += thread.runs.size
        if (runCount > CLOUD_ARCHIVE_MAX_RUNS) throw IOException("Cloud archive is too large")
        val runs = thread.runs.map { run ->
            if (run.status !in cloudArchiveStatuses) throw IOException("Invalid cloud archive status")
            val input = validateCloudArchiveText(run.input)
            if (input.toByteArray(Charsets.UTF_8).size > CLOUD_ARCHIVE_MAX_INPUT_UTF8_BYTES) {
                throw IOException("Cloud archive input is too large")
            }
            val text = validateCloudArchiveText(run.text, allowEmpty = true)
            contentBytes += input.toByteArray(Charsets.UTF_8).size + text.toByteArray(Charsets.UTF_8).size +
                title.toByteArray(Charsets.UTF_8).size
            if (contentBytes > CLOUD_ARCHIVE_MAX_BYTES) throw IOException("Cloud archive is too large")
            CloudArchiveRun(input, text, run.status)
        }
        CloudArchiveThread(title, runs)
    }
}

internal fun makeCloudArchive(threads: List<CloudArchiveThread>): CloudAccountArchive {
    val canonicalThreads = checkedCloudArchiveThreads(threads)
    val format = if (canonicalThreads.any { thread ->
            thread.runs.any { it.input.length > 4_000 }
        }) CLOUD_ARCHIVE_V2 else CLOUD_ARCHIVE_V1
    val payload = CloudArchivePayload(format, canonicalThreads)
    val encoded = archiveJson.encodeToString(payload)
    val encodedBytes = encoded.toByteArray(Charsets.UTF_8).size
    if (encodedBytes + 75 > CLOUD_ARCHIVE_MAX_BYTES) throw IOException("Cloud archive is too large")
    return CloudAccountArchive(format, canonicalThreads, sha256Hex(encoded))
}

internal fun checkedCloudArchive(archive: CloudAccountArchive): CloudAccountArchive {
    if (archive.sha256.length != 64 || !archive.sha256.matches(Regex("[0-9a-f]{64}"))) {
        throw IOException("Invalid cloud archive checksum")
    }
    val canonical = makeCloudArchive(archive.threads)
    if (canonical.format != archive.format || canonical.sha256 != archive.sha256) {
        throw IOException("Cloud archive checksum mismatch")
    }
    return canonical
}

internal fun encodeCloudArchiveText(archive: CloudAccountArchive): String =
    archiveJson.encodeToString(checkedCloudArchive(archive))

internal fun parseCloudArchiveText(text: String): CloudAccountArchive = try {
    checkedCloudArchive(archiveJson.decodeFromString<CloudAccountArchive>(text))
} catch (error: IOException) {
    throw error
} catch (error: Exception) {
    throw IOException("Invalid cloud archive", error)
}

internal fun negotiatedRunInputLimit(value: JsonElement?): Int? =
    (value as? JsonPrimitive)?.takeUnless { it.isString }?.content?.takeIf { it.length == 5 && it.all { ch -> ch in '0'..'9' } }?.toIntOrNull()
        ?.takeIf { it in 16_000..20_000 }

internal fun cloudRunInputFits(input: String, maxUtf8Bytes: Int?): Boolean =
    input.isNotBlank() && '\u0000' !in input && Charsets.UTF_8.newEncoder().canEncode(input) &&
        if (maxUtf8Bytes != null && maxUtf8Bytes in 16_000..20_000) input.toByteArray(Charsets.UTF_8).size <= maxUtf8Bytes
        else input.length <= 4_000

internal fun encodeCloudRunDraft(draft: CloudChatDraft, maxUtf8Bytes: Int?): String? {
    if (!cloudRunInputFits(draft.input, maxUtf8Bytes)) return null
    val encoded = cloudJson.encodeToString(draft)
    if (draft.context != null) return encoded.takeIf { it.toByteArray(Charsets.UTF_8).size <= 7 * 1024 * 1024 }
    return encoded.takeUnless { maxUtf8Bytes != null && maxUtf8Bytes in 16_000..20_000 && it.toByteArray(Charsets.UTF_8).size > 24_576 }
}
private val tokenFormat = Regex("[A-Za-z0-9_-]{32,128}")
private val idFormat = Regex("[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}")
private val serverClientTurnFormat = Regex("[A-Za-z0-9_-]{1,80}")
private const val FRAME_LIMIT = 256 * 1024L
private const val SNAPSHOT_LIMIT = 2 * 1024 * 1024L
private fun CloudChatSourceRef.validFor(destination: String): Boolean =
    threadId != destination && threadId.matches(idFormat) && runId.matches(idFormat) &&
        revision >= 0 && (role == "user" || role == "assistant")

private fun CloudMemorySelection.validFor(destination: String): Boolean =
    grantId.matches(idFormat) && sourceThreadId.matches(idFormat) && sourceThreadId != destination

private fun validThread(thread: CloudChatThread): Boolean =
    thread.id.matches(idFormat) && thread.revision >= 0

private fun pathId(id: String): String {
    require(id.matches(idFormat)) { "Invalid cloud ID" }
    return id
}

internal fun checkedMemoryChange(before: CloudChatThread, enabled: Boolean, reply: CloudChatThread): CloudChatThread {
    val expected = before.revision.toLong() + if (before.memoryEnabled == enabled) 0L else 1L
    if (before.archived || before.memoryEnabled == null || reply.archived ||
        reply.id != before.id || reply.memoryEnabled != enabled || reply.revision.toLong() != expected
    ) throw IOException("Cloud memory acknowledgement did not match")
    return reply
}

internal fun checkedCloudStart(draft: CloudChatDraft, result: CloudChatStart): CloudChatStart {
    val runs = result.acceptedRuns
    val expectedModels = draft.modelConfigIds?.toSet() ?: draft.modelConfigId?.let(::setOf)
    if (runs.isEmpty() || result.revision <= draft.expectedRevision ||
        runs.any { run -> !run.id.matches(idFormat) || run.clientTurnId != draft.clientTurnId ||
            run.input != draft.input || run.lastSeq < 1 || run.status !in setOf("queued", "running", "succeeded", "failed", "cancelled", "interrupted") ||
            run.modelConfigId?.matches(idFormat) == false || expectedModels != null && run.modelConfigId !in expectedModels } ||
        runs.distinctBy { it.id }.size != runs.size ||
        expectedModels != null && runs.mapNotNull { it.modelConfigId }.toSet() != expectedModels ||
        runs.mapNotNull { it.modelConfigId }.distinct().size != runs.count { it.modelConfigId != null } ||
        result.turnGroupId?.matches(idFormat) == false || draft.sourceRunId?.matches(idFormat) == false
    ) throw IOException("Cloud run acknowledgement did not match the explicit draft")
    return result
}

internal class CloudChatSessionJar(private val origin: CloudChatOrigin) : CookieJar {
    private var session: Cookie? = null
    private var closed = false
    private var deviceCookies = false

    @Synchronized
    fun selectDeviceCookies() { deviceCookies = true }

    @Synchronized
    fun seedDeviceCookie(cookie: Cookie) {
        require(!closed && deviceCookies && cookie.persistent && cookie.name == CLOUD_SESSION_COOKIE_NAME &&
            cookie.expiresAt > System.currentTimeMillis() && isCloudSessionCookie(cookie, origin))
        require(session == null)
        session = cookie
    }

    @Synchronized
    fun persistentDeviceCookie(): Cookie? =
        session?.takeIf { !closed && deviceCookies && it.name == CLOUD_SESSION_COOKIE_NAME &&
            it.persistent && it.expiresAt > System.currentTimeMillis() }

    @Synchronized
    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        if (closed || !isAccountOrigin(url)) return
        val originPath = url.encodedPath
        if (originPath != "/api/auth/sign-in/email" && originPath != "/api/auth/sign-out" &&
            !(deviceCookies && originPath in setOf("/v1/me", "/v1/bootstrap", "/api/auth/sign-up/email"))
        ) return
        val current = cookies.singleOrNull {
            isCloudSessionCookie(it, origin) && (it.name == CLOUD_SESSION_COOKIE_NAME) == deviceCookies
        }
        if (current != null && (session == null || session?.name == current.name))
            session = current.takeIf { it.expiresAt > System.currentTimeMillis() }
    }

    @Synchronized
    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        if (closed || !isAccountOrigin(url)) return emptyList()
        val current = session ?: return emptyList()
        if (current.expiresAt <= System.currentTimeMillis()) {
            session = null
            return emptyList()
        }
        return listOf(current)
    }

    @Synchronized
    fun clear() {
        closed = true
        session = null
    }

    private fun isAccountOrigin(url: HttpUrl): Boolean =
        origin.matches(url)
}

internal class CloudChatClient private constructor(
    private val cloudOrigin: CloudChatOrigin, trust: CloudChatTlsTrust?
) : AccountSyncTransport {
    private val session = CloudChatSessionJar(cloudOrigin)
    @Volatile private var closed = false
    private val origin = cloudOrigin.canonical
    private val network = baseNetwork.newBuilder().cookieJar(session).apply {
        if (trust != null) {
            val (sockets, manager) = trust.socketTrust()
            sslSocketFactory(sockets, manager)
        }
        addInterceptor { flow ->
            if (!cloudOrigin.matches(flow.request().url)) throw IOException("Unexpected cloud origin")
            flow.proceed(flow.request())
        }
        dispatcher(Dispatcher())
        connectionPool(ConnectionPool(0, 1, TimeUnit.SECONDS))
    }.build()
    // Device inference may wait for a local model to finish its prompt before
    // returning the next relay frame. Keep this timeout separate from ordinary
    // account requests so a slow on-device model does not become an interrupted run.
    private val deviceNetwork = network.newBuilder().readTimeout(180, TimeUnit.SECONDS).build()
    @Volatile private var accountScope: String? = null
    var supportsDeviceSessions: Boolean = false
        private set
    var supportsBootstrap: Boolean = false
        private set
    var devicesAvailable: Boolean = false
        private set
    var deviceCompaction: Boolean = false
        private set
    var contextCheckpoints: Boolean = false
        private set
    var deviceInference = false
        private set
    var turnVersions: Boolean = false
        private set
    val attachmentTransfer = CloudAttachmentTransfer()
    var attachmentLimits: CloudAttachmentLimits? = null
        private set
    var supportsAccountSkills: Boolean = false
        private set
    var richTurns: Boolean = false
        private set
    var supportsTemporalAwareness: Boolean = false
        private set
    var supportsByok: Boolean = false
        private set
    var byokProtocols: Set<String> = emptySet()
        private set
    var answerRoleAvailable: Boolean = false
        private set
    var nativeMemoryRoles: Set<String> = emptySet()
        private set
    var supportsTaskRecommendations: Boolean = false
        private set
    var supportsScheduledTaskEndAt: Boolean = false
        private set

    fun resumableSession(): MainCloudSavedSession? {
        val scope = accountScope ?: return null
        val cookie = session.persistentDeviceCookie() ?: return null
        return MainCloudSavedSession(scope, cookie)
    }

    var email: String? = null
        private set
    var displayName: String? = null
        private set
    var avatarEditable: Boolean = false
        private set
    var profileEditable: Boolean = false
        private set
    var passwordChangeAvailable: Boolean = false
        private set

    private fun validDisplayName(value: String?): String? =
        value?.trim()?.takeIf { it.length in 1..80 && it.none(Char::isISOControl) }

    private fun applyVerifiedAccount(
        scope: String,
        accountEmail: String?,
        accountName: String?,
        canEditAvatar: Boolean,
        canEditProfile: Boolean,
        canChangePassword: Boolean
    ): String {
        if (!scope.matches(cloudAccountScopePattern)) {
            throw IOException("Invalid cloud account confirmation")
        }
        email = accountEmail?.takeIf { it.length in 3..320 && '@' in it && it.none(Char::isISOControl) }
        displayName = validDisplayName(accountName)
        avatarEditable = canEditAvatar
        profileEditable = canEditProfile
        passwordChangeAvailable = canChangePassword
        return scope
    }

    internal fun hydrateVerifiedMetadata(cache: CloudBootstrapCache) {
        email = cache.accountEmail?.takeIf { it.length in 3..320 && '@' in it && it.none(Char::isISOControl) }
        displayName = validDisplayName(cache.accountName)
        avatarEditable = cache.avatarEditable
        profileEditable = cache.profileEditable
        passwordChangeAvailable = cache.passwordChangeAvailable
        supportsByokHeaders = cache.capabilities.supportsByokHeaders
        supportsFullOpenAiUrl = cache.capabilities.supportsFullOpenAiUrl
    }

    private suspend fun verifyAccount(): String {
        val result = json<CloudCurrentAccount>("/v1/me", expectedStatus = 200)
        return applyVerifiedAccount(
            scope = result.accountScope,
            accountEmail = result.email,
            accountName = result.name,
            canEditAvatar = result.avatarEditable,
            canEditProfile = result.profileEditable,
            canChangePassword = result.passwordChangeAvailable
        )
    }

    suspend fun fetchBootstrap(ifNoneMatch: String? = null): CloudBootstrapFetch {
        val expected = accountScope ?: throw CloudChatHttpException(401)
        require(supportsBootstrap)
        val builder = request("/v1/bootstrap").header("Accept", "application/json")
        ifNoneMatch?.takeIf { it.matches(bootstrapEtagPattern) }?.let {
            builder.header("If-None-Match", it)
        }
        return suspendCancellableCoroutine { continuation ->
            val call = network.newCall(builder.build())
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (continuation.isActive) {
                        continuation.resumeWithException(
                            if (e is SSLHandshakeException || e is SSLPeerUnverifiedException) CloudChatTlsException()
                            else IOException("Cloud connection failed")
                        )
                    }
                }

                override fun onResponse(call: Call, response: Response) {
                    try {
                        val outcome = response.use { res ->
                            if (res.code == 304) {
                                val tag = res.header("ETag")?.trim()?.takeIf { it.matches(bootstrapEtagPattern) }
                                return@use CloudBootstrapFetch.NotModified(tag ?: ifNoneMatch)
                            }
                            if (!res.isSuccessful) throw cloudHttpFailure(res)
                            if (res.code != 200) throw IOException("Unexpected cloud response status")
                            val source = res.body.source()
                            if (source.request(SNAPSHOT_LIMIT + 1)) throw IOException("Cloud response too large")
                            val parsed = cloudJson.decodeFromString<CloudBootstrapPayload>(source.readUtf8())
                            if (accountScope != expected ||
                                parsed.accountScope != expected ||
                                parsed.account.accountScope != expected ||
                                parsed.threads.any { !validThread(it) } ||
                                parsed.threads.distinctBy { it.id }.size != parsed.threads.size
                            ) {
                                throw IOException("Cloud bootstrap payload did not match the signed-in account")
                            }
                            applyVerifiedAccount(
                                scope = parsed.account.accountScope,
                                accountEmail = parsed.account.email,
                                accountName = parsed.account.name,
                                canEditAvatar = parsed.account.avatarEditable,
                                canEditProfile = parsed.account.profileEditable,
                                canChangePassword = parsed.account.passwordChangeAvailable
                            )
                            parsed.models?.let { reply ->
                                if (reply.models.size > 64 ||
                                    reply.models.distinctBy { it.id }.size != reply.models.size ||
                                    !reply.models.all { it.valid() && it.protocol in byokProtocols }
                                ) {
                                    throw IOException("Invalid cloud model list")
                                }
                                supportsByokHeaders = reply.customHeadersSupported
                                supportsFullOpenAiUrl = reply.fullOpenAiUrlSupported
                            }
                            parsed.answerRole?.let { role ->
                                if (role.revision < 0 || role.modelConfigId?.matches(idFormat) == false) {
                                    throw IOException("Invalid cloud answer role")
                                }
                            }
                            parsed.nativeMemory?.let { memory ->
                                if (memory.revision < 0 ||
                                    (memory.enabled && memory.observerModelConfigId?.matches(idFormat) != true) ||
                                    (memory.reflectorModelConfigId != null &&
                                        ("reflector" !in nativeMemoryRoles || !memory.reflectorModelConfigId.matches(idFormat))) ||
                                    (!memory.enabled && (memory.observerModelConfigId != null || memory.reflectorModelConfigId != null))
                                ) {
                                    throw IOException("Invalid native cloud memory status")
                                }
                            }
                            parsed.accountRecall?.let { recall ->
                                if (recall.revision < 0) throw IOException("Invalid account recall revision")
                            }
                            val tag = res.header("ETag")?.trim()?.takeIf { it.matches(bootstrapEtagPattern) }
                            CloudBootstrapFetch.Updated(parsed, tag)
                        }
                        if (continuation.isActive) continuation.resume(outcome)
                    } catch (error: Exception) {
                        if (continuation.isActive) {
                            continuation.resumeWithException(
                                if (error is CloudChatHttpException) error
                                else IOException("Cloud response interrupted")
                            )
                        }
                    }
                }
            })
        }
    }

    suspend fun getAvatar(): ByteArray? {
        require(avatarEditable)
        val result = json<AccountAvatarReply>("/v1/me/avatar", expectedStatus = 200, maxBytes = 410_000L)
        if (result.accountScope != accountScope) throw IOException("Avatar account mismatch")
        return result.avatarPng?.let { encoded ->
            require(encoded.length in 1..409_600)
            Base64.getDecoder().decode(encoded)
        }
    }

    suspend fun updateAvatar(png: ByteArray?) {
        require(avatarEditable && (png == null || png.size in 1..307_200))
        val payload = AccountAvatarUpdate(png?.let { Base64.getEncoder().encodeToString(it) })
        val result = json<AuthReply>("/v1/me/avatar", cloudJson.encodeToString(payload), 200)
        if (!result.ok) throw IOException("Avatar update not confirmed")
    }

    suspend fun updateDisplayName(name: String): String {
        require(profileEditable)
        val trimmed = validDisplayName(name) ?: throw IllegalArgumentException("Invalid display name")
        val result = json<CloudCurrentAccount>("/v1/me", cloudJson.encodeToString(AccountProfileUpdate(trimmed)), 200)
        val updated = validDisplayName(result.name) ?: throw IOException("Profile update not confirmed")
        displayName = updated
        return updated
    }

    suspend fun changePassword(currentPassword: String, newPassword: String, revokeOtherSessions: Boolean) {
        require(passwordChangeAvailable && currentPassword.length in 1..128 && newPassword.length in 8..128)
        val result = json<AuthReply>(
            "/v1/me/password",
            cloudJson.encodeToString(AccountPasswordUpdate(currentPassword, newPassword, revokeOtherSessions)),
            200
        )
        if (!result.ok) throw IOException("Password change not confirmed")
    }

    private fun takeCapabilities(mode: AuthMode) {
        runInputMaxUtf8Bytes = negotiatedRunInputLimit(mode.runInputMaxUtf8Bytes)
        accountRecallAvailable = mode.accountRecallAvailable == true
        accountMemoryControls = accountRecallAvailable && mode.accountMemoryControls == true
        atomicTemporaryThreads = accountMemoryControls && mode.atomicTemporaryThreads
        supportsDeviceSessions = mode.accountAuth == DEVICE_AUTH_V1
        supportsBootstrap = supportsDeviceSessions && mode.accountBootstrap == "v1"
        memoryAvailable = mode.memoryAvailable ?: false.takeIf { supportsDeviceSessions }
        deleteAvailable = mode.deleteAvailable
        renameAvailable = supportsDeviceSessions && mode.renameAvailable
        continuationAvailable = mode.continuationAvailable ?: false.takeIf { supportsDeviceSessions }
        devicesAvailable = supportsDeviceSessions && mode.devicesAvailable
        supportsByok = supportsDeviceSessions && mode.accountByok == "openai-compatible-v1"
        richTurns = supportsByok && mode.chatTurnContext == "v1"
        supportsTemporalAwareness = richTurns && mode.temporalAwareness == "v1"
        supportsAccountSkills = richTurns && mode.accountSkills == "v1"
        attachmentLimits = mode.attachmentUploads?.takeIf { richTurns }?.let(::parseCloudAttachmentLimits)
        turnVersions = richTurns && mode.turnVersions
        deviceInference = richTurns && mode.deviceInference == "ollama-v1"
        contextCheckpoints = richTurns && mode.contextCheckpoints
        deviceCompaction = contextCheckpoints && deviceInference && mode.deviceCompaction
        byokProtocols = if (supportsByok) mode.accountByokProtocols?.filter { it in cloudByokProtocols }?.toSet()
            ?: setOf("openai") else emptySet()
        answerRoleAvailable = supportsByok && mode.accountByokRoles.orEmpty().contains("answer")
        nativeMemoryRoles = if (supportsByok && mode.accountNativeMemory == "byok-mastra-v1" &&
            mode.accountNativeRoles.orEmpty().contains("observer")) {
            mode.accountNativeRoles.orEmpty().filter { it in setOf("observer", "reflector") }.toSet()
        } else emptySet()
        supportsModelImport = supportsByok && mode.accountByokIdempotentImport
        supportsHostedMcp = supportsByok && mode.accountMcp == "streamable-http-v1"
        supportsDeviceClaims = supportsHostedMcp && richTurns && mode.deviceToolClaims == "v1"
        supportsCloudScheduledTaskTools = supportsHostedMcp && richTurns && mode.cloudScheduledTaskTools == "v1"
        supportsCloudMemoryTools = supportsHostedMcp && richTurns && mode.cloudMemoryTools == "v1"
        supportsAccountMemoryOverview = supportsByok && nativeMemoryRoles.isNotEmpty() && mode.accountMemoryOverview == "v1"
        supportsAccountUsage = supportsByok && mode.accountUsage == "v1"
        autoTitleAvailable = supportsByok && mode.autoTitle == "v1"
        supportsTaskRecommendations = supportsByok && mode.taskRecommendations == "v1"
        supportsScheduledTaskEndAt = mode.scheduledTaskEndAt
        automaticLegacyImport = mode.automaticLegacyImport && nativeMemoryRoles.isNotEmpty()
        if (supportsDeviceSessions) session.selectDeviceCookies()
    }
    var deleteAvailable: Boolean? = null
        private set
    var renameAvailable: Boolean = false
        private set
    var memoryAvailable: Boolean? = null
        private set
    var continuationAvailable: Boolean? = null
        private set

    var accountRecallAvailable: Boolean = false
        private set

    var atomicTemporaryThreads: Boolean = false
        private set

    var accountMemoryControls: Boolean = false
        private set

    suspend fun getAccountRecall(): CloudAccountRecall {
        require(accountRecallAvailable)
        return json<CloudAccountRecall>("/v1/account-memory", expectedStatus = 200).also {
            if (it.revision < 0) throw IOException("Invalid account recall revision")
        }
    }

    suspend fun setAccountRecall(
        previous: CloudAccountRecall,
        enabled: Boolean,
        clear: Boolean = false,
        includeNotes: Boolean = false
    ): CloudAccountRecall {
        require(accountRecallAvailable && previous.revision in 0 until Int.MAX_VALUE)
        require(if (clear) accountMemoryControls && !enabled else previous.enabled != enabled)
        val endpoint = if (clear) "/v1/account-memory/clear" else "/v1/account-memory"
        val payload = AccountRecallUpdate(
            enabled = enabled,
            expectedRevision = previous.revision,
            includeNotes = if (clear && includeNotes) true else null
        )
        return json<CloudAccountRecall>(endpoint, cloudJson.encodeToString(payload), 200).also {
            if (it.enabled != enabled || it.revision != previous.revision + 1)
                throw IOException("Invalid account recall acknowledgement")
        }
    }

    suspend fun getAccountMemorySummary(): CloudAccountMemorySummary {
        require(supportsAccountMemoryOverview)
        return json<CloudAccountMemorySummary>("/v1/account-memory/summary", expectedStatus = 200).also {
            if (it.revision < 0 || it.fingerprint.isBlank()) throw IOException("Invalid account memory summary")
        }
    }

    suspend fun generateAccountMemoryOverview(language: String = "zh"): CloudAccountMemoryOverview {
        require(supportsAccountMemoryOverview && (language == "zh" || language == "en"))
        return json<CloudAccountMemoryOverview>(
            "/v1/account-memory/overview",
            cloudJson.encodeToString(AccountMemoryOverviewRequest(language)),
            200
        ).also {
            if (it.fingerprint.isBlank()) throw IOException("Invalid account memory overview")
        }
    }

    suspend fun createAccountMemoryNote(kind: String, content: String): CloudAccountMemoryNoteMutation {
        require(supportsAccountMemoryOverview && (kind == "fact" || kind == "correction") && content.isNotBlank())
        return json<CloudAccountMemoryNoteMutation>(
            "/v1/account-memory/notes",
            cloudJson.encodeToString(AccountMemoryNoteCreate(kind, content.trim())),
            201
        )
    }

    suspend fun updateAccountMemoryNote(
        id: String,
        expectedRevision: Int,
        kind: String,
        content: String
    ): CloudAccountMemoryNoteMutation {
        require(supportsAccountMemoryOverview && expectedRevision >= 1 && (kind == "fact" || kind == "correction") && content.isNotBlank())
        return json<CloudAccountMemoryNoteMutation>(
            "/v1/account-memory/notes/${pathId(id)}",
            cloudJson.encodeToString(AccountMemoryNoteUpdate(expectedRevision, kind, content.trim())),
            200
        )
    }

    suspend fun deleteAccountMemoryNote(id: String, expectedRevision: Int): CloudAccountMemoryDeleteReply {
        require(supportsAccountMemoryOverview && expectedRevision >= 1)
        return json<CloudAccountMemoryDeleteReply>(
            "/v1/account-memory/notes/${pathId(id)}/delete",
            cloudJson.encodeToString(AccountMemoryNoteDelete(expectedRevision)),
            200
        ).also {
            if (!it.deleted) throw IOException("Memory note deletion not confirmed")
        }
    }

    suspend fun removeAccountMemorySource(threadId: String): CloudAccountMemoryDeleteReply {
        require(supportsAccountMemoryOverview)
        return json<CloudAccountMemoryDeleteReply>(
            "/v1/account-memory/sources/${pathId(threadId)}/remove",
            "{}",
            200
        ).also {
            if (!it.removed) throw IOException("Memory source removal not confirmed")
        }
    }

    var runInputMaxUtf8Bytes: Int? = null
        private set

    fun clearSession() {
        runInputMaxUtf8Bytes = null
        closed = true
        attachmentTransfer.cancel()
        session.clear()
        accountScope = null
        email = null
        displayName = null
        avatarEditable = false
        profileEditable = false
        passwordChangeAvailable = false
        network.dispatcher.cancelAll()
        network.connectionPool.evictAll()
    }

    suspend fun signOut() {
        if (closed) return
        try {
            if (!json<AuthReply>("/api/auth/sign-out", "{}").ok) throw IOException("Cloud sign-out failed")
        } finally {
            clearSession()
        }
    }

    suspend fun listDevices(): List<CloudDeviceInfo> {
        require(devicesAvailable)
        return json<CloudDevices>("/v1/devices", expectedStatus = 200).devices.also { devices ->
            if (devices.size > 100 || devices.distinctBy { it.id }.size != devices.size ||
                devices.count { it.current } != 1 || !devices.all(CloudDeviceInfo::valid))
                throw IOException("Invalid device list")
        }
    }

    suspend fun revokeDevice(device: CloudDeviceInfo) {
        require(devicesAvailable && device.valid() && !device.current)
        val result = json<CloudDeviceRevoked>("/v1/devices/" + device.id + "/revoke", "{}", 200)
        if (!result.revoked) throw IOException("Device revocation not confirmed")
    }

    suspend fun getAnswerRole(): CloudAnswerRole {
        require(answerRoleAvailable)
        return json<CloudAnswerRole>("/v1/model-roles/answer", expectedStatus = 200).also {
            if (it.revision < 0 || it.modelConfigId?.matches(idFormat) == false)
                throw IOException("Invalid cloud answer role")
        }
    }

    suspend fun changeAnswerRole(previous: CloudAnswerRole, modelId: String?): CloudAnswerRole {
        require(answerRoleAvailable && previous.revision in 0 until Int.MAX_VALUE &&
            modelId?.matches(idFormat) != false && modelId != previous.modelConfigId)
        return json<CloudAnswerRole>("/v1/model-roles/answer",
            cloudJson.encodeToString(CloudAnswerRoleUpdate(previous.revision, modelId)), 200).also {
            if (it.revision != previous.revision + 1 || it.modelConfigId != modelId)
                throw IOException("Cloud answer role not confirmed")
        }
    }

    suspend fun getNativeMemory(): CloudNativeMemory {
        require(nativeMemoryRoles.contains("observer"))
        return json<CloudNativeMemory>("/v1/account-native-memory", expectedStatus = 200).also {
            if (it.revision < 0 || (it.enabled && it.observerModelConfigId?.matches(idFormat) != true) ||
                (it.reflectorModelConfigId != null && ("reflector" !in nativeMemoryRoles ||
                    !it.reflectorModelConfigId.matches(idFormat))) ||
                (!it.enabled && (it.observerModelConfigId != null || it.reflectorModelConfigId != null)))
                throw IOException("Invalid native cloud memory status")
        }
    }

    suspend fun changeNativeMemory(
        previous: CloudNativeMemory,
        observer: String?,
        reflector: String?,
        sourceRecall: Boolean = false
    ): CloudNativeMemoryReceipt {
        require(!sourceRecall || (accountMemoryControls && observer != null))
        val enabling = observer != null
        require("observer" in nativeMemoryRoles && previous.revision in 0 until Int.MAX_VALUE &&
            previous.enabled != enabling && observer?.matches(idFormat) != false &&
            (reflector == null || enabling && "reflector" in nativeMemoryRoles && reflector.matches(idFormat)))
        return json<CloudNativeMemoryReceipt>("/v1/account-native-memory", cloudJson.encodeToString(
            CloudNativeMemoryUpdate(previous.revision, enabling, observer, reflector, sourceRecall)), 200).also {
            if (it.revision != previous.revision + 1 || it.enabled != enabling)
                throw IOException("Native cloud memory change not confirmed")
        }
    }

    suspend fun pairDeviceModel(name: String): CloudModelRef {
        check(deviceInference)
        val payload = JsonObject(mapOf("upstreamModel" to JsonPrimitive(name)))
        val model = json<CloudModelReply>("/v1/device-models", payload.toString(), 200).model
        if (!model.valid() || !model.onDevice || model.upstreamModel != name) throw IOException("Invalid device model")
        return model
    }

    suspend fun deviceFrame(run: String, payload: JsonObject): JsonObject =
        json("/v1/runs/${pathId(run)}/inference", payload.toString(), 200, 48L * 1024 * 1024, deviceNetwork)

    suspend fun listModels(): List<CloudModelRef> {
        require(supportsByok)
        val reply = json<CloudModels>("/v1/models", expectedStatus = 200)
        return reply.models.also { models ->
            if (models.size > 64 || models.distinctBy { it.id }.size != models.size ||
                !models.all { it.valid() && it.protocol in byokProtocols }) throw IOException("Invalid cloud model list")
            supportsByokHeaders = reply.customHeadersSupported
            supportsFullOpenAiUrl = reply.fullOpenAiUrlSupported
        }
    }

    var supportsFullOpenAiUrl = false
        private set
    var supportsByokHeaders = false
        private set
    var supportsModelImport = false
        private set
    var supportsDeviceClaims = false
        private set
    var supportsCloudScheduledTaskTools = false
        private set
    var supportsCloudMemoryTools = false
        private set
    var supportsAccountMemoryOverview = false
        private set
    var supportsAccountUsage = false
        private set
    var autoTitleAvailable = false
        private set
    var supportsHostedMcp = false
        private set

    suspend fun getAccountUsageSummary(range: cn.nabr.chatwithchat.data.usage.UsageRange, tzOffsetMinutes: Int): CloudUsageSummaryDto {
        require(supportsAccountUsage && tzOffsetMinutes in -840..840)
        return json<CloudUsageSummaryDto>(
            "/v1/usage/summary?range=${range.wireKey}&tzOffsetMinutes=$tzOffsetMinutes",
            expectedStatus = 200
        )
    }

    suspend fun getAccountUsagePricing(): CloudUsagePricingDto {
        require(supportsAccountUsage)
        return json<CloudUsagePricingDto>("/v1/usage/pricing", expectedStatus = 200)
    }

    suspend fun upsertAccountUsagePricingOverride(
        modelKey: String,
        inputPer1M: Double,
        outputPer1M: Double,
        cacheReadPer1M: Double? = null,
        cacheWritePer1M: Double? = null
    ): CloudUsagePricingOverrideDto {
        require(supportsAccountUsage && modelKey.isNotBlank() && inputPer1M >= 0.0 && outputPer1M >= 0.0)
        val payload = JsonObject(
            buildMap {
                put("modelKey", JsonPrimitive(modelKey.trim().lowercase()))
                put("inputPer1M", JsonPrimitive(inputPer1M))
                put("outputPer1M", JsonPrimitive(outputPer1M))
                cacheReadPer1M?.let { put("cacheReadPer1M", JsonPrimitive(it)) }
                cacheWritePer1M?.let { put("cacheWritePer1M", JsonPrimitive(it)) }
            }
        ).toString()
        return json<CloudUsagePricingOverrideDto>(
            "/v1/usage/pricing/overrides",
            payload = payload,
            expectedStatus = 200,
            method = "PUT"
        )
    }

    suspend fun deleteAccountUsagePricingOverride(modelKey: String) {
        require(supportsAccountUsage && modelKey.isNotBlank())
        val encoded = java.net.URLEncoder.encode(modelKey.trim().lowercase(), "UTF-8").replace("+", "%20")
        json<JsonObject>(
            "/v1/usage/pricing/overrides/$encoded",
            expectedStatus = 200,
            method = "DELETE"
        )
    }

    suspend fun clearAccountUsage(expectedRevision: Int? = null): CloudUsageClearReply {
        require(supportsAccountUsage && (expectedRevision == null || expectedRevision >= 0))
        val payload = if (expectedRevision != null) {
            JsonObject(mapOf("expectedRevision" to JsonPrimitive(expectedRevision))).toString()
        } else {
            ""
        }
        return json<CloudUsageClearReply>("/v1/usage/clear", payload = payload, expectedStatus = 200)
    }

    suspend fun addModel(plan: CloudModelUploadPlan, key: String, importId: String? = null, customHeaders: String = ""): CloudModelRef {
        require(importId == null || (supportsModelImport && importId.matches(idFormat)))
        require(supportsByok && plan.valid() && validCloudProviderKey(key) && plan.protocol in byokProtocols)
        require(!plan.isFullApiUrl || supportsFullOpenAiUrl)
        val headers = requireNotNull(cloudModelHeaders(customHeaders, key)).takeIf { it.isNotEmpty() }
        require((headers == null || supportsByokHeaders) && headers?.let(::CloudHeaderConsent) == plan.headerConsent)
        val body = cloudJson.encodeToString(CloudModelUpload(plan.label, plan.baseUrl, plan.upstreamModel, key, plan.protocol, importId, headers, plan.isFullApiUrl))
        val ref = json<CloudModelReply>("/v1/models", body).model
        if (!ref.valid() || ref.label != plan.label || ref.upstreamModel != plan.upstreamModel ||
            ref.baseUrl != plan.baseUrl || ref.protocol != plan.protocol || ref.isFullApiUrl != plan.isFullApiUrl) throw IOException("Cloud model registration not confirmed")
        return ref
    }

    suspend fun rotateModel(ref: CloudModelRef, key: String): CloudModelRef {
        require(supportsByok && ref.valid() && ref.revision < Int.MAX_VALUE && validCloudProviderKey(key))
        val body = cloudJson.encodeToString(CloudModelRotate(ref.revision, key))
        val updated = json<CloudModelReply>("/v1/models/" + ref.id + "/rotate", body, 200).model
        if (!updated.valid() || updated != ref.copy(revision = ref.revision + 1))
            throw IOException("Cloud model rotation not confirmed")
        return updated
    }

    suspend fun deleteModel(ref: CloudModelRef) {
        require(supportsByok && ref.valid())
        val body = cloudJson.encodeToString(CloudModelDelete(ref.revision))
        if (!json<CloudModelDeleted>("/v1/models/" + ref.id + "/delete", body, 200).deleted)
            throw IOException("Cloud model deletion not confirmed")
    }

    private fun mcpPath(): String {
        check(supportsHostedMcp && accountScope != null && !closed)
        return "/v1/mcp"
    }

    suspend fun hostedServers(): List<HostedServer> = json<HostedServers>(mcpPath(), expectedStatus = 200).servers.also {
        check(it.all { s -> s.id.matches(idFormat) && s.revision > 0 } && it.distinctBy { s -> s.id }.size == it.size)
    }

    suspend fun hostServer(upload: HostedUpload): HostedServer =
        json<HostedReceipt>(mcpPath(), cloudJson.encodeToString(upload), 200).server

    suspend fun updateHosted(server: HostedServer, action: String) {
        require(action in setOf("enable", "disable", "refresh", "delete"))
        check(json<HostedSuccess>(mcpPath() + "/${pathId(server.id)}/$action",
            cloudJson.encodeToString(HostedAction(server.revision)), 200).ok)
    }

    suspend fun hostedTools(server: HostedServer): List<HostedTool> =
        json<HostedTools>(mcpPath() + "/${pathId(server.id)}/tools",
            cloudJson.encodeToString(HostedAction(server.revision)), 200).tools

    suspend fun invokeHosted(server: HostedServer, name: String, arguments: JsonObject): HostedResult =
        json(mcpPath() + "/${pathId(server.id)}/call",
            cloudJson.encodeToString(HostedAction(server.revision, name, arguments)), 200)

    suspend fun pendingApproval(run: String): HostedApproval? =
        json<PendingApproval>(mcpPath() + "/${pathId(run)}/approval", expectedStatus = 200).approval

    suspend fun claimDevice(prompt: ApprovalPrompt): String {
        check(supportsDeviceClaims && prompt.approval.validDeviceRequest())
        val claim = DeviceClaim(prompt.approval.id, true, true.takeIf { prompt.approval.name in legacyDeviceNames })
        val reply = json<DeviceClaimReply>(mcpPath() + "/${pathId(prompt.run)}/approval", cloudJson.encodeToString(claim), 200)
        check(reply.ok && reply.claimId.matches(deviceIdPattern))
        return reply.claimId
    }

    suspend fun decide(
        prompt: ApprovalPrompt,
        allow: Boolean,
        output: DeviceToolResult? = null,
        claimId: String? = null,
        error: String? = null
    ) {
        if (allow && supportsDeviceClaims && prompt.approval.kind == "device") requireNotNull(claimId)
        check(json<HostedSuccess>(mcpPath() + "/${pathId(prompt.run)}/approval",
            cloudJson.encodeToString(prompt.approval.decision(allow, output, claimId, error)), 200).ok)
    }

    private var automaticLegacyImport = false

    fun connectionScope(): String? = accountScope.takeIf { (supportsHostedMcp || supportsModelImport) && !closed }

    fun migrationScope(): String? = accountScope.takeIf { automaticLegacyImport && !closed }

    suspend fun importLegacy(part: LegacyPart): Boolean {
        if (accountScope == null) throw CloudChatHttpException(401)
        return json<LegacyReceipt>("/v1/legacy-import", cloudJson.encodeToString(part), 200).imported
    }

    internal fun syncScopeKey(): String = "$origin#${accountScope ?: throw IOException("No account scope")}"

    override suspend fun syncPull(after: String): AccountSyncPullReply {
        require(after.matches(Regex("0|[1-9][0-9]*")))
        return json("/v1/sync/pull?after=$after&limit=100")
    }

    override suspend fun syncPush(operations: List<AccountSyncOperation>): AccountSyncPushReply {
        require(operations.isNotEmpty() && operations.size <= 100)
        return json("/v1/sync/push", cloudJson.encodeToString(AccountSyncPushRequest(operations)), 200)
    }
    suspend fun listThreads(): List<CloudChatThread> {
        val expected = accountScope ?: throw CloudChatHttpException(401)
        val result = json<ThreadList>("/v1/threads", expectedStatus = 200)
        if (accountScope != expected || result.accountScope != expected ||
            result.threads.any { !validThread(it) } || result.threads.distinctBy { it.id }.size != result.threads.size
        ) throw IOException("Cloud thread list did not match the signed-in account")
        return result.threads
    }

    suspend fun archiveThread(thread: CloudChatThread, archived: Boolean): CloudChatThread {
        require(validThread(thread))
        val reply = json<ThreadReply>(
            "/v1/threads/${pathId(thread.id)}/archive",
            cloudJson.encodeToString(ArchiveChange(thread.revision, archived)),
            expectedStatus = 200
        ).thread
        return checkedArchiveChange(thread, archived, reply)
    }

    suspend fun exportArchive(threadIds: List<String> = emptyList()): CloudAccountArchive {
        check(accountScope != null && !closed)
        require(threadIds.size <= CLOUD_ARCHIVE_MAX_THREADS && threadIds.distinct().size == threadIds.size)
        require(threadIds.all { it.matches(idFormat) })
        val query = if (threadIds.isEmpty()) "" else "?threadIds=${threadIds.joinToString(",")}"
        return checkedCloudArchive(json("/v1/archive$query", expectedStatus = 200, maxBytes = CLOUD_ARCHIVE_MAX_BYTES.toLong()))
    }

    suspend fun previewArchive(archive: CloudAccountArchive): CloudArchiveSummary {
        val checked = checkedCloudArchive(archive)
        return json("/v1/archive/preview", archiveJson.encodeToString(checked), expectedStatus = 200, maxBytes = 4096)
    }

    suspend fun importArchive(archive: CloudAccountArchive): CloudArchiveSummary {
        val checked = checkedCloudArchive(archive)
        return json("/v1/archive/import", archiveJson.encodeToString(checked), maxBytes = 4096)
    }

    suspend fun listScheduledTasks(): List<CloudScheduledTask> {
        check(accountScope != null && !closed)
        return json<CloudScheduledTaskList>("/v1/scheduled-tasks", expectedStatus = 200).tasks
    }

    suspend fun createScheduledTask(
        threadId: String,
        prompt: String,
        schedule: String,
        timezone: String,
        enabled: Boolean = true,
        nextRunAt: String? = null,
        endAt: String? = null,
        modelConfigId: String? = null,
        mcpTools: List<String> = emptyList(),
        skillBindings: List<CloudScheduledSkillBinding> = emptyList()
    ): CloudScheduledTask {
        check(accountScope != null && !closed)
        val normalized = normalizeCloudScheduleInput(schedule, timezone)
        val effectiveNextRunAt = nextRunAt ?: normalized.nextRunAt
        if (enabled && normalized.schedule.equals("@once", ignoreCase = true)) {
            val parsed = effectiveNextRunAt?.let { runCatching { Instant.parse(it) }.getOrNull() }
                ?: throw IllegalArgumentException("单次任务必须指定有效的未来执行时间")
            require(parsed.isAfter(Instant.now())) { "请选择将来的执行时间" }
        }
        val payload = cloudScheduledTaskSelectionPayload(mcpTools, skillBindings).toMutableMap()
        val body = buildJsonObject {
            put("threadId", threadId)
            put("prompt", prompt)
            put("schedule", normalized.schedule)
            put("timezone", timezone)
            put("enabled", enabled)
            effectiveNextRunAt?.let { put("nextRunAt", it) }
            endAt?.takeIf { it.isNotBlank() }?.let { put("endAt", it.trim()) }
            modelConfigId?.let { put("modelConfigId", it) }
            payload.forEach { (key, value) -> put(key, value) }
        }
        return json<CloudScheduledTaskReply>("/v1/scheduled-tasks", body.toString(), expectedStatus = 201).task
    }

    suspend fun listTaskRecommendations(trigger: Boolean = false): CloudTaskRecommendationsResponse {
        check(accountScope != null && !closed && supportsTaskRecommendations)
        val path = if (trigger) "/v1/task-recommendations?trigger=1" else "/v1/task-recommendations"
        return json<CloudTaskRecommendationsResponse>(path, expectedStatus = 200)
    }

    suspend fun getTaskRecommendationSettings(): CloudTaskRecommendationSettings {
        check(accountScope != null && !closed && supportsTaskRecommendations)
        return json<CloudTaskRecommendationSettingsReply>("/v1/task-recommendations/settings", expectedStatus = 200).settings
    }

    suspend fun updateTaskRecommendationSettings(
        expectedRevision: Int,
        enabled: Boolean? = null,
        modelConfigId: String? = null,
        includeModelConfigId: Boolean = false,
        timezone: String? = null
    ): CloudTaskRecommendationSettings {
        check(accountScope != null && !closed && supportsTaskRecommendations && expectedRevision >= 0)
        val body = buildJsonObject {
            put("expectedRevision", expectedRevision)
            enabled?.let { put("enabled", it) }
            if (includeModelConfigId) {
                if (modelConfigId == null) put("modelConfigId", kotlinx.serialization.json.JsonNull)
                else put("modelConfigId", modelConfigId)
            }
            timezone?.takeIf { it.isNotBlank() }?.let { put("timezone", it) }
        }
        return json<CloudTaskRecommendationSettingsReply>(
            "/v1/task-recommendations/settings",
            body.toString(),
            expectedStatus = 200,
            method = "PATCH"
        ).settings
    }

    suspend fun refreshTaskRecommendations(timezone: String? = null): CloudTaskRecommendationRefreshReply {
        check(accountScope != null && !closed && supportsTaskRecommendations)
        val body = timezone?.takeIf { it.isNotBlank() }?.let {
            buildJsonObject { put("timezone", it) }.toString()
        } ?: "{}"
        return json<CloudTaskRecommendationRefreshReply>("/v1/task-recommendations/refresh", body, expectedStatus = 202)
    }

    suspend fun dismissTaskRecommendation(recommendationId: String): Boolean {
        check(accountScope != null && !closed && supportsTaskRecommendations)
        return json<CloudTaskRecommendationDismissReply>(
            "/v1/task-recommendations/${pathId(recommendationId)}/dismiss",
            "{}",
            expectedStatus = 200
        ).dismissed
    }

    suspend fun acceptTaskRecommendation(
        recommendationId: String,
        threadId: String,
        prompt: String,
        schedule: String,
        timezone: String,
        enabled: Boolean = true,
        nextRunAt: String? = null,
        endAt: String? = null,
        modelConfigId: String? = null,
        mcpTools: List<String> = emptyList(),
        skillBindings: List<CloudScheduledSkillBinding> = emptyList(),
        clientRequestId: String? = null
    ): CloudTaskRecommendationAcceptReply {
        check(accountScope != null && !closed && supportsTaskRecommendations)
        val normalized = normalizeCloudScheduleInput(schedule, timezone)
        val effectiveNextRunAt = nextRunAt ?: normalized.nextRunAt
        if (enabled && normalized.schedule.equals("@once", ignoreCase = true)) {
            val parsed = effectiveNextRunAt?.let { runCatching { Instant.parse(it) }.getOrNull() }
                ?: throw IllegalArgumentException("单次任务必须指定有效的未来执行时间")
            require(parsed.isAfter(Instant.now())) { "请选择将来的执行时间" }
        }
        val payload = cloudScheduledTaskSelectionPayload(mcpTools, skillBindings).toMutableMap()
        val body = buildJsonObject {
            put("threadId", threadId)
            put("prompt", prompt)
            put("schedule", normalized.schedule)
            put("timezone", timezone)
            put("enabled", enabled)
            effectiveNextRunAt?.let { put("nextRunAt", it) }
            endAt?.takeIf { it.isNotBlank() }?.let { put("endAt", it.trim()) }
            modelConfigId?.let { put("modelConfigId", it) }
            clientRequestId?.let { put("clientRequestId", it) }
            payload.forEach { (key, value) -> put(key, value) }
        }
        val response = json<CloudTaskRecommendationAcceptReply>(
            "/v1/task-recommendations/${pathId(recommendationId)}/accept",
            body.toString(),
            expectedStatus = 201,
            alternateExpectedStatus = 200
        )
        return response
    }

    suspend fun updateScheduledTask(task: CloudScheduledTask, patch: JsonObject): CloudScheduledTask {
        check(accountScope != null && !closed && task.revision >= 0)
        val rawSchedule = (patch["schedule"] as? JsonPrimitive)?.takeIf { it.isString }?.content
        val effectiveTimezone = (patch["timezone"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: task.timezone
        val normalized = rawSchedule?.let { normalizeCloudScheduleInput(it, effectiveTimezone) }
        val payload = buildJsonObject {
            put("expectedRevision", task.revision)
            for ((key, value) in patch) {
                if (key == "schedule" && normalized != null) {
                    put("schedule", normalized.schedule)
                } else {
                    put(key, value)
                }
            }
            if (normalized?.nextRunAt != null && "nextRunAt" !in patch) {
                put("nextRunAt", normalized.nextRunAt)
            }
        }
        return json<CloudScheduledTaskReply>("/v1/scheduled-tasks/${pathId(task.id)}", payload.toString(), expectedStatus = 200, method = "PATCH").task
    }

    suspend fun setScheduledTaskEnabled(task: CloudScheduledTask, enabled: Boolean): CloudScheduledTask {
        check(accountScope != null && !closed)
        val action = if (enabled) "enable" else "pause"
        val payload = buildJsonObject { put("expectedRevision", task.revision) }
        return json<CloudScheduledTaskReply>("/v1/scheduled-tasks/${pathId(task.id)}/$action", payload.toString(), expectedStatus = 200).task
    }

    suspend fun runScheduledTask(task: CloudScheduledTask): CloudScheduledTask {
        check(accountScope != null && !closed)
        val payload = buildJsonObject { put("expectedRevision", task.revision) }
        return json<CloudScheduledTaskReply>("/v1/scheduled-tasks/${pathId(task.id)}/run", payload.toString(), expectedStatus = 202).task
    }

    suspend fun listScheduledTaskRuns(task: CloudScheduledTask): List<CloudScheduledTaskExecution> =
        json<CloudScheduledTaskExecutionList>("/v1/scheduled-tasks/${pathId(task.id)}/runs", expectedStatus = 200).executions

    suspend fun deleteScheduledTask(task: CloudScheduledTask): Boolean {
        check(accountScope != null && !closed)
        val payload = buildJsonObject { put("expectedRevision", task.revision) }
        return json<DeleteReply>("/v1/scheduled-tasks/${pathId(task.id)}", payload.toString(), expectedStatus = 200, method = "DELETE").deleted
    }

    suspend fun createThread(title: String, temporary: Boolean = false): CloudChatThread {
        require(!temporary || accountMemoryControls)
        val atomic = temporary && atomicTemporaryThreads
        val created = json<ThreadReply>("/v1/threads", cloudJson.encodeToString(NewThread(title, atomic))).thread
        if (atomic && !created.temporary) throw IOException("Temporary conversation not confirmed")
        return if (temporary && !atomic) changeMemory(created, false) else created
    }

    suspend fun renameThread(thread: CloudChatThread, title: String): CloudChatThread {
        val normalized = title.trim()
        require(
            renameAvailable && validThread(thread) && !thread.archived &&
                normalized.isNotEmpty() && normalized.length <= 120 && '\u0000' !in normalized &&
                Charsets.UTF_8.newEncoder().canEncode(normalized)
        )
        val payload = cloudJson.encodeToString(TitleChange(thread.revision, normalized))
        val updated = json<ThreadReply>("/v1/threads/${pathId(thread.id)}/title", payload, expectedStatus = 200).thread
        return checkedTitleChange(thread, normalized, updated)
    }

    suspend fun attachments(id: String): JsonArray {
        check(richTurns)
        return json("/v1/runs/${pathId(id)}/attachments", expectedStatus = 200, maxBytes = 7 * 1024 * 1024L +
            (attachmentLimits?.maxFiles ?: 0) * 34_000L)
    }

    suspend fun beginAttachment(metadata: JsonObject): String {
        check(attachmentLimits != null)
        val response = json<JsonObject>("/v1/attachments", metadata.toString(), expectedStatus = 201, maxBytes = 1024)
        return (response["id"] as? JsonPrimitive)?.content?.takeIf { idFormat.matches(it) }
            ?: throw IOException("Invalid attachment receipt")
    }

    suspend fun appendAttachment(id: String, offset: Int, bytes: ByteArray) {
        require(offset >= 0 && bytes.size in 1..checkNotNull(attachmentLimits).chunkBytes)
        val upload = request("/v1/attachments/${pathId(id)}/chunks/$offset")
            .header("Origin", origin)
            .post(bytes.toRequestBody("application/octet-stream".toMediaType()))
            .build()
        execute(upload) { response, _ ->
            val source = response.body.source()
            if (response.code != 200 || source.request(1025)) throw IOException("Invalid chunk receipt")
            val reply = cloudJson.decodeFromString<JsonObject>(source.readUtf8())
            if ((reply["received"] as? JsonPrimitive)?.content?.toIntOrNull() != offset + bytes.size) {
                throw IOException("Invalid chunk offset")
            }
        }
    }

    suspend fun discardAttachment(id: String) {
        json<JsonObject>("/v1/attachments/${pathId(id)}/discard", "{}", expectedStatus = 200, maxBytes = 1024)
    }

    suspend fun readAttachment(id: String, text: Boolean, size: Int, output: java.io.OutputStream) {
        val kind = if (text) "text" else "content"
        require(size in 1..(if (text) 32 else 256) * 1024 * 1024)
        val download = request("/v1/attachments/${pathId(id)}/$kind").build()
        execute(download) { response, active ->
            if (response.code != 200 || response.body.contentLength() != size.toLong()) throw IOException("Invalid file length")
            val source = response.body.source()
            val buffer = ByteArray(64 * 1024)
            var remaining = size
            while (remaining > 0) {
                if (!active() || closed) throw IOException("Download cancelled")
                val count = source.read(buffer, 0, minOf(remaining, buffer.size))
                if (count < 1) throw IOException("Incomplete file")
                output.write(buffer, 0, count)
                remaining -= count
            }
        }
    }

    suspend fun compactContext(thread: CloudChatThread, modelId: String, operation: String? = null): Int {
        check(contextCheckpoints && !thread.archived && modelId.matches(idFormat))
        val request = CloudCompactRequest(thread.revision, modelId, operation)
        val receipt = json<CloudCompactReceipt>(
            "/v1/threads/${pathId(thread.id)}/compact", cloudJson.encodeToString(request), 200
        )
        return receipt.checkedCount(thread, modelId)
    }

    suspend fun accountSkillLibrary(upload: JsonObject? = null): JsonObject = skillRequest("", upload)

    suspend fun accountSkillPackage(id: String): JsonObject = skillRequest("/${pathId(id)}", null)

    suspend fun revokeAccountSkill(id: String, request: JsonObject): JsonObject =
        skillRequest("/${pathId(id)}/revoke", request)

    suspend fun accountSkillVersions(threadId: String): JsonObject = skillRequest("/threads/${pathId(threadId)}/state", null)

    suspend fun accountSkillSession(threadId: String, request: JsonObject? = null): JsonObject =
        skillRequest("/threads/${pathId(threadId)}", request)

    private suspend fun skillRequest(suffix: String, payload: JsonObject?): JsonObject {
        val expected = checkNotNull(accountScope)
        check(supportsAccountSkills && !closed)
        val response = json<JsonObject>("/v1/skills$suffix", payload?.toString(), expectedStatus = 200)
        check(!closed && accountScope == expected)
        return response
    }

    suspend fun threadRevision(id: String): Int = json<ThreadRevision>("/v1/threads/${pathId(id)}/versions").revision

    suspend fun changeVersion(thread: CloudChatThread, runId: String, targetId: String?, text: String?, thoughts: String?) {
        check(turnVersions && !thread.archived && (targetId == null) != (text == null))
        val change = VersionChange(thread.revision, pathId(runId), targetId?.let(::pathId), text, thoughts)
        val receipt = json<ThreadRevision>("/v1/threads/${pathId(thread.id)}/versions", cloudJson.encodeToString(change), 200)
        if (receipt.revision != thread.revision + 1) throw IOException("Invalid version receipt")
    }

    suspend fun branch(thread: CloudChatThread, run: CloudChatRun, inclusive: Boolean): CloudChatThread {
        check(richTurns && !thread.archived)
        val request = BranchRequest(thread.revision, pathId(run.id), inclusive)
        val copy = json<ThreadReply>("/v1/threads/${pathId(thread.id)}/branches", cloudJson.encodeToString(request), 201).thread
        if (!validThread(copy) || copy.archived || copy.id == thread.id || copy.temporary != thread.temporary) {
            throw IOException("Invalid branch")
        }
        return copy
    }

    suspend fun getThread(id: String): CloudChatSnapshot {
        val result = json<CloudChatSnapshot>("/v1/threads/" + pathId(id), maxBytes = if (richTurns) 16 * 1024 * 1024L else SNAPSHOT_LIMIT)
        if (result.thread.id != id || !validThread(result.thread) ||
            result.runs.any { !it.id.matches(idFormat) || !it.clientTurnId.matches(serverClientTurnFormat) || it.lastSeq < 0 } ||
            result.runs.distinctBy { it.id }.size != result.runs.size
        ) throw IOException("Cloud thread snapshot did not match")
        return result
    }

    /** An explicit caller opt-in/out, against the last server-confirmed thread. */
    suspend fun changeMemory(thread: CloudChatThread, enabled: Boolean): CloudChatThread {
        require(!thread.archived && thread.memoryEnabled != null && thread.revision >= 0)
        val payload = cloudJson.encodeToString(MemoryChange(thread.revision, enabled))
        val result = json<ThreadReply>("/v1/threads/" + pathId(thread.id) + "/memory", payload, expectedStatus = 200)
        return checkedMemoryChange(thread, enabled, result.thread)
    }

    suspend fun listMemorySources(threadId: String, expectedRevision: Int): List<CloudChatSourceRef> {
        require(expectedRevision >= 0)
        val refs = json<SourceList>("/v1/threads/" + pathId(threadId) +
            "/memory-sources?expectedRevision=" + expectedRevision, expectedStatus = 200).sources
        if (refs.size > 12 || refs.any { !it.validFor(threadId) } ||
            refs.distinctBy { Triple(it.threadId, it.runId, it.role) }.size != refs.size
        ) throw IOException("Invalid cloud source list")
        return refs
    }

    suspend fun getMemorySource(threadId: String, expectedRevision: Int, ref: CloudChatSourceRef): CloudChatSourceQuote {
        require(expectedRevision >= 0 && ref.validFor(threadId))
        val reply = json<CloudChatSourceQuote>("/v1/threads/" + pathId(threadId) + "/memory-source",
            cloudJson.encodeToString(SourcePick(expectedRevision, ref.threadId, ref.revision, ref.runId, ref.role)), 200)
        if (reply.source != ref || reply.text.toByteArray(Charsets.UTF_8).size !in 1..16384 ||
            !Charsets.UTF_8.newEncoder().canEncode(reply.text)
        ) throw IOException("Cloud quote did not match the verified source")
        return reply
    }

    suspend fun getMemorySelection(threadId: String): CloudMemorySelection? {
        val reply = json<SelectionRead>("/v1/threads/" + pathId(threadId) + "/memory-selection", expectedStatus = 200)
        if (reply.selection?.validFor(threadId) == false) throw IOException("Invalid cloud memory selection")
        return reply.selection
    }

    suspend fun grantMemorySelection(threadId: String, expectedRevision: Int, ref: CloudChatSourceRef): CloudMemorySelection {
        require(expectedRevision >= 0 && ref.validFor(threadId))
        val reply = json<GrantReply>("/v1/threads/" + pathId(threadId) + "/memory-selection",
            cloudJson.encodeToString(SelectionPick(expectedRevision, ref.threadId, ref.revision)), 200)
        val selected = CloudMemorySelection(reply.grantId, ref.threadId)
        if (!selected.validFor(threadId)) throw IOException("Invalid cloud memory grant acknowledgement")
        return selected
    }

    suspend fun revokeMemorySelection(threadId: String, selection: CloudMemorySelection) {
        require(selection.validFor(threadId))
        val reply = json<GrantRevoked>("/v1/threads/" + pathId(threadId) + "/memory-selection/revoke",
            cloudJson.encodeToString(GrantRevoke(selection.grantId)), 200)
        if (!reply.revoked) throw IOException("Invalid cloud memory revocation acknowledgement")
    }

    suspend fun askMemoryContinuation(threadId: String, expectedRevision: Int,
                                      selection: CloudMemorySelection, question: String): CloudMemoryQuestionAnswer {
        require(expectedRevision >= 0 && selection.validFor(threadId) && validSourceQuestion(question))
        val reply = json<CloudMemoryQuestionAnswer>("/v1/threads/" + pathId(threadId) + "/memory-question",
            cloudJson.encodeToString(GrantQuestion(expectedRevision, selection.grantId, question.trim())), 200)
        if (reply.grantId != selection.grantId || reply.answer.isBlank() ||
            reply.answer.toByteArray(Charsets.UTF_8).size > 16384 || !Charsets.UTF_8.newEncoder().canEncode(reply.answer) ||
            reply.source?.let { !it.validFor(threadId) || it.threadId != selection.sourceThreadId || it.role != "user" } == true
        ) throw IOException("Cloud answer did not match the granted source")
        return reply
    }

    suspend fun deleteThread(thread: CloudChatThread) {
        require(validThread(thread))
        val reply = json<DeleteReply>("/v1/threads/" + pathId(thread.id) + "/delete",
            cloudJson.encodeToString(DeleteThread(thread.revision)), 200)
        if (!reply.deleted) throw IOException("Invalid cloud deletion acknowledgement")
    }

    /** Caller owns this immutable draft; never generate a replacement ID or revision on a failed attempt. */
    suspend fun createRun(threadId: String, draft: CloudChatDraft): CloudChatStart {
        require(draft.clientTurnId.matches(idFormat) && draft.expectedRevision >= 0)
        require(draft.modelConfigIds?.isNotEmpty() != true || supportsByok)
        require(draft.modelConfigIds?.all { it.matches(idFormat) } != false)
        require(draft.modelConfigIds?.distinct()?.size == draft.modelConfigIds?.size)
        require(if (supportsByok) draft.modelConfigIds?.isNotEmpty() == true || draft.modelConfigId?.matches(idFormat) ?: answerRoleAvailable
            else draft.modelConfigIds == null && draft.modelConfigId == null)
        require(draft.sourceRunId?.matches(idFormat) != false)
        require(draft.context == null || richTurns)
        val payload = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            requireNotNull(encodeCloudRunDraft(draft, runInputMaxUtf8Bytes))
        }
        val reply = json<CloudChatStart>("/v1/threads/" + pathId(threadId) + "/runs",
            payload, expectedStatus = 202)
        if (supportsByok && reply.acceptedRuns.any { it.modelConfigId?.matches(idFormat) != true })
            throw IOException("Cloud answer did not acknowledge a valid model")
        return checkedCloudStart(draft, reply)
    }

    suspend fun cancelRun(id: String): CloudChatRun {
        val result = json<RunReply>("/v1/runs/" + pathId(id) + "/cancel", "").run
        if (result.id != id) throw IOException("Cloud cancel acknowledgement did not match")
        return result
    }

    suspend fun followRun(id: String, after: Int, onEvent: (CloudChatEvent) -> Unit) {
        require(after >= 0) { "Invalid cloud cursor" }
        val request = request("/v1/runs/" + pathId(id) + "/events")
            .header("Accept", "text/event-stream")
            .header("Last-Event-ID", after.toString())
            .build()
        execute(request) { response, active ->
            if (response.body.contentType()?.let { it.type == "text" && it.subtype == "event-stream" } != true) {
                throw IOException("Invalid cloud stream")
            }
            readCloudChatEvents(response.body.source(), id, after) { event ->
                if (active()) onEvent(event)
            }
        }
    }

    private fun request(path: String): Request.Builder {
        if (closed) throw CloudChatHttpException(401)
        return Request.Builder().url(origin + path).apply {
            accountScope?.let { header("X-CWC-Account-Scope", it) }
        }
    }

    private suspend inline fun <reified T> json(
        path: String, payload: String? = null, expectedStatus: Int? = null, maxBytes: Long = SNAPSHOT_LIMIT,
        client: OkHttpClient = network, method: String? = null, alternateExpectedStatus: Int? = null
    ): T {
        val builder = request(path).header("Accept", "application/json")
        if (path == "/api/auth/sign-in/email" && supportsDeviceSessions) {
            android.os.Build.MODEL?.takeIf { it.matches(Regex("[A-Za-z0-9 ._+-]{1,60}")) }?.let {
                builder.header("User-Agent", "CWC-Android/1 ($it)")
            }
        }
        val effectiveMethod = method ?: if (payload != null) "POST" else "GET"
        if (effectiveMethod != "GET") {
            builder.header("Origin", origin)
            val body = payload?.toRequestBody("application/json".toMediaType())
            builder.method(effectiveMethod, body)
        }
        return execute(builder.build(), client) { response, _ ->
            if (expectedStatus != null && response.code != expectedStatus &&
                (alternateExpectedStatus == null || response.code != alternateExpectedStatus)
            ) throw IOException("Unexpected cloud response status")
            val source = response.body.source()
            if (source.request(maxBytes + 1)) throw IOException("Cloud response too large")
            cloudJson.decodeFromString<T>(source.readUtf8())
        }
    }

    private suspend fun <T> execute(request: Request, client: OkHttpClient = network, read: (Response, () -> Boolean) -> T): T =
        suspendCancellableCoroutine { continuation ->
            val call = client.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (continuation.isActive) {
                        continuation.resumeWithException(
                            if (e is SSLHandshakeException || e is SSLPeerUnverifiedException) CloudChatTlsException()
                            else IOException("Cloud connection failed")
                        )
                    }
                }

                override fun onResponse(call: Call, response: Response) {
                    try {
                        val result = response.use {
                            if (!it.isSuccessful) throw cloudHttpFailure(it)
                            read(it) { continuation.isActive }
                        }
                        if (continuation.isActive) continuation.resume(result)
                    } catch (error: Exception) {
                        if (continuation.isActive) {
                            continuation.resumeWithException(
                                if (error is CloudChatHttpException) error
                                else IOException("Cloud response interrupted")
                            )
                        }
                    }
                }
            })
        }

    companion object {
        private val inviteFormat = Regex("[A-Za-z0-9_-]{32,128}")
        private val bootstrapEtagPattern = Regex("\"[0-9a-f]{16,64}\"")

        private fun registrationOffer(mode: AuthMode): CloudRegistrationOffer? {
            if (mode.mode != "account" || mode.accountAuth != DEVICE_AUTH_V1) return null
            return when (mode.registration) {
                "open" -> CloudRegistrationOffer.Open
                "invite" -> CloudRegistrationOffer.Invite
                else -> null
            }
        }

        suspend fun readRegistrationOffer(profile: MainCloudProfile): CloudRegistrationOffer? {
            require(profile.trust == null || profile.trust.isValidFor(profile.origin))
            val client = CloudChatClient(profile.origin, profile.trust)
            return try { registrationOffer(client.json<AuthMode>("/auth-mode")) }
            finally { client.clearSession() }
        }

        suspend fun registerAccount(
            profile: MainCloudProfile,
            name: String,
            address: String,
            password: String,
            inviteCode: String?,
            expectedOffer: CloudRegistrationOffer
        ): CloudChatClient {
            require(profile.trust == null || profile.trust.isValidFor(profile.origin))
            val email = address.trim().lowercase(java.util.Locale.ROOT)
            val display = name.trim()
            require(display.length in 1..80 && display.none(Char::isISOControl) &&
                email.length in 3..254 && email.count { it == '@' } == 1 &&
                email.none { it.isWhitespace() || it.isISOControl() } &&
                password.length in 8..128 && 0.toChar() !in password &&
                Charsets.UTF_8.newEncoder().canEncode(display + email + password))
            require(if (expectedOffer == CloudRegistrationOffer.Invite) inviteFormat.matches(inviteCode.orEmpty())
                else inviteCode == null)
            val client = CloudChatClient(profile.origin, profile.trust)
            try {
                val actual = registrationOffer(client.json<AuthMode>("/auth-mode"))
                if (actual != expectedOffer) throw IOException("Cloud registration offer changed")
                val payload = cloudJson.encodeToString(AccountSignup(display, email, password, inviteCode))
                if (!client.json<AuthReply>("/api/auth/sign-up/email", payload).ok)
                    throw IOException("Cloud registration not confirmed")
            } finally {
                client.clearSession()
            }
            // A successful registration does not grant a device session itself.
            return signInAccount(email, password, profile.origin, profile.trust, profile.trust?.fingerprint)
        }

        suspend fun resumeAccount(profile: MainCloudProfile, saved: MainCloudSavedSession): CloudChatClient =
            resumeAccountWithBootstrap(profile, saved, ifNoneMatch = null).first

        suspend fun resumeAccountWithBootstrap(
            profile: MainCloudProfile,
            saved: MainCloudSavedSession,
            ifNoneMatch: String? = null
        ): Pair<CloudChatClient, CloudBootstrapFetch?> {
            require(saved.accountScope.matches(cloudAccountScopePattern))
            require(profile.trust == null || profile.trust.isValidFor(profile.origin))
            val client = CloudChatClient(profile.origin, profile.trust)
            var connected = false
            try {
                // Probe without a bearer; do not send a saved session to an instance
                // that does not explicitly offer this cookie contract.
                val mode = try { client.json<AuthMode>("/auth-mode") }
                    catch (_: CloudChatHttpException) { throw IOException("Cannot verify device session protocol") }
                if (mode.mode != "account" || mode.accountAuth != DEVICE_AUTH_V1)
                    throw IOException("Device session protocol unavailable")
                client.takeCapabilities(mode)
                client.accountScope = saved.accountScope
                client.session.seedDeviceCookie(saved.cookie)
                if (client.supportsBootstrap) {
                    val bootstrap = client.fetchBootstrap(ifNoneMatch)
                    connected = true
                    return client to bootstrap
                }
                if (client.verifyAccount() != saved.accountScope) throw CloudSessionRejected()
                connected = true
                return client to null
            } finally {
                if (!connected) client.clearSession()
            }
        }

        suspend fun signInPrivateAccount(
            email: String, password: String, trust: CloudChatTlsTrust, expectedFingerprint: String
        ): CloudChatClient {
            require(email.matches(fixtureEmail) && password.length in 16..100) {
                "Invalid synthetic account credentials"
            }
            if (!trust.isLegacyLoopbackLeaf) throw CloudChatTlsException()
            return signInAccount(email, password, CloudChatOrigin.parse(PRIVATE_ACCOUNT_ORIGIN), trust, expectedFingerprint)
        }

        suspend fun signInAccount(
            email: String, password: String, origin: CloudChatOrigin,
            trust: CloudChatTlsTrust? = null, expectedFingerprint: String? = null
        ): CloudChatClient {
            require(email.length in 3..254 && email.count { it == '@' } == 1 &&
                email.none { it.isWhitespace() || it.isISOControl() } &&
                email.substringBefore('@').isNotEmpty() && email.substringAfter('@').isNotEmpty() &&
                password.isNotEmpty() && password.length <= 1024 && 0.toChar() !in password &&
                Charsets.UTF_8.newEncoder().canEncode(email) && Charsets.UTF_8.newEncoder().canEncode(password)) {
                "Invalid cloud account credentials"
            }
            if ((trust == null) != (expectedFingerprint == null) ||
                (trust != null && !trust.matchesFingerprint(checkNotNull(expectedFingerprint)))) {
                throw CloudChatTlsException()
            }
            val client = CloudChatClient(origin, trust)
            var connected = false
            try {
                val mode = client.json<AuthMode>("/auth-mode")
                if (mode.mode != "account") {
                    throw IOException("Cloud chat account mode is unavailable")
                }
                client.takeCapabilities(mode)
                val address = if (client.supportsDeviceSessions) email.trim().lowercase(java.util.Locale.ROOT) else email
                val login = cloudJson.encodeToString(AccountLogin(address, password))
                if (!client.json<AuthReply>("/api/auth/sign-in/email", login).ok) {
                    throw IOException("Cloud sign-in failed")
                }
                val scope = if (client.supportsDeviceSessions) client.verifyAccount()
                    else client.json<ThreadList>("/v1/threads").accountScope
                if (scope == null || !scope.matches(cloudAccountScopePattern)) {
                    throw IOException("Invalid cloud account scope")
                }
                client.accountScope = scope
                connected = true
                return client
            } finally {
                if (!connected) client.clearSession()
            }
        }

        private val baseNetwork = OkHttpClient.Builder()
            .proxy(Proxy.NO_PROXY)
            .followRedirects(false)
            .followSslRedirects(false)
            .retryOnConnectionFailure(false)
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(35, TimeUnit.SECONDS)
            .writeTimeout(10, TimeUnit.SECONDS)
            .build()
    }
}

internal fun checkedArchiveChange(
    before: CloudChatThread,
    archived: Boolean,
    after: CloudChatThread
): CloudChatThread {
    val expectedRevision = before.revision + if (before.archived == archived) 0 else 1
    if (!validThread(before) || !validThread(after) || after.id != before.id ||
        after.archived != archived || after.revision != expectedRevision ||
        after.title != before.title || after.temporary != before.temporary
    ) throw IOException("Invalid cloud archive acknowledgement")
    return after
}

internal fun checkedTitleChange(
    before: CloudChatThread,
    expectedTitle: String,
    after: CloudChatThread
): CloudChatThread {
    val normalized = expectedTitle.trim()
    if (!validThread(before) || before.archived || normalized.isEmpty() || normalized.length > 120 ||
        !validThread(after) || after.id != before.id || after.title != normalized ||
        after.revision != before.revision + 1 || after.archived != before.archived ||
        after.temporary != before.temporary
    ) throw IOException("Invalid cloud title update")
    return after
}

internal fun readCloudChatEvents(
    source: BufferedSource,
    runId: String,
    after: Int,
    emit: (CloudChatEvent) -> Unit
) {
    var cursor = after
    var frameSize = 0L
    var wireId: Int? = null
    val data = ArrayList<String>()
    while (!source.exhausted()) {
        val line = source.readUtf8LineStrict(FRAME_LIMIT)
        if (line.isEmpty()) {
            if (data.isNotEmpty()) {
                val msg = cloudJson.decodeFromString<CloudChatEvent>(data.joinToString("\n"))
                if (wireId != msg.seq ||
                    msg.runId != runId ||
                    msg.seq != cursor + 1 ||
                    msg.type !in cloudEventTypes
                ) {
                    throw IOException("Invalid cloud stream event")
                }
                cursor = msg.seq
                emit(msg)
            }
            data.clear()
            wireId = null
            frameSize = 0
        } else {
            frameSize += line.length + 1L
            if (frameSize > FRAME_LIMIT) throw IOException("Cloud stream event too large")
            if (line.startsWith("data:")) data.add(line.substring(5).removePrefix(" "))
            if (line.startsWith("id:")) wireId = line.substring(3).trim().toIntOrNull()
        }
    }
    if (data.isNotEmpty()) throw IOException("Incomplete cloud stream event")
}
