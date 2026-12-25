package cn.nabr.chatwithchat.presentation.ui.chat

import cn.nabr.chatwithchat.data.cloud.*
import cn.nabr.chatwithchat.data.database.dao.AccountSyncDao
import cn.nabr.chatwithchat.data.cloud.AccountSyncLocalRecorder
import cn.nabr.chatwithchat.data.database.entity.AccountSyncMaterializationIssue
import cn.nabr.chatwithchat.data.database.entity.PlatformV2
import cn.nabr.chatwithchat.data.model.ReasoningMode
import cn.nabr.chatwithchat.data.textskill.PendingTextSkillSelection
import cn.nabr.chatwithchat.data.textskill.TextSkillPackageRepository
import cn.nabr.chatwithchat.data.textskill.TextSkillSelectionScope
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import java.io.IOException
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

private val defaultCloudOrigin = CloudChatOrigin.parse("https://127.0.0.1:8787")
private val cloudCacheJson = Json { ignoreUnknownKeys = true }

class CloudScheduledTaskAccountUnavailable : IOException("cloud_account_unavailable")

internal data class CloudScheduledSkillOption(val binding: CloudScheduledSkillBinding, val label: String)
internal data class CloudScheduledMcpOption(val ref: String, val label: String, val revision: Int)
internal data class CloudScheduledTaskCapabilities(
    val skills: List<CloudScheduledSkillOption>,
    val tools: List<CloudScheduledMcpOption>
)

internal fun cloudScheduledSkillOptions(skillSession: AccountSkillSession): List<CloudScheduledSkillOption> {
    skillSession.library.checked()
    return skillSession.bindings.mapNotNull { binding ->
        if (!binding.enabled || binding.id == "device") return@mapNotNull null
        val grant = skillSession.library.packages.singleOrNull { it.id == binding.id && it.digest == binding.digest }
            ?: return@mapNotNull null
        val variant = grant.variants.getOrNull(binding.index) ?: return@mapNotNull null
        if (variant.dependencies.any { it !in setOf("mcp") }) return@mapNotNull null
        CloudScheduledSkillOption(
            CloudScheduledSkillBinding(binding.id, binding.digest, binding.index, true),
            "${grant.title} · ${variant.name}"
        )
    }
}

internal suspend fun <C : Any, T> checkedCloudAccountCall(
    expectedEpoch: Long,
    expectedClient: C,
    currentEpoch: () -> Long,
    currentClient: () -> C?,
    connected: () -> Boolean,
    request: suspend (C) -> T
): T {
    fun isCurrent() = currentEpoch() == expectedEpoch && currentClient() === expectedClient && connected()
    if (!isCurrent()) throw CloudScheduledTaskAccountUnavailable()
    val result = try {
        request(expectedClient)
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (failure: Exception) {
        if (!isCurrent()) throw CloudScheduledTaskAccountUnavailable()
        throw failure
    }
    if (!isCurrent()) throw CloudScheduledTaskAccountUnavailable()
    return result
}

internal data class MainCloudSyncConflict(
    val opId: String,
    val resourceType: String,
    val resourceId: String,
    val reason: String,
    val operation: String,
    val remoteRevision: Int? = null
)

internal data class MainCloudState(
    val selected: Boolean = false,
    val homeDirect: Boolean = false,
    val needsLogin: Boolean = false,
    val pendingInput: String? = null,
    val rejectedInput: String? = null,
    val connected: Boolean = false,
    val cacheHydrated: Boolean = false,
    val threadLoading: Boolean = false,
    val accountEmail: String? = null,
    val accountName: String? = null,
    val avatarEditable: Boolean = false,
    val avatarPng: ByteArray? = null,
    val avatarSaving: Boolean = false,
    val profileEditable: Boolean = false,
    val passwordChangeAvailable: Boolean = false,
    val restorePending: Boolean = false,
    val accountEpoch: Long = 0,
    val registrationOffer: CloudRegistrationOffer? = null,
    val devicesAvailable: Boolean = false,
    val devices: List<CloudDeviceInfo>? = null,
    val byok: Boolean = false,
    val richTurns: Boolean = false,
    val turnVersions: Boolean = false,
    val deviceInference: Boolean = false,
    val contextCheckpoints: Boolean = false,
    val deviceCompaction: Boolean = false,
    val cloudReasoning: Map<String, ReasoningMode> = emptyMap(),
    val initialSkills: List<PendingTextSkillSelection> = emptyList(),
    val accountSkillsAvailable: Boolean = false,
    val cloudScheduledTaskTools: Boolean = false,
    val skillLibrary: AccountSkillLibrary? = null,
    val skillSyncFailed: Boolean = false,
    val byokProtocols: Set<String> = emptySet(),
    val supportsByokHeaders: Boolean = false,
    val supportsFullOpenAiUrl: Boolean = false,
    val cloudModels: List<CloudModelRef> = emptyList(),
    val cloudModelId: String? = null,
    val selectedCloudModelIds: List<String> = emptyList(),
    val answerRoleAvailable: Boolean = false,
    val answerRole: CloudAnswerRole? = null,
    val nativeMemoryRoles: Set<String> = emptySet(),
    val nativeMemory: CloudNativeMemory? = null,
    val autoSyncPlatformUids: Set<String> = emptySet(),
    val autoSyncOptOutPlatformUids: Set<String> = emptySet(),
    val origin: String = defaultCloudOrigin.canonical,
    val privateTrust: Boolean = false,
    val profileInvalid: Boolean = false,
    val restoredProfile: Boolean = false,
    val memoryAvailable: Boolean? = null,
    val deleteAvailable: Boolean? = null,
    val renameAvailable: Boolean = false,
    val continuationAvailable: Boolean? = null,
    val runInputMaxUtf8Bytes: Int? = null,
    val accountRecallAvailable: Boolean = false,
    val accountMemoryControls: Boolean = false,
    val accountRecall: CloudAccountRecall? = null,
    val profileRevision: Long = 0,
    val busy: Boolean = false,
    val generating: Boolean = false,
    val conversation: Boolean = false,
    val conversationId: String? = null,
    val conversationTitle: String? = null,
    val threads: List<CloudChatThread> = emptyList(),
    val threadsLoaded: Boolean = false,
    val archived: Boolean = false,
    val peerRunActive: Boolean = false,
    val snapshotFresh: Boolean = false,
    val createUnconfirmed: Boolean = false,
    val deleteUnconfirmed: Boolean = false,
    val continuationOpen: Boolean = false,
    val sourceRefs: List<CloudChatSourceRef>? = null,
    val sourceQuote: CloudChatSourceQuote? = null,
    val selectionKnown: Boolean = false,
    val memorySelection: CloudMemorySelection? = null,
    val continuationAnswer: CloudMemoryQuestionAnswer? = null,
    val continuationQuote: CloudChatSourceQuote? = null,
    val memoryEnabled: Boolean? = null,
    val temporary: Boolean = false,
    val unresolved: Boolean = false,
    val legacyPending: Boolean = false,
    val legacyRetrying: Boolean = false,
    val legacyProgress: LegacyProgress? = null,
    val note: String = "",
    val runs: List<CloudChatRun> = emptyList(),
    val syncConflicts: List<MainCloudSyncConflict> = emptyList(),
    val syncMaterializationIssues: List<AccountSyncMaterializationIssue> = emptyList(),
    val syncProblemsBusy: Boolean = false,
) {
    val cloudHome: Boolean get() = !homeDirect && (connected || restorePending || needsLogin || cacheHydrated)
    val isRevalidatingCache: Boolean get() = cacheHydrated && !connected && busy
    val isOfflineCached: Boolean get() = cacheHydrated && !connected && !busy && restorePending
    val canStartCloud: Boolean get() = connected && cloudModelReady && !busy && !unresolved &&
        !createUnconfirmed && !deleteUnconfirmed
    val displayedCloudModelId: String? get() = cloudModelId ?: answerRole?.modelConfigId
    val cloudModelReady: Boolean get() {
        if (!byok) return true
        val selectedIds = selectedCloudModelIds.ifEmpty { listOfNotNull(displayedCloudModelId) }
        return selectedIds.isNotEmpty() && selectedIds.all { id -> cloudModels.any { it.id == id } }
    }
    val allowsContinuation: Boolean get() = memoryAvailable != false && continuationAvailable != false
    val composerContinuation: CloudMemorySelection? get() =
        memorySelection?.takeIf { selected && connected && conversation && conversationId != null &&
            selectionKnown && allowsContinuation && continuationOpen && memoryEnabled == true &&
            snapshotFresh && !busy && !unresolved && !archived && !peerRunActive && !deleteUnconfirmed }
}

internal class CloudModelUploadConsent internal constructor(
    val plan: CloudModelUploadPlan,
    val origin: String,
    internal val epoch: Long
)

internal class AccountRecallConfirmation internal constructor(
    val previous: CloudAccountRecall, val operationEpoch: Long
)

internal class CloudMemoryEnableConfirmation(
    val threadId: String, val revision: Int, val operationEpoch: Long, val profileRevision: Long
)

internal fun matchesCloudMemoryEnable(
    confirmation: CloudMemoryEnableConfirmation,
    thread: CloudChatThread,
    operationEpoch: Long,
    profileRevision: Long
): Boolean = confirmation.threadId == thread.id &&
    confirmation.revision == thread.revision &&
    confirmation.operationEpoch == operationEpoch &&
    confirmation.profileRevision == profileRevision && thread.memoryEnabled == false
private val remoteUuid = Regex("[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}")
private val active = setOf("queued","running")
private val statuses = active + setOf("succeeded","failed","cancelled","interrupted")
internal fun checkedMainCloudSnapshot(id:String, before:CloudChatThread?, snapshot:CloudChatSnapshot):CloudChatSnapshot {
    val t=snapshot.thread
    if(t.id!=id || t.revision<0 || t.title.isBlank() ||
        (before?.id==id && t.revision<before.revision) ||
        snapshot.runs.distinctBy{it.id}.size!=snapshot.runs.size ||
        snapshot.runs.any{!it.id.matches(remoteUuid)||it.status !in (statuses + "failed")||it.lastSeq<1})
        throw IOException("Invalid or stale cloud snapshot")
    return snapshot
}
internal fun cloudRunMemoryLabel(run: CloudChatRun, memoryAvailable: Boolean?): String? {
    if (run.accountMemoryUsed == true) {
        return "本轮已提供账号记忆".takeIf { run.status == "succeeded" }
    }
    if (memoryAvailable == false) return null
    return when (run.memoryState) {
        "partial" -> "本轮上下文已按模型窗口节选"
        "degraded" -> "记忆整理暂不可用，本轮优先使用近期原文"
        else -> null
    }
}

internal fun supportsMainCloudDraft(text:String,hasAttachments:Boolean,hasTextSkills:Boolean,maxUtf8Bytes:Int?=null):Boolean =
    !hasAttachments && !hasTextSkills && '\u0000' !in text && cloudRunInputFits(text.trim(),maxUtf8Bytes)
internal inline fun routeMainComposer(cloudSelected:Boolean,text:String,hasAttachments:Boolean,hasTextSkills:Boolean,
    direct:()->Unit,cloud:(String)->Unit,blockedCloud:()->Unit,maxUtf8Bytes:Int?=null) {
    if(!cloudSelected) direct()
    else if(supportsMainCloudDraft(text,hasAttachments,hasTextSkills,maxUtf8Bytes)) cloud(text)
    else blockedCloud()
}

/** Explicit second composer action. It is deliberately not part of routeMainComposer. */
internal fun submitScopedComposerDraft(
    state: MainCloudState, displayedThreadId: String, displayedGrant: CloudMemorySelection,
    text: String, hasAttachments: Boolean, hasTextSkills: Boolean,
    submit: (String) -> Boolean
): Boolean {
    if (state.conversationId != displayedThreadId || state.composerContinuation != displayedGrant ||
        hasAttachments || hasTextSkills || !validSourceQuestion(text)) return false
    return submit(text)
}

internal class MainCloudConversation(
    private val scope: CoroutineScope,
    private val profileStore: MainCloudProfileStore? = null,
    private val sessionStore: MainCloudSessionStore? = null,
    initialProfile: (() -> MainCloudProfile)? = null,
    private val migrate: (suspend (String, CloudChatClient, (LegacyProgress) -> Unit) -> LegacyResult)? = null,
    val connections: AccountConnections? = null,
    private val legacyMigration: AutomaticLegacyMigration? = null,
    private val accountSyncDao: AccountSyncDao? = null,
    private val accountSyncLocalRecorder: AccountSyncLocalRecorder? = null,
    private val accountSyncMaterializer: AccountSyncMaterializer? = null,
    private val bootstrapCacheStore: MainCloudBootstrapCacheStore? = null,
    private val threadCacheStore: CloudThreadCacheStore? = null,
    private val authenticate: suspend (String, String, CloudChatOrigin, CloudChatTlsTrust?, String?) -> CloudChatClient =
        { email, password, origin, trust, fingerprint ->
            CloudChatClient.signInAccount(email, password, origin, trust, fingerprint)
        }
) {
    private var profile = MainCloudProfile(defaultCloudOrigin)
    private var profileInvalid = false
    private var restoredProfile = false
    init {
        when (val saved = profileStore?.read()) {
            is MainCloudProfileRead.Valid -> { profile = saved.profile; restoredProfile = true }
            MainCloudProfileRead.Invalid -> profileInvalid = true
            MainCloudProfileRead.Missing -> if (initialProfile != null) {
                try { profile = initialProfile() } catch (_: Exception) { profileInvalid = true }
            }
            null -> Unit
        }
    }
    private var profileRevision = 0L
    private val accountSyncMutex = Mutex()
    @Volatile
    private var accountEpoch = 0L
    private val data=MutableStateFlow(disconnectedState(false))
    val state=data.asStateFlow()
    @Volatile
    private var api:CloudChatClient?=null
    private var remote:CloudChatThread?=null
    private var draft:CloudChatDraft?=null
    private var accepted:String?=null
    private var acceptedRuns=mutableSetOf<String>()
    private var work:Job?=null
    private var migration: Job? = null
    private var peerSubscription: Job? = null
    @Volatile private var serial=0L
    private var panel=0L
    private var accountRecallFloor: CloudAccountRecall? = null
    private var modelLinks: List<CloudModelLink> = emptyList()
    private val fallbackOptOutPlatforms = mutableSetOf<String>()
    private val skillsByThread = mutableMapOf<String, List<PendingTextSkillSelection>>()
    private var cachedAccountScope: String? = null
    private var bootstrapEtag: String? = null
    private var lastPersistedBootstrap: CloudBootstrapCache? = null

    private var deviceSkillRepository: TextSkillPackageRepository? = null
    private var missingDeviceSkill = ""

    fun registerSkillDevice(repository: TextSkillPackageRepository, unavailable: String) {
        deviceSkillRepository = repository
        missingDeviceSkill = unavailable
    }

    var accountSkills: AccountSkillSync? = null
        private set

    fun rememberSkills(selections: List<PendingTextSkillSelection>) {
        val thread = remote ?: return
        val id = thread.id
        val previous = skillsByThread[id].orEmpty()
        if (previous == selections) return
        val picks = selections.filter { it.scope == TextSkillSelectionScope.SESSION }
        if (picks.isEmpty()) skillsByThread.remove(id) else skillsByThread[id] = picks
        data.update { it.copy(initialSkills = picks) }
        val sync = accountSkills ?: return
        if (thread.archived) return
        scope.launch {
            try {
                sync.save(id, picks)
                if (accountSkills === sync && remote?.id == id && skillsByThread[id].orEmpty() == picks) {
                    data.update { it.copy(skillSyncFailed = false) }
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                if (accountSkills === sync && remote?.id == id && skillsByThread[id].orEmpty() == picks) {
                    data.update { it.copy(skillSyncFailed = true) }
                }
            }
        }
    }

    private suspend fun restoreSessionSkills(id: String, valid: () -> Boolean) {
        val sync = accountSkills ?: return
        val previous = skillsByThread[id].orEmpty()
        val synced = try {
            sync.load(id) { accountSkills === sync && valid() && skillsByThread[id].orEmpty() == previous } ?: return
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (failure: Exception) {
            if (failure.rejectsSession()) throw failure
            if (accountSkills === sync && valid()) data.update { it.copy(skillSyncFailed = true) }
            return
        }
        if (accountSkills !== sync || !valid() || skillsByThread[id].orEmpty() != previous) return
        skillsByThread[id] = synced
        data.update { row ->
            row.copy(skillSyncFailed = false, initialSkills = if (row.conversationId == id) synced else row.initialSkills)
        }
    }

    suspend fun reloadAccountSkills() {
        val sync = accountSkills ?: return
        sync.refresh()
        val thread = remote ?: return
        if (sync === accountSkills) restoreSessionSkills(thread.id) { remote?.id == thread.id }
    }

    private suspend fun <T> withScheduledTaskClient(request: suspend (CloudChatClient) -> T): T {
        val client = api?.takeIf { state.value.connected } ?: throw CloudScheduledTaskAccountUnavailable()
        val epoch = accountEpoch
        return checkedCloudAccountCall(
            expectedEpoch = epoch,
            expectedClient = client,
            currentEpoch = { accountEpoch },
            currentClient = { api },
            connected = { state.value.connected },
            request = request
        )
    }

    suspend fun listScheduledTasks(): List<CloudScheduledTask> =
        withScheduledTaskClient { it.listScheduledTasks() }

    suspend fun scheduledTaskCapabilities(threadId: String): CloudScheduledTaskCapabilities = withScheduledTaskClient { client ->
        val skills = if (client.supportsAccountSkills) {
            val raw = client.accountSkillSession(threadId)
            val skillSession = Json.decodeFromJsonElement(AccountSkillSession.serializer(), raw)
            cloudScheduledSkillOptions(skillSession)
        } else {
            emptyList()
        }
        val selectedRefs = connections?.selectedTools(client).orEmpty()
            .filterNot { it.startsWith("device:") || it.startsWith("cloud:") }
        val catalog = connections?.state?.value?.catalog.orEmpty()
        val tools = selectedRefs.mapNotNull { ref ->
            val parts = ref.split(':')
            val serverId = parts.getOrNull(0) ?: return@mapNotNull null
            val revision = parts.getOrNull(1)?.toIntOrNull() ?: return@mapNotNull null
            val index = parts.getOrNull(2)?.toIntOrNull() ?: return@mapNotNull null
            val entry = catalog.singleOrNull { it.server.serverId == serverId } ?: return@mapNotNull null
            val descriptor = entry.tools.getOrNull(index) ?: return@mapNotNull null
            CloudScheduledMcpOption(ref, "${entry.server.displayName} · ${descriptor.toolName}", revision)
        }
        CloudScheduledTaskCapabilities(skills, tools)
    }

    suspend fun createScheduledTask(
        threadId: String,
        prompt: String,
        schedule: String,
        timezone: String,
        enabled: Boolean = true,
        nextRunAt: String? = null,
        modelConfigId: String? = null,
        mcpTools: List<String> = emptyList(),
        skillBindings: List<CloudScheduledSkillBinding> = emptyList()
    ): CloudScheduledTask = withScheduledTaskClient {
        it.createScheduledTask(threadId, prompt, schedule, timezone, enabled, nextRunAt, modelConfigId, mcpTools, skillBindings)
    }

    suspend fun updateScheduledTask(task: CloudScheduledTask, patch: JsonObject): CloudScheduledTask =
        withScheduledTaskClient { it.updateScheduledTask(task, patch) }

    suspend fun toggleScheduledTask(task: CloudScheduledTask, enabled: Boolean): CloudScheduledTask =
        withScheduledTaskClient { it.setScheduledTaskEnabled(task, enabled) }

    suspend fun runScheduledTask(task: CloudScheduledTask): CloudScheduledTask =
        withScheduledTaskClient { it.runScheduledTask(task) }

    suspend fun listScheduledTaskRuns(task: CloudScheduledTask): List<cn.nabr.chatwithchat.data.cloud.CloudScheduledTaskExecution> =
        withScheduledTaskClient { it.listScheduledTaskRuns(task) }

    suspend fun deleteScheduledTask(task: CloudScheduledTask): Boolean =
        withScheduledTaskClient { it.deleteScheduledTask(task) }

    fun sessionSkills() = remote?.id?.let(skillsByThread::get).orEmpty()

    fun consumeRejectedInput() = data.update { it.copy(rejectedInput = null) }

    fun linkedPlatform(model: CloudModelRef): String? = modelLinks.singleOrNull { it.ref.id == model.id }?.platformUid

    fun selectReasoning(mode: ReasoningMode) {
        val id = state.value.displayedCloudModelId ?: return
        data.update { it.copy(cloudReasoning = it.cloudReasoning + (id to mode)) }
        persistBootstrapCacheAsync()
    }

    /** Runs account sync serially so connect, foreground refresh, and WorkManager never race. */
    private suspend fun runAccountSync(client: CloudChatClient): Boolean = accountSyncMutex.withLock {
        val dao = accountSyncDao ?: return@withLock false
        val accountKey = client.syncScopeKey()
        accountSyncMaterializer?.cleanupShadowMaterializations(accountKey)
        accountSyncLocalRecorder?.recordExistingChats(accountKey)
        AccountSyncEngine(dao, accountSyncMaterializer).synchronize(accountKey, client)
        true
    }

    /** Used by the lifecycle worker to run the same account sync as the foreground session. */
    internal suspend fun synchronizeAccountNow(): Boolean {
        if (api == null) restoreSavedSession()
        val ready = withTimeoutOrNull(45_000) {
            state.first { it.connected || it.needsLogin || (!it.restorePending && !it.busy) }
        } ?: return false
        if (!ready.connected) return true
        val client = api ?: return false
        val synced = runAccountSync(client)
        if (synced && api === client) refreshSyncProblems()
        return synced
    }

    fun refreshSyncProblems() {
        val client = api ?: return
        val dao = accountSyncDao ?: return
        val version = serial
        scope.launch {
            val problems = runCatching {
                val accountKey = client.syncScopeKey()
                val conflicts = dao.conflicts(accountKey).mapNotNull { row ->
                    val wire = row.conflictJson?.let {
                        runCatching { Json { ignoreUnknownKeys = true }.decodeFromString(AccountSyncConflict.serializer(), it) }.getOrNull()
                    } ?: return@mapNotNull null
                    MainCloudSyncConflict(
                        opId = row.opId,
                        resourceType = row.resourceType,
                        resourceId = row.resourceId,
                        reason = wire.reason,
                        operation = row.operation,
                        remoteRevision = wire.current?.revision
                    )
                }
                conflicts to dao.materializationIssues(accountKey)
            }.getOrNull() ?: return@launch
            if (api === client && version == serial) {
                data.update { it.copy(syncConflicts = problems.first, syncMaterializationIssues = problems.second) }
            }
        }
    }

    fun resolveSyncConflict(opId: String, resolution: AccountSyncConflictResolution) {
        val client = api ?: return
        val dao = accountSyncDao ?: return
        if (state.value.syncProblemsBusy) return
        val version = serial
        scope.launch {
            if (api !== client || version != serial) return@launch
            data.update { it.copy(syncProblemsBusy = true) }
            try {
                val accountKey = client.syncScopeKey()
                AccountSyncEngine(dao, accountSyncMaterializer).resolveConflict(accountKey, opId, resolution)
            } finally {
                if (api === client && version == serial) {
                    data.update { it.copy(syncProblemsBusy = false) }
                    refreshSyncProblems()
                }
            }
        }
    }

    fun retryMaterializationIssue(issue: AccountSyncMaterializationIssue) {
        val client = api ?: return
        val materializer = accountSyncMaterializer ?: return
        if (state.value.syncProblemsBusy) return
        val version = serial
        scope.launch {
            if (api !== client || version != serial) return@launch
            data.update { it.copy(syncProblemsBusy = true) }
            try {
                val accountKey = client.syncScopeKey()
                materializer.retryIssue(accountKey, issue)
            } finally {
                if (api === client && version == serial) {
                    data.update { it.copy(syncProblemsBusy = false) }
                    refreshSyncProblems()
                }
            }
        }
    }

    fun ignoreMaterializationIssue(issue: AccountSyncMaterializationIssue) {
        val client = api ?: return
        val dao = accountSyncDao ?: return
        if (state.value.syncProblemsBusy) return
        val version = serial
        scope.launch {
            if (api !== client || version != serial) return@launch
            data.update { it.copy(syncProblemsBusy = true) }
            try {
                dao.resolveMaterializationIssue(client.syncScopeKey(), issue.resourceType, issue.resourceId, issue.remoteSeq)
            } finally {
                if (api === client && version == serial) {
                    data.update { it.copy(syncProblemsBusy = false) }
                    refreshSyncProblems()
                }
            }
        }
    }

    internal fun attachmentClient(epoch: Long): CloudChatClient? {
        val current = state.value
        return api?.takeIf { current.connected && current.accountEpoch == epoch }
    }

    suspend fun attachments(run: CloudChatRun, required: Boolean = false): JsonArray {
        val client = api ?: throw IOException("No session")
        val thread = remote
        fun valid() = client === api && remote?.id == thread?.id && state.value.runs.any { it.id == run.id }
        try {
            if (!valid()) throw IOException("Conversation changed")
            val files = client.attachments(run.id)
            if (!valid() || files.size != run.attachments.size) throw IOException("Files unavailable")
            return files
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Exception) {
            if (required) throw error
            return if (valid()) run.attachments else JsonArray(emptyList())
        }
    }

    fun selectHomeModel(option: ModelSelectionOption): Boolean {
        val current = state.value
        if (option.isCloud) {
            if (!current.connected || current.busy || current.accountEpoch != option.accountEpoch) return false
            if (current.byok) {
                if (current.cloudModels.none { it.id == option.platformUid }) return false
                if (current.answerRole?.modelConfigId == option.platformUid) useAccountAnswerModel()
                else chooseCloudModel(option.platformUid)
            }
        }
        data.update { it.copy(homeDirect = !option.isCloud) }
        return true
    }

    fun selectCloud(restore: Boolean = true) {
        data.update { it.copy(selected = true) }
        if (state.value.busy) return
        if (restore && api == null && state.value.restorePending) restoreSavedSession()
    }

    /** Initial startup and deliberate retry use the same server-authoritative verification. */
    fun restoreSavedSession() {
        val storage = sessionStore ?: return
        if (state.value.busy || api != null || profileInvalid) return
        val selectedProfile = profile
        action {
            when (val saved = withContext(Dispatchers.IO) { storage.read(selectedProfile) }) {
                MainCloudSessionRead.Missing -> data.update { it.copy(restorePending = false, cacheHydrated = false) }
                MainCloudSessionRead.Invalid -> {
                    storage.clear()
                    clearPersistentCaches()
                    data.update { it.copy(restorePending = false, cacheHydrated = false, needsLogin = true, note = "已保存的登录已失效，请重新登录。") }
                }
                MainCloudSessionRead.Unavailable -> data.update {
                    it.copy(restorePending = true, note = "暂时无法读取此设备登录，请重试。")
                }
                is MainCloudSessionRead.Valid -> {
                    if (!current() || profile !== selectedProfile) return@action
                    val savedScope = saved.value.accountScope
                    cachedAccountScope = savedScope
                    val (cachedBootstrap, cachedAvatar, cachedThreads) = withContext(Dispatchers.IO) {
                        Triple(
                            bootstrapCacheStore?.read(selectedProfile, savedScope),
                            bootstrapCacheStore?.readAvatar(selectedProfile, savedScope),
                            threadCacheStore?.readThreads(selectedProfile, savedScope).orEmpty()
                        )
                    }
                    if (!current() || profile !== selectedProfile) return@action
                    if (cachedBootstrap != null || cachedThreads.isNotEmpty()) {
                        bootstrapEtag = cachedBootstrap?.etag
                        hydrateFromCache(cachedBootstrap, cachedAvatar, cachedThreads, saved.value.modelLinks)
                    } else {
                        data.update { it.copy(restorePending = true) }
                    }
                    val (client, bootstrap) = CloudChatClient.resumeAccountWithBootstrap(
                        selectedProfile,
                        saved.value,
                        ifNoneMatch = cachedBootstrap?.etag
                    )
                    installAccount(client, selectedProfile, saved.value.modelLinks, bootstrap, cachedBootstrap)
                }
            }
        }
    }

    private fun hydrateFromCache(
        cache: CloudBootstrapCache?,
        avatarPng: ByteArray?,
        cachedThreads: List<CloudChatThread>,
        links: List<CloudModelLink>
    ) {
        val caps = cache?.capabilities ?: CloudCapabilitiesCache()
        val cachedModels = cache?.cloudModels.orEmpty()
        val selectedIds = cache?.selectedCloudModelIds.orEmpty().filter { id -> cachedModels.any { it.id == id } }
        val selectedId = cache?.selectedCloudModelId?.takeIf { id -> cachedModels.any { it.id == id } }
            ?: selectedIds.firstOrNull()
        val reasoningMap = cache?.cloudReasoning.orEmpty().mapNotNull { (id, name) ->
            runCatching { ReasoningMode.valueOf(name) }.getOrNull()?.let { id to it }
        }.toMap()
        val parsedSkillLibrary = cache?.skillLibraryJson?.let { raw ->
            runCatching { cloudCacheJson.decodeFromString(AccountSkillLibrary.serializer(), raw) }.getOrNull()
        }
        data.update { current ->
            current.copy(
                connected = false,
                cacheHydrated = true,
                restorePending = true,
                needsLogin = false,
                accountEmail = cache?.accountEmail ?: current.accountEmail,
                accountName = cache?.accountName ?: current.accountName,
                avatarEditable = cache?.avatarEditable ?: current.avatarEditable,
                avatarPng = avatarPng ?: current.avatarPng,
                profileEditable = cache?.profileEditable ?: current.profileEditable,
                passwordChangeAvailable = cache?.passwordChangeAvailable ?: current.passwordChangeAvailable,
                devicesAvailable = caps.devicesAvailable,
                byok = caps.byok,
                richTurns = caps.richTurns,
                turnVersions = caps.turnVersions,
                deviceInference = caps.deviceInference,
                contextCheckpoints = caps.contextCheckpoints,
                deviceCompaction = caps.deviceCompaction,
                accountSkillsAvailable = caps.accountSkillsAvailable,
                cloudScheduledTaskTools = caps.cloudScheduledTaskTools,
                skillLibrary = parsedSkillLibrary ?: current.skillLibrary,
                byokProtocols = caps.byokProtocols,
                supportsByokHeaders = caps.supportsByokHeaders,
                supportsFullOpenAiUrl = caps.supportsFullOpenAiUrl,
                cloudModels = cachedModels,
                cloudModelId = selectedId,
                selectedCloudModelIds = selectedIds,
                cloudReasoning = reasoningMap,
                answerRoleAvailable = caps.answerRoleAvailable,
                answerRole = cache?.answerRole,
                nativeMemoryRoles = caps.nativeMemoryRoles,
                nativeMemory = cache?.nativeMemory,
                autoSyncPlatformUids = links.mapTo(mutableSetOf()) { it.platformUid },
                memoryAvailable = caps.memoryAvailable,
                deleteAvailable = caps.deleteAvailable,
                renameAvailable = caps.renameAvailable,
                continuationAvailable = caps.continuationAvailable,
                accountRecallAvailable = caps.accountRecallAvailable,
                accountMemoryControls = caps.accountMemoryControls,
                accountRecall = cache?.accountRecall,
                runInputMaxUtf8Bytes = caps.runInputMaxUtf8Bytes,
                threads = if (cachedThreads.isNotEmpty()) cachedThreads.sortedByActivity() else current.threads,
                threadsLoaded = cachedThreads.isNotEmpty() || current.threadsLoaded
            )
        }
    }

    private suspend fun clearPersistentCaches() {
        bootstrapEtag = null
        lastPersistedBootstrap = null
        cachedAccountScope = null
        withContext(Dispatchers.IO) {
            bootstrapCacheStore?.clear()
            threadCacheStore?.clearAll()
        }
    }

    private fun clearPersistentCachesAsync() {
        bootstrapEtag = null
        lastPersistedBootstrap = null
        cachedAccountScope = null
        bootstrapCacheStore?.clear()
        val threads = threadCacheStore ?: return
        scope.launch(Dispatchers.IO) { runCatching { threads.clearAll() } }
    }

    private fun persistBootstrapCacheAsync(targetClient: CloudChatClient? = api) {
        val store = bootstrapCacheStore ?: return
        val client = targetClient ?: return
        if (api !== client || !state.value.connected) return
        val accountScope = client.resumableSession()?.accountScope ?: cachedAccountScope ?: return
        val selectedProfile = profile
        val snapshot = state.value
        val skillJson = snapshot.skillLibrary?.let { lib ->
            runCatching { Json.encodeToString(AccountSkillLibrary.serializer(), lib) }.getOrNull()
        }
        val candidate = CloudBootstrapCache(
            cachedAtMs = System.currentTimeMillis(),
            etag = bootstrapEtag,
            capabilities = CloudCapabilitiesCache(
                supportsDeviceSessions = client.supportsDeviceSessions,
                devicesAvailable = client.devicesAvailable,
                byok = client.supportsByok,
                richTurns = client.richTurns,
                turnVersions = client.turnVersions,
                deviceInference = client.deviceInference,
                contextCheckpoints = client.contextCheckpoints,
                deviceCompaction = client.deviceCompaction,
                accountSkillsAvailable = client.supportsAccountSkills,
                byokProtocols = client.byokProtocols,
                supportsByokHeaders = client.supportsByokHeaders,
                supportsFullOpenAiUrl = client.supportsFullOpenAiUrl,
                answerRoleAvailable = client.answerRoleAvailable,
                nativeMemoryRoles = client.nativeMemoryRoles,
                memoryAvailable = client.memoryAvailable,
                deleteAvailable = client.deleteAvailable,
                renameAvailable = client.renameAvailable,
                continuationAvailable = client.continuationAvailable,
                accountRecallAvailable = client.accountRecallAvailable,
                accountMemoryControls = client.accountMemoryControls,
                cloudScheduledTaskTools = client.supportsCloudScheduledTaskTools,
                runInputMaxUtf8Bytes = client.runInputMaxUtf8Bytes
            ),
            accountEmail = snapshot.accountEmail,
            accountName = snapshot.accountName,
            avatarEditable = snapshot.avatarEditable,
            profileEditable = snapshot.profileEditable,
            passwordChangeAvailable = snapshot.passwordChangeAvailable,
            cloudModels = snapshot.cloudModels,
            answerRole = snapshot.answerRole,
            nativeMemory = snapshot.nativeMemory,
            accountRecall = snapshot.accountRecall,
            selectedCloudModelId = snapshot.cloudModelId,
            selectedCloudModelIds = snapshot.selectedCloudModelIds,
            cloudReasoning = snapshot.cloudReasoning.mapValues { it.value.name },
            skillLibraryJson = skillJson
        )
        val previous = lastPersistedBootstrap
        if (previous != null && previous.copy(cachedAtMs = 0L) == candidate.copy(cachedAtMs = 0L)) return
        lastPersistedBootstrap = candidate
        scope.launch(Dispatchers.IO) {
            if (api === client && profile === selectedProfile) {
                store.write(selectedProfile, accountScope, candidate)
            }
        }
    }

    private fun persistThreadsCacheAsync(threads: List<CloudChatThread>, targetClient: CloudChatClient? = api) {
        val store = threadCacheStore ?: return
        val client = targetClient ?: return
        val accountScope = client.resumableSession()?.accountScope ?: cachedAccountScope ?: return
        val selectedProfile = profile
        scope.launch(Dispatchers.IO) {
            if (api === client && profile === selectedProfile) {
                store.writeThreads(selectedProfile, accountScope, threads)
            }
        }
    }

    private fun persistSnapshotCacheAsync(snapshot: CloudChatSnapshot, targetClient: CloudChatClient? = api) {
        val store = threadCacheStore ?: return
        val client = targetClient ?: return
        if (snapshot.thread.temporary) return
        val accountScope = client.resumableSession()?.accountScope ?: cachedAccountScope ?: return
        val selectedProfile = profile
        scope.launch(Dispatchers.IO) {
            if (api === client && profile === selectedProfile) {
                store.upsertThread(selectedProfile, accountScope, snapshot.thread)
                store.writeSnapshot(selectedProfile, accountScope, snapshot)
            }
        }
    }
    fun selectDirect() {
        dismissContinuation()
        data.update { it.copy(selected = false) }
    }
    fun explain(note:String){data.update{it.copy(note=note)}}
    /** Apply an explicit origin and trust without making any network request. */
    fun configureOrigin(input: String, trust: CloudChatTlsTrust? = null, expectedFingerprint: String? = null): Boolean {
        val origin = try { CloudChatOrigin.parse(input) }
            catch (_: IllegalArgumentException) {
                explain("仅可使用精确 HTTPS 地址（主机和可选端口），不能包含路径、账号或参数。")
                return false
            }
        if ((trust == null) != (expectedFingerprint == null) ||
            trust != null && (!trust.matchesFingerprint(expectedFingerprint.orEmpty()) || !trust.isValidFor(origin))) {
            explain("私有证书需有效、匹配当前主机及可信渠道提供的指纹，未更改连接。")
            return false
        }
        if (!profileInvalid && origin == profile.origin && trust?.fingerprint == profile.trust?.fingerprint &&
            (restoredProfile || profileStore == null)) return true
        if (sessionStore != null && (state.value.busy || !sessionStore.clear())) {
            explain("无法安全清理旧连接，请稍后再试。")
            return false
        }
        val nextProfile = MainCloudProfile(origin, trust)
        try {
            profileStore?.write(nextProfile)
        } catch (_: Exception) {
            explain("无法保存云端连接设置，未更改当前连接。")
            return false
        }
        val previous = api
        profile = nextProfile
        profileInvalid = false
        restoredProfile = profileStore != null
        ++profileRevision
        clearPersistentCachesAsync()
        accountSyncLocalRecorder?.clearActiveAccount()
        accountSyncMaterializer?.let { materializer ->
            scope.launch(Dispatchers.IO) { runCatching { materializer.restoreLocalTasksAfterSignOut() } }
        }
        clear()
        // Detach locally; switching origins is not a sign-out or retry to the old host.
        previous?.clearSession()
        explain("连接已更改，请重新登录。")
        return true
    }

    fun connect(email: String, password: String) {
        if (state.value.busy || api != null || !state.value.selected) return
        if (profileInvalid || profile.trust?.isValidFor(profile.origin) == false) {
            profileInvalid = true
            data.update { it.copy(profileInvalid = true, note = "已保存的证书无效或过期，请重新设置连接。") }
            return
        }
        if (sessionStore != null && !sessionStore.clear()) {
            explain("无法安全清理已有的设备登录，未更换账号。")
            return
        }
        data.update { it.copy(restorePending = false) }
        val selectedProfile = profile
        action(authenticating = true) {
            val client = authenticate(email.trim(), password, selectedProfile.origin,
                selectedProfile.trust, selectedProfile.trust?.fingerprint)
            installAccount(client, selectedProfile)
        }
    }

    fun discoverAccountOptions() {
        if (state.value.busy || api != null || profileInvalid) return
        val selectedProfile = profile
        action {
            val choice = CloudChatClient.readRegistrationOffer(selectedProfile)
            if (current() && profile === selectedProfile) data.update { it.copy(registrationOffer = choice) }
        }
    }

    fun register(name: String, email: String, password: String, invite: String?) {
        val offer = state.value.registrationOffer ?: return
        if (!state.value.selected || state.value.busy || api != null || profileInvalid ||
            sessionStore?.clear() == false) return
        val selectedProfile = profile
        action(authenticating = true) {
            val client = CloudChatClient.registerAccount(selectedProfile, name, email, password, invite, offer)
            installAccount(client, selectedProfile)
        }
    }

    private suspend fun Operation.installAccount(
        client: CloudChatClient,
        selectedProfile: MainCloudProfile,
        links: List<CloudModelLink> = emptyList(),
        bootstrap: CloudBootstrapFetch? = null,
        cachedBootstrap: CloudBootstrapCache? = null
    ) {
        if (!current() || profile !== selectedProfile) {
            client.clearSession()
            return
        }
        api = client
        val resolvedBootstrap = when {
            bootstrap != null -> bootstrap
            client.supportsBootstrap -> client.fetchBootstrap(null)
            else -> null
        }
        if (!current() || api !== client || profile !== selectedProfile) {
            client.clearSession()
            return
        }
        if (resolvedBootstrap is CloudBootstrapFetch.NotModified && cachedBootstrap != null) {
            client.hydrateVerifiedMetadata(cachedBootstrap)
            bootstrapEtag = resolvedBootstrap.etag ?: cachedBootstrap.etag
        } else if (resolvedBootstrap is CloudBootstrapFetch.Updated) {
            bootstrapEtag = resolvedBootstrap.etag
        } else {
            bootstrapEtag = null
        }
        accountSkills = if (client.supportsAccountSkills) AccountSkillSync(
            client,
            devices = { thread -> deviceSkillIndex(deviceSkillRepository?.packages?.value.orEmpty(), thread) },
            unavailable = { missingDeviceSkill },
            onFailure = { failure ->
                if (api === client && failure.rejectsSession()) invalidateSession(false)
            }
        ) { library ->
            if (api === client) {
                data.update { it.copy(skillLibrary = library) }
                persistBootstrapCacheAsync(client)
            }
        } else null
        modelLinks = links
        val savedSession = client.resumableSession()
        if (savedSession != null) cachedAccountScope = savedSession.accountScope
        var note = ""
        if (client.supportsDeviceSessions && sessionStore != null) {
            val retained = savedSession != null && withContext(Dispatchers.IO) {
                if (!current()) false else runCatching {
                    if (!restoredProfile) profileStore?.write(selectedProfile)
                    sessionStore.write(selectedProfile, MainCloudSavedSession(savedSession.accountScope, savedSession.cookie, links))
                }.isSuccess
            }
            if (!retained) note = "已登录，本次会话无法在重启后保留。"
        }
        if (!current() || api !== client) return
        if (accountSyncDao != null) {
            scope.launch {
                runCatching { runAccountSync(client) }
                if (api === client) refreshSyncProblems()
            }
        }
        data.update { it.copy(connected = true, cacheHydrated = false, accountEmail = client.email, accountName = client.displayName,
            avatarEditable = client.avatarEditable,
            profileEditable = client.profileEditable, passwordChangeAvailable = client.passwordChangeAvailable,
            homeDirect = false, needsLogin = false, restorePending = false, registrationOffer = null,
            contextCheckpoints = client.contextCheckpoints, deviceCompaction = client.deviceCompaction,
            devicesAvailable = client.devicesAvailable, byok = client.supportsByok, richTurns = client.richTurns, turnVersions = client.turnVersions, deviceInference = client.deviceInference, byokProtocols = client.byokProtocols,
            supportsByokHeaders = client.supportsByokHeaders, supportsFullOpenAiUrl = client.supportsFullOpenAiUrl,
            answerRoleAvailable = client.answerRoleAvailable, nativeMemoryRoles = client.nativeMemoryRoles,
            autoSyncPlatformUids = modelLinks.mapTo(mutableSetOf()) { it.platformUid },
            memoryAvailable = client.memoryAvailable, deleteAvailable = client.deleteAvailable,
            renameAvailable = client.renameAvailable,
            continuationAvailable = client.continuationAvailable, accountRecallAvailable = client.accountRecallAvailable,
            accountMemoryControls = client.accountMemoryControls,
            accountSkillsAvailable = accountSkills != null,
            cloudScheduledTaskTools = client.supportsCloudScheduledTaskTools,
            runInputMaxUtf8Bytes = client.runInputMaxUtf8Bytes, note = note) }
        when (resolvedBootstrap) {
            is CloudBootstrapFetch.NotModified -> {
                if (cachedBootstrap != null) {
                    if (cachedBootstrap.accountRecall != null && client.accountRecallAvailable) {
                        publishAccountRecall(cachedBootstrap.accountRecall)
                    }
                    val seededSkills = accountSkills != null && cachedBootstrap.skillLibraryJson != null && runCatching {
                        val raw = Json.parseToJsonElement(cachedBootstrap.skillLibraryJson) as JsonObject
                        accountSkills?.seedLibrary(raw)
                    }.isSuccess
                    if (accountSkills != null && !seededSkills) {
                        val sync = accountSkills!!
                        scope.launch {
                            try { sync.refresh() } catch (cancel: CancellationException) { throw cancel } catch (_: Exception) {}
                        }
                    }
                }
                startLegacyMigration(client, selectedProfile)
                persistBootstrapCacheAsync(client)
            }
            is CloudBootstrapFetch.Updated -> {
                val payload = resolvedBootstrap.payload
                data.update { row ->
                    val models = payload.models?.models ?: row.cloudModels
                    row.copy(
                        threadsLoaded = true,
                        threads = payload.threads.sortedByActivity(),
                        cloudModels = models,
                        supportsByokHeaders = client.supportsByokHeaders,
                        supportsFullOpenAiUrl = client.supportsFullOpenAiUrl,
                        cloudModelId = row.cloudModelId?.takeIf { id -> models.any { it.id == id } },
                        selectedCloudModelIds = row.selectedCloudModelIds.filter { id -> models.any { it.id == id } },
                        answerRole = payload.answerRole,
                        nativeMemory = payload.nativeMemory
                    )
                }
                val nativeMem = payload.nativeMemory
                if (nativeMem != null && client.accountRecallAvailable) {
                    publishAccountRecall(CloudAccountRecall(nativeMem.enabled && !nativeMem.paused, nativeMem.revision))
                } else if (payload.accountRecall != null && client.accountRecallAvailable) {
                    publishAccountRecall(payload.accountRecall)
                }
                accountSkills?.let { sync ->
                    val rawLibrary = payload.skillLibrary
                    val seeded = rawLibrary != null && runCatching { sync.seedLibrary(rawLibrary) }.isSuccess
                    if (!seeded) {
                        scope.launch {
                            try { sync.refresh() } catch (cancel: CancellationException) { throw cancel } catch (_: Exception) {}
                        }
                    }
                }
                startLegacyMigration(client, selectedProfile)
                persistThreadsCacheAsync(payload.threads, client)
                persistBootstrapCacheAsync(client)
            }
            null -> {
                accountSkills?.let { sync ->
                    scope.launch {
                        try {
                            sync.refresh()
                        } catch (cancel: CancellationException) {
                            throw cancel
                        } catch (_: Exception) {
                            // A missing library is retried in Skills; login and ordinary chat still work.
                        }
                    }
                }
                startLegacyMigration(client, selectedProfile)
                if (client.supportsDeviceSessions) {
                    val sorted = client.listThreads().sortedByActivity()
                    if (current() && api === client) {
                        data.update { it.copy(threadsLoaded = true, threads = sorted) }
                        persistThreadsCacheAsync(sorted, client)
                    }
                }
                if (client.supportsByok) refreshCloudModelState(client) { current() }
                if (client.accountRecallAvailable && client.nativeMemoryRoles.isEmpty()) {
                    val preference = client.getAccountRecall()
                    if (current() && api === client) publishAccountRecall(preference)
                }
                if (current() && api === client) persistBootstrapCacheAsync(client)
            }
        }
        val reopenedId = state.value.conversationId?.takeIf { state.value.conversation && !state.value.snapshotFresh }
        if (reopenedId != null && current() && api === client) {
            if (state.value.threads.any { it.id == reopenedId }) {
                runCatching { checkedMainCloudSnapshot(reopenedId, remote, client.getThread(reopenedId)) }
                    .onSuccess { snap ->
                        if (current() && api === client && state.value.conversationId == reopenedId) {
                            restoreSessionSkills(reopenedId) { current() && api === client && state.value.conversationId == reopenedId }
                            if (current() && api === client && state.value.conversationId == reopenedId) {
                                activate(snap.thread, snap.runs)
                            }
                        }
                    }
            } else {
                deactivate()
            }
        }
    }

    fun refreshDevices() {
        val client = api?.takeIf { it.devicesAvailable } ?: return
        if (state.value.busy) return
        action {
            val devices = client.listDevices()
            if (current() && api === client) data.update { it.copy(devices = devices) }
        }
    }

    fun prefetchDevices() {
        val client = api?.takeIf { it.devicesAvailable } ?: return
        val epoch = accountEpoch
        scope.launch {
            try {
                val devices = client.listDevices()
                if (accountEpoch == epoch && api === client) data.update { it.copy(devices = devices) }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                // Silent prefetch for the summary count; explicit screen refresh handles errors.
            }
        }
    }

    private var avatarRequest = 0L

    fun refreshAvatar() {
        val client = api?.takeIf { it.avatarEditable } ?: return
        if (state.value.avatarSaving) return
        val request = ++avatarRequest
        val selectedProfile = profile
        scope.launch {
            try {
                val png = client.getAvatar()
                if (api === client && request == avatarRequest) {
                    data.update { it.copy(avatarPng = png) }
                    val accountScope = client.resumableSession()?.accountScope ?: cachedAccountScope
                    if (accountScope != null) {
                        withContext(Dispatchers.IO) { bootstrapCacheStore?.writeAvatar(selectedProfile, accountScope, png) }
                    }
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                // Keep the previous image or initials when a background refresh fails.
            }
        }
    }

    fun updateAvatar(epoch: Long, png: ByteArray?, failureMessage: String) {
        val client = api?.takeIf { it.avatarEditable } ?: return
        if (state.value.busy || epoch != accountEpoch) return
        ++avatarRequest
        data.update { it.copy(avatarSaving = true) }
        val selectedProfile = profile
        action {
            try {
                client.updateAvatar(png)
                if (current() && api === client) {
                    data.update { it.copy(avatarPng = png) }
                    val accountScope = client.resumableSession()?.accountScope ?: cachedAccountScope
                    if (accountScope != null) {
                        withContext(Dispatchers.IO) { bootstrapCacheStore?.writeAvatar(selectedProfile, accountScope, png) }
                    }
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Exception) {
                if (error.rejectsSession()) throw error
                if (current() && api === client) explain(failureMessage)
            } finally {
                if (api === client) data.update { it.copy(avatarSaving = false) }
            }
        }
    }

    fun updateDisplayName(name: String, onSuccess: () -> Unit = {}) {
        val client = api?.takeIf { it.profileEditable } ?: return
        val trimmed = name.trim()
        if (state.value.busy || trimmed.isEmpty() || trimmed.length > 80 || trimmed.any(Char::isISOControl)) return
        action {
            val updated = client.updateDisplayName(trimmed)
            if (current() && api === client) {
                data.update { it.copy(accountName = updated) }
                bootstrapEtag = null
                persistBootstrapCacheAsync(client)
                onSuccess()
            }
        }
    }

    fun changePassword(
        currentPassword: String,
        newPassword: String,
        revokeOtherSessions: Boolean,
        onSuccess: () -> Unit = {}
    ) {
        val client = api?.takeIf { it.passwordChangeAvailable } ?: return
        if (state.value.busy || currentPassword.isEmpty() || newPassword.length !in 12..128) return
        action {
            client.changePassword(currentPassword, newPassword, revokeOtherSessions)
            if (current() && api === client) {
                if (revokeOtherSessions && client.devicesAvailable) {
                    runCatching { client.listDevices() }.getOrNull()?.let { refreshed ->
                        if (current() && api === client) data.update { it.copy(devices = refreshed) }
                    }
                }
                onSuccess()
            }
        }
    }

    fun retryLegacyMigration() {
        val client = api ?: return
        if (migration?.isActive == true || !state.value.legacyPending) return
        startLegacyMigration(client, profile)
    }

    fun revokeDevice(device: CloudDeviceInfo) {
        val client = api?.takeIf { it.devicesAvailable } ?: return
        if (state.value.busy || device.current || state.value.devices?.contains(device) != true) return
        action {
            client.revokeDevice(device)
            if (!current() || api !== client) return@action
            data.update { it.copy(devices = null) }
            val devices = client.listDevices()
            if (current() && api === client) {
                data.update { it.copy(devices = devices) }
            }
        }
    }

    private suspend fun refreshCloudModelState(client: CloudChatClient, current: () -> Boolean) {
        val models = client.listModels()
        if (!current() || api !== client) return
        data.update { state ->
            state.copy(
                cloudModels = models,
                supportsByokHeaders = client.supportsByokHeaders,
                supportsFullOpenAiUrl = client.supportsFullOpenAiUrl,
                cloudModelId = state.cloudModelId?.takeIf { id -> models.any { it.id == id } },
                selectedCloudModelIds = state.selectedCloudModelIds.filter { id -> models.any { it.id == id } },
                answerRole = null,
                nativeMemory = null
            )
        }
        if (client.answerRoleAvailable) {
            val answer = client.getAnswerRole()
            if (current() && api === client) data.update { it.copy(answerRole = answer) }
        }
        if (client.nativeMemoryRoles.isNotEmpty() && current() && api === client) {
            val memory = client.getNativeMemory()
            if (current() && api === client) {
                data.update { it.copy(nativeMemory = memory) }
                if (client.accountRecallAvailable) publishAccountRecall(CloudAccountRecall(memory.enabled && !memory.paused, memory.revision))
            }
        }
        if (current() && api === client) {
            persistBootstrapCacheAsync(client)
        }
    }

    fun refreshCloudModels() {
        val client = api?.takeIf { it.supportsByok } ?: return
        if (!state.value.busy) action { refreshCloudModelState(client) { current() } }
    }

    internal fun refreshCloudModelsInBackground() {
        val client = api?.takeIf { it.supportsByok } ?: return
        val epoch = accountEpoch
        scope.launch {
            runCatching {
                refreshCloudModelState(client) { accountEpoch == epoch && api === client }
            }
        }
    }

    fun chooseCloudModel(id: String) {
        val state = state.value
        if (!state.byok || state.busy || state.cloudModels.none { it.id == id }) return
        data.update { it.copy(cloudModelId = id, selectedCloudModelIds = listOf(id)) }
        persistBootstrapCacheAsync()
    }

    fun toggleCloudModelSelection(id: String) {
        val current = state.value
        if (!current.byok || current.busy || current.cloudModels.none { it.id == id }) return
        val selected = current.selectedCloudModelIds.ifEmpty { listOfNotNull(current.displayedCloudModelId) }
        val next = if (id in selected) selected - id else selected + id
        data.update { it.copy(selectedCloudModelIds = next, cloudModelId = next.firstOrNull()) }
        persistBootstrapCacheAsync()
    }

    fun useAccountAnswerModel() {
        val value = state.value
        if (value.connected && value.answerRoleAvailable && !value.busy) {
            data.update { it.copy(cloudModelId = null, selectedCloudModelIds = emptyList()) }
            persistBootstrapCacheAsync()
        }
    }

    fun setAccountAnswerModel(epoch: Long, expected: CloudAnswerRole, model: CloudModelRef?) {
        val client = api?.takeIf { it.answerRoleAvailable } ?: return
        val value = state.value
        if (!value.connected || value.busy || value.accountEpoch != epoch || value.answerRole != expected ||
            (model != null && model !in value.cloudModels) || expected.modelConfigId == model?.id) return
        action {
            data.update { it.copy(answerRole = null) }
            val acknowledged = try {
                client.changeAnswerRole(expected, model?.id)
            } catch (conflict: CloudChatHttpException) {
                if (conflict.status !in setOf(404, 409) || conflict.code == "account_changed") throw conflict
                if (current() && api === client) {
                    refreshCloudModelState(client) { current() }
                    explain("设置或模型已变化，请重新选择。")
                }
                return@action
            }
            if (current() && api === client) {
                refreshCloudModelState(client) { current() }
                if (current() && state.value.answerRole != acknowledged) explain("默认模型已变化，请重新选择。")
            }
        }
    }

    fun setNativeMemory(
        epoch: Long,
        expected: CloudNativeMemory,
        observer: CloudModelRef?,
        reflector: CloudModelRef?,
        sourceRecall: Boolean
    ) {
        val client = api?.takeIf { "observer" in it.nativeMemoryRoles } ?: return
        val value = state.value
        val enabling = observer != null
        if (!value.connected || value.busy || value.accountEpoch != epoch || value.nativeMemory != expected ||
            expected.enabled == enabling || (observer != null && observer !in value.cloudModels) ||
            (reflector != null && (!enabling || "reflector" !in value.nativeMemoryRoles || reflector !in value.cloudModels))) return
        action {
            data.update { it.copy(nativeMemory = null) }
            val acknowledged = try {
                client.changeNativeMemory(expected, observer?.id, reflector?.id, sourceRecall = sourceRecall)
            } catch (conflict: CloudChatHttpException) {
                if (conflict.status !in setOf(404, 409) || conflict.code == "account_changed") throw conflict
                if (current() && api === client) {
                    refreshCloudModelState(client) { current() }
                    explain("云端设置、模型或进行中的对话已变化。没有自动重试。")
                }
                return@action
            }
            if (current() && api === client) {
                refreshCloudModelState(client) { current() }
                val synced = state.value.nativeMemory
                if (current() && !(synced != null && synced.revision == acknowledged.revision &&
                    synced.enabled == acknowledged.enabled && synced.sourceRecall == sourceRecall &&
                    synced.observerModelConfigId == observer?.id &&
                    synced.reflectorModelConfigId == reflector?.id)) explain("记忆设置已变化，请检查。")
            }
        }
    }

    private var authorizedOllama: AuthorizedOllama? = null

    fun authorizeInference(epoch: Long, model: CloudModelRef, address: String): Boolean {
        if (state.value.accountEpoch != epoch || !model.onDevice || linkedPlatform(model) == null) return false
        authorizedOllama = AuthorizedOllama(model, address)
        return true
    }

    fun pairOllama(platform: PlatformV2, model: String, epoch: Long) {
        val client = api?.takeIf { it.deviceInference && state.value.accountEpoch == epoch } ?: return
        val binding = platform.deviceBinding() ?: return
        action {
            val ref = client.pairDeviceModel(model)
            if (!current() || api !== client) return@action
            val links = modelLinks.filterNot { it.ref.id == ref.id } + CloudModelLink(binding, ref)
            if (!persistModelLinks(client, links)) {
                explain("未能保存设备授权，请重试。")
                return@action
            }
            refreshCloudModelState(client) { current() }
            if (current()) data.update { it.copy(cloudModelId = ref.id) }
        }
    }

    fun prepareModelUpload(platform: PlatformV2, model: String): CloudModelUploadConsent? {
        val v = state.value
        if (!v.connected || !v.byok || v.busy) return null
        val plan = prepareCloudModel(platform, model, v.byokProtocols, v.supportsByokHeaders, v.supportsFullOpenAiUrl) ?: return null
        return CloudModelUploadConsent(plan, profile.origin.canonical, serial)
    }

    fun uploadModel(consent: CloudModelUploadConsent, currentPlatform: PlatformV2, automatic: Boolean = false) {
        val client = api?.takeIf { it.supportsByok } ?: return
        val plan = prepareCloudModel(currentPlatform, consent.plan.upstreamModel, client.byokProtocols, client.supportsByokHeaders, client.supportsFullOpenAiUrl)
        val key = currentPlatform.token
        if (state.value.busy || consent.epoch != serial || consent.origin != profile.origin.canonical ||
            consent.plan != plan || key == null) {
            explain("连接或模型设置已更改，请重新确认。未上传。")
            return
        }
        action {
            // A remotely accepted but unconfirmed POST must not create a duplicate on retry.
            val currentModels = client.listModels()
            if (!current() || api !== client) return@action
            if (currentModels.any { it.baseUrl == consent.plan.baseUrl && it.upstreamModel == consent.plan.upstreamModel &&
                    it.label == consent.plan.label && it.protocol == consent.plan.protocol && it.isFullApiUrl == consent.plan.isFullApiUrl }) {
                explain("同名云模型已经存在。没有重复上传密钥。")
                refreshCloudModelState(client) { current() }
                return@action
            }
            val created = client.addModel(consent.plan, key, customHeaders = currentPlatform.customHeaders)
            if (!current() || api !== client) return@action
            refreshCloudModelState(client) { current() }
            if (!current() || api !== client) return@action
            if (state.value.cloudModels.none { it == created }) {
                explain("云端已接受配置，列表尚未核对，请刷新。")
                return@action
            }
            if (automatic) {
                connections?.setPlatformAutoSyncDisabled(currentPlatform.uid, false)
                fallbackOptOutPlatforms.remove(currentPlatform.uid)
                data.update { it.copy(autoSyncOptOutPlatformUids = it.autoSyncOptOutPlatformUids - currentPlatform.uid) }
            }
            val autoSaved = automatic && persistModelLinks(client,
                modelLinks + CloudModelLink(consent.plan.platformUid, created))
            if (current() && automatic && !autoSaved) explain("自动同步未开启，请重试。")
        }
    }

    fun isPlatformAutoSyncEnabled(platformUid: String): Boolean =
        platformUid !in state.value.autoSyncOptOutPlatformUids

    fun setPlatformAutoSyncEnabled(platformUid: String, enabled: Boolean) {
        if (!state.value.connected) return
        connections?.setPlatformAutoSyncDisabled(platformUid, !enabled)
        if (enabled) fallbackOptOutPlatforms.remove(platformUid) else fallbackOptOutPlatforms.add(platformUid)
        val optOut = connections?.optedOutPlatformUids() ?: fallbackOptOutPlatforms.toSet()
        data.update { it.copy(autoSyncOptOutPlatformUids = optOut) }
        if (!enabled) {
            if (modelLinks.any { it.platformUid == platformUid }) {
                stopModelAutoSync(platformUid)
            }
        } else {
            syncPlatformToCloud(platformUid)
        }
    }

    fun syncPlatformToCloud(platformUid: String) {
        val currentState = state.value
        if (!currentState.connected || !currentState.byok) return
        if (platformUid in currentState.autoSyncOptOutPlatformUids) return
        connections?.syncPlatform(platformUid)
    }

    private suspend fun Operation.persistModelLinks(client: CloudChatClient, links: List<CloudModelLink>): Boolean {
        val storage = sessionStore ?: return false
        val selectedProfile = profile
        val account = client.resumableSession() ?: return false
        val saved = withContext(Dispatchers.IO) {
            if (!current()) false else runCatching {
                storage.write(selectedProfile, MainCloudSavedSession(account.accountScope, account.cookie, links))
            }.isSuccess
        }
        if (saved && current() && api === client && profile === selectedProfile) {
            modelLinks = links
            data.update { it.copy(autoSyncPlatformUids = links.mapTo(mutableSetOf()) { link -> link.platformUid }) }
            return true
        }
        return false
    }

    fun stopModelAutoSync(platformUid: String) {
        val client = api ?: return
        if (state.value.busy || modelLinks.none { it.platformUid == platformUid }) return
        action {
            val saved = persistModelLinks(client, modelLinks.filterNot { it.platformUid == platformUid })
            if (current() && !saved) explain("未能关闭自动同步，请重试。")
        }
    }

    /** Invoked after the user changes a local API key. Rotates matching cloud models and syncs enabled ones by default. */
    fun autoSyncChangedKey(platform: PlatformV2) {
        val client = api?.takeIf { it.supportsByok && state.value.connected } ?: return
        if (!isPlatformAutoSyncEnabled(platform.uid)) return
        val key = platform.token ?: return
        if (!validCloudProviderKey(key)) return
        if (state.value.busy) {
            explain("密钥暂未同步，请稍后重试。")
            return
        }
        action {
            val known = client.listModels()
            if (!current() || api !== client) return@action
            val linkedRefs = modelLinks.filter { it.platformUid == platform.uid }
            val matchedBySpec = matchingCloudModelsForPlatform(
                platform = platform,
                cloudModels = known,
                protocols = client.byokProtocols,
                supportsHeaders = client.supportsByokHeaders,
                supportsFullOpenAiUrl = client.supportsFullOpenAiUrl
            )
            val targets = linkedMapOf<String, Pair<CloudModelRef, CloudModelLink?>>()
            for (link in linkedRefs) {
                val plan = prepareCloudModel(platform, link.ref.upstreamModel, client.byokProtocols, client.supportsByokHeaders, client.supportsFullOpenAiUrl)
                if (plan != null && plan.baseUrl == link.ref.baseUrl && plan.protocol == link.ref.protocol &&
                    plan.isFullApiUrl == link.ref.isFullApiUrl && known.any { it == link.ref }
                ) {
                    targets[link.ref.id] = link.ref to link
                }
            }
            for (ref in matchedBySpec) {
                targets.putIfAbsent(ref.id, ref to null)
            }
            var changed = 0
            for ((ref, link) in targets.values) {
                val updated = client.rotateModel(ref, key)
                if (!current() || api !== client) return@action
                changed++
                if (link != null && !persistModelLinks(client, modelLinks.map { if (it == link) it.copy(ref = updated) else it })) {
                    explain("云端已接收密钥更新，但未能保存同步状态。不会自动重试。")
                    return@action
                }
            }
            refreshCloudModelState(client) { current() }
            if (current() && platform.enabled) {
                connections?.syncPlatform(platform.uid)
            }
            if (current()) explain(
                when {
                    targets.isEmpty() -> ""
                    changed == 0 -> "模型或授权已变化，密钥未同步。"
                    changed == targets.size -> ""
                    else -> "部分云模型已更新；已变化的模型没有收到此密钥。"
                }
            )
        }
    }

    // Compatibility for the existing explicitly pinned loopback test fixture.
    internal fun connect(email: String, password: String, trust: CloudChatTlsTrust, fingerprint: String) {
        if (!state.value.selected || state.value.busy || api != null) return
        if (configureOrigin(defaultCloudOrigin.canonical, trust, fingerprint)) connect(email, password)
    }
    private fun publishAccountRecall(preference: CloudAccountRecall) {
        val floor = accountRecallFloor
        if (floor != null && (floor.revision > preference.revision ||
                floor.revision == preference.revision && floor.enabled != preference.enabled))
            throw IOException("Stale account recall state")
        accountRecallFloor = preference
        data.update { it.copy(accountRecall = preference) }
        persistBootstrapCacheAsync()
    }

    fun refreshAccountRecall() {
        val client = api?.takeIf { it.accountRecallAvailable } ?: return
        action {
            data.update { it.copy(accountRecall = null) }
            if (client.nativeMemoryRoles.isNotEmpty()) {
                refreshCloudModelState(client) { current() }
            } else {
                val refreshed = client.getAccountRecall()
                if (current() && api === client) publishAccountRecall(refreshed)
            }
        }
    }

    fun accountRecallConfirmation(): AccountRecallConfirmation? =
        state.value.takeIf { it.connected && !it.busy && it.accountRecallAvailable }
            ?.accountRecall?.let { AccountRecallConfirmation(it, serial) }

    fun changeAccountRecall(confirmation: AccountRecallConfirmation, clear: Boolean = false) {
        val client = api?.takeIf { it.accountRecallAvailable } ?: return
        val now = accountRecallConfirmation() ?: return
        if (now.operationEpoch != confirmation.operationEpoch || now.previous != confirmation.previous) return
        action {
            data.update { it.copy(accountRecall = null) }
            val updated = try {
                client.setAccountRecall(confirmation.previous, !clear && !confirmation.previous.enabled, clear)
            } catch (conflict: CloudChatHttpException) {
                if (conflict.status != 409 || conflict.code == "account_changed") throw conflict
                if (!current() || api !== client) return@action
                if (client.nativeMemoryRoles.isNotEmpty()) refreshCloudModelState(client) { current() }
                else {
                    val refreshed = client.getAccountRecall()
                    if (current() && api === client) publishAccountRecall(refreshed)
                }
                if (current() && api === client) {
                    explain("账号记忆状态已更新，请重新确认。")
                }
                return@action
            }
            if (current() && api === client) {
                publishAccountRecall(updated)
                if (client.nativeMemoryRoles.isNotEmpty()) refreshCloudModelState(client) { current() }
                if (!current() || api !== client) return@action
                if (clear) {
                    dismissContinuation()
                    data.update { it.copy(snapshotFresh = false, note = "账号记忆已清空，聊天记录仍保留。请刷新当前会话。") }
                }
            }
        }
    }

    private fun disconnectedState(selected: Boolean) = MainCloudState(
        selected = selected, accountEpoch = accountEpoch, origin = profile.origin.canonical, privateTrust = profile.trust != null,
        profileInvalid = profileInvalid, restoredProfile = restoredProfile, profileRevision = profileRevision
    )
    private fun clear(){
        peerSubscription?.cancel()
        connections?.clear()
        migration?.cancel()
        migration = null
        serial++;panel++;accountEpoch++;work?.cancel();work=null;api=null;remote=null;draft=null;accepted=null;acceptedRuns=mutableSetOf()
        accountRecallFloor = null
        modelLinks = emptyList()
        fallbackOptOutPlatforms.clear()
        authorizedOllama = null
        accountSkills?.close()
        accountSkills = null
        skillsByThread.clear()
        bootstrapEtag = null
        lastPersistedBootstrap = null
        cachedAccountScope = null
        data.value = disconnectedState(state.value.selected)
    }
    fun close(){api?.clearSession();clear()}
    fun disconnect() {
        if (state.value.busy) return
        val previous = api
        val cached = if (previous == null && state.value.restorePending) sessionStore?.read(profile) else null
        val oldProfile = profile
        clearPersistentCachesAsync()
        accountSyncLocalRecorder?.clearActiveAccount()
        accountSyncMaterializer?.let { materializer ->
            scope.launch(Dispatchers.IO) { runCatching { materializer.restoreLocalTasksAfterSignOut() } }
        }
        clear()
        val removed = sessionStore?.clear() != false
        if (!removed) explain("无法清理设备登录，请重试退出。")
        if (previous == null && cached !is MainCloudSessionRead.Valid) return
        action {
            var client = previous
            try {
                if (client == null && cached is MainCloudSessionRead.Valid)
                    client = CloudChatClient.resumeAccount(oldProfile, cached.value)
                client?.signOut()
                if (current() && !removed) explain("已退出，但未能清理本机登录信息。")
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (current()) explain(if (removed) "已退出此设备；未确认服务端撤销。" else "未能确认退出，请重试。")
            } finally {
                client?.clearSession()
            }
        }
    }
    private fun deactivate(){
        peerSubscription?.cancel()
        dismissContinuation();remote=null
        data.update{it.copy(conversation=false,threadLoading=false,conversationId=null,conversationTitle=null,initialSkills=emptyList(),skillSyncFailed=false,memoryEnabled=null,temporary=false,pendingInput=null,rejectedInput=null,
            archived=false,peerRunActive=false,snapshotFresh=false,deleteUnconfirmed=false,runs=emptyList())}
    }
    private fun List<CloudChatThread>.sortedByActivity(): List<CloudChatThread> =
        sortedWith(compareByDescending<CloudChatThread> { it.updatedAt ?: Long.MIN_VALUE })

    private fun activate(t:CloudChatThread,runs:List<CloudChatRun>,keepPanel:Boolean=false){
        if(!keepPanel)dismissContinuation()
        remote=t
        data.update{row->
            val merged = if (row.threads.any { it.id == t.id }) {
                row.threads.map { if (it.id == t.id) t else it }
            } else {
                listOf(t) + row.threads
            }.sortedByActivity()
            row.copy(conversation=true,threadLoading=false,initialSkills=if(row.conversationId==t.id)row.initialSkills else skillsByThread[t.id].orEmpty(),conversationId=t.id,conversationTitle=t.title,temporary=t.temporary,
                memoryEnabled=t.memoryEnabled.takeUnless { row.memoryAvailable == false },archived=t.archived,peerRunActive=runs.any{it.status in active && it.id!=accepted},
                snapshotFresh=true,deleteUnconfirmed=false,runs=runs,
                threads=merged)
        }
        persistSnapshotCacheAsync(CloudChatSnapshot(t, runs))
        subscribeToPeerRun(t)
    }

    private fun subscribeToPeerRun(thread: CloudChatThread) {
        peerSubscription?.cancel()
        val client = api ?: return
        if (!state.value.peerRunActive) return
        val epoch = state.value.accountEpoch
        val runId = state.value.runs.singleOrNull { it.isStreaming && it.id != accepted }?.id ?: return
        fun eligible(value: MainCloudState) = value.accountEpoch == epoch &&
            value.conversationId == thread.id && value.selected && value.connected && value.snapshotFresh &&
            value.peerRunActive && !value.busy && !value.unresolved && !value.deleteUnconfirmed

        // Keep navigation available. Unlike a local send this owns neither work, accepted nor a draft.
        peerSubscription = scope.launch {
            state.map { eligible(it) }.distinctUntilChanged().collectLatest { enabled ->
                if (!enabled) return@collectLatest
                val subscription = currentCoroutineContext().job
                val base = state.value.runs.singleOrNull { it.id == runId } ?: return@collectLatest
                try {
                    val snapshot = recoverCloudPeerRun(
                        thread = thread,
                        base = base,
                        follow = client::followRun,
                        snapshot = client::getThread,
                        resumeApproval = { connections?.resumeApproval(client, it) },
                        onEvent = { event ->
                            if (subscription.isActive && eligible(state.value)) connections?.event(client, event)
                        },
                        endApproval = { connections?.endApproval(client, it) }
                    ) { run ->
                        data.update { value ->
                            if (!subscription.isActive || !eligible(value)) value
                            else value.copy(runs = value.runs.map {
                                if (it.id == runId && it.lastSeq <= run.lastSeq) run else it
                            })
                        }
                    }
                    if (subscription.isActive && api === client && eligible(state.value)) {
                        activate(snapshot.thread, snapshot.runs)
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    if (subscription.isActive && api === client && eligible(state.value)) {
                        if (error.rejectsSession()) invalidateSession(false)
                        else data.update { it.copy(snapshotFresh = false) }
                    }
                }
            }
        }
    }

    fun create() = createThread(false)

    fun createTemporary() = createThread(true)

    // Only an explicit send may create a thread. Navigation and restoration never replay the prompt.
    fun startCloudChat(text: String, displayed: MainCloudState, context: JsonObject? = null,
        sessionSkills: List<PendingTextSkillSelection> = emptyList()): Boolean {
        val current = state.value
        if (!current.canStartCloud || !current.cloudHome || current.accountEpoch != displayed.accountEpoch ||
            current.displayedCloudModelId != displayed.displayedCloudModelId || api == null || draft != null
        ) return false
        if (current.richTurns != (context != null)) return false
        val input = text.trim()
        val probe = CloudChatDraft(UUID.randomUUID().toString(), Int.MAX_VALUE, input, current.cloudModelId)
        if (!supportsMainCloudDraft(input, false, false, current.runInputMaxUtf8Bytes) ||
            (context == null && encodeCloudRunDraft(probe, current.runInputMaxUtf8Bytes) == null)
        ) {
            explain("消息过长或为空，请修改后发送。")
            return false
        }
        selectCloud()
        createThread(temporary = false, input = input, context = context, sessionSkills = sessionSkills)
        return true
    }

    private fun createThread(temporary: Boolean, input: String? = null, context: JsonObject? = null,
        sessionSkills: List<PendingTextSkillSelection> = emptyList()) {
        val client = api ?: return
        val initial = state.value
        if (!initial.selected || initial.busy || draft != null || initial.createUnconfirmed || initial.deleteUnconfirmed) return
        if (temporary && !client.accountMemoryControls) return
        deactivate()
        data.update { it.copy(createUnconfirmed = true, pendingInput = input) }
        action {
            val title = when {
                temporary -> "临时会话"
                input == null -> "新会话"
                else -> input.lineSequence().first().take(32).trimEnd { it.isHighSurrogate() }.replace('\t', ' ')
            }
            val created = client.createThread(title, temporary)
            if (!current() || api !== client) return@action
            val empty = checkedMainCloudSnapshot(created.id, null, CloudChatSnapshot(created, emptyList()))
            if (!created.id.matches(remoteUuid)) throw IOException("Invalid conversation")
            val saved = if (client.supportsDeviceSessions) {
                checkedMainCloudSnapshot(created.id, created, client.getThread(created.id))
            } else empty
            if (temporary && client.atomicTemporaryThreads && !saved.thread.temporary) throw IOException("Temporary exclusion changed")
            if (!current() || api !== client) return@action
            if (accountSkills != null && sessionSkills.isNotEmpty()) {
                try {
                    val sync = checkNotNull(accountSkills)
                    sync.checkStagedSkills(context)
                    sync.save(created.id, sessionSkills)
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                    if (current() && api === client) {
                        activate(saved.thread, saved.runs)
                        data.update { it.copy(createUnconfirmed = false, skillSyncFailed = true, pendingInput = null, rejectedInput = input) }
                    }
                    return@action
                }
                if (!current() || api !== client) return@action
            }
            skillsByThread[created.id] = sessionSkills.toList()
            activate(saved.thread, saved.runs)
            data.update { it.copy(createUnconfirmed = false, initialSkills = sessionSkills) }
            if (client.answerRoleAvailable || client.nativeMemoryRoles.isNotEmpty()) {
                refreshCloudModelState(client) { current() }
            }
            if (input == null || !current() || api !== client) return@action
            val value = state.value
            if (!value.cloudModelReady || initial.displayedCloudModelId != value.displayedCloudModelId ||
                saved.thread.archived || saved.runs.isNotEmpty() || saved.thread.revision != created.revision
            ) {
                explain("会话或模型已变化，消息未发出。请检查后重新发送。")
                return@action
            }
            val selectedModels = initial.selectedCloudModelIds
            val selectedModel = selectedModels.singleOrNull() ?: if (selectedModels.size > 1) null else if (context != null) initial.displayedCloudModelId else initial.cloudModelId
            val body = CloudChatDraft(UUID.randomUUID().toString(), saved.thread.revision, input, selectedModel, context = context,
                modelConfigIds = selectedModels.takeIf { it.size > 1 })
            draft = body
            data.update { it.copy(unresolved = true, generating = true) }
            submit(client, saved.thread, body)
        }
    }

    // Not a composer operation. Navigation and new turns must not cancel an import;
    // logout or changing the server must cancel it, including in-flight HTTP calls.
    private fun startLegacyMigration(client: CloudChatClient, target: MainCloudProfile) {
        val account = client.migrationScope() ?: client.connectionScope() ?: return
        val owner = legacyDigest("${target.origin.canonical}\n$account")
        connections?.attach(client, target.origin.canonical, owner, legacyMigration) {
            refreshCloudModelsInBackground()
        }
        val optOut = connections?.optedOutPlatformUids() ?: fallbackOptOutPlatforms.toSet()
        data.update { it.copy(autoSyncOptOutPlatformUids = optOut) }
        val run = migrate ?: return
        if (client.migrationScope() == null) return
        val epoch = accountEpoch
        fun current() = accountEpoch == epoch && api === client && client.migrationScope() == account
        migration = scope.launch {
            data.update { it.copy(legacyRetrying = true) }
            try {
                for (wait in listOf(0L, 3_000L, 20_000L)) {
                    kotlinx.coroutines.delay(wait)
                    if (!current()) return@launch
                    val result = try {
                        withContext(Dispatchers.IO) {
                            run(owner, client) { progress ->
                                data.update {
                                    if (it.accountEpoch == epoch && it.connected) it.copy(legacyProgress = progress) else it
                                }
                            }
                        }
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (_: Exception) {
                        LegacyResult(pending = true)
                    }
                    if (!current()) return@launch
                    data.update { it.copy(legacyPending = result.pending) }
                    if (result.changed) {
                        try {
                            val before = state.value.threads
                            val threads = client.listThreads().sortedByActivity()
                            if (current()) data.update {
                                if (it.threads !== before) it else it.copy(threadsLoaded = true, threads = threads)
                            }
                        } catch (cancel: CancellationException) {
                            throw cancel
                        } catch (_: Exception) {
                            // The server already committed; a later catalog refresh can fetch it.
                        }
                    }
                    if (!result.pending) return@launch
                }
            } finally {
                if (current()) data.update { it.copy(legacyRetrying = false) }
            }
        }
    }

    // Refresh without taking over the composer or dismissing a continuation grant.
    fun refreshDrawer() {
        val client = api ?: return
        if (state.value.busy || !client.supportsDeviceSessions) return
        val before = state.value.threads
        val version = serial
        scope.launch {
            val threads = try {
                client.listThreads()
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Exception) {
                if (api === client && version == serial && error.rejectsSession()) invalidateSession(false)
                return@launch
            }
            if (api === client && version == serial && before === state.value.threads) publishThreads(threads)
        }
    }

    private fun publishThreads(threads: List<CloudChatThread>) {
        val sorted = threads.sortedByActivity()
        val opened = remote
        val listed = sorted.firstOrNull { it.id == opened?.id }
        val missing = opened != null && listed == null
        data.update {
            it.copy(
                threads = sorted,
                threadsLoaded = true,
                snapshotFresh = it.snapshotFresh && (opened == null || listed != null && listed.revision <= opened.revision),
                runs = if (missing && !it.unresolved) emptyList() else it.runs
            )
        }
        persistThreadsCacheAsync(sorted)
    }

    fun refreshThreadList() {
        val client = api ?: return
        if (!state.value.selected || state.value.busy) return
        dismissContinuation()
        action {
            val threads = client.listThreads()
            if (current() && api === client) publishThreads(threads)
        }
    }

    private fun runSelectedThreadMutation(
        operation: String,
        selectedThreadIds: Set<String>,
        onCompleted: ((Int) -> Unit)? = null,
        onFailed: ((String) -> Unit)? = null,
        mutate: suspend (CloudChatClient, CloudChatThread) -> CloudChatThread
    ) {
        val client = api
        if (client == null || !state.value.connected) {
            onFailed?.invoke("请先登录云端账号")
            return
        }
        if (state.value.busy) {
            onFailed?.invoke("请等待当前操作完成后再试")
            return
        }
        val selected = state.value.threads.filter { it.id in selectedThreadIds }
        if (selected.isEmpty()) return
        action {
            var completed = 0
            try {
                for (thread in selected) {
                    if (!current() || api !== client) return@action
                    val updated = mutate(client, thread)
                    completed++
                    if (operation == "删除") {
                        skillsByThread.remove(updated.id)
                        accountSkills?.forgetThread(updated.id)
                        if (remote?.id == updated.id) {
                            deactivate()
                        }
                    } else if (remote?.id == updated.id) {
                        remote = updated
                    }
                    data.update { row ->
                        val nextThreads = if (operation == "删除") {
                            row.threads.filterNot { it.id == updated.id }
                        } else {
                            row.threads.map { existing -> if (existing.id == updated.id) updated else existing }
                        }.sortedByActivity()
                        row.copy(
                            threads = nextThreads,
                            archived = if (row.conversationId == updated.id) updated.archived else row.archived,
                            conversationTitle = if (operation == "删除" && row.conversationId == updated.id) null
                                else if (row.conversationId == updated.id) updated.title else row.conversationTitle
                        )
                    }
                }
                if (current() && api === client) {
                    publishThreads(client.listThreads())
                    if (operation == "删除" && client.nativeMemoryRoles.isNotEmpty()) {
                        refreshCloudModelState(client) { current() }
                    }
                    explain("已$operation $completed 个云端会话")
                    onCompleted?.invoke(completed)
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Exception) {
                if (current() && api === client) {
                    val failure = error as? CloudChatHttpException
                    val message = when {
                        failure?.code == "active_run" -> "存在正在生成的会话，请先停止后再$operation"
                        failure?.status == 409 -> "会话状态已变化，请刷新后再$operation"
                        failure?.status == 404 -> "找不到对应会话，请刷新后重试"
                        else -> "${operation}云端会话失败，请检查网络后重试"
                    }
                    onFailed?.invoke(message)
                }
                throw error
            }
        }
    }

    fun exportSelectedThreads(
        selectedThreadIds: Set<String>,
        onArchiveReady: (CloudAccountArchive) -> Unit
    ) {
        val client = api ?: return
        val ids = state.value.threads.map { it.id }.filter { it in selectedThreadIds }.toSet()
        if (ids.isEmpty() || state.value.busy || !state.value.connected) return
        action {
            val archive = client.exportArchive(ids.toList())
            if (current() && api === client) {
                onArchiveReady(archive)
                explain("已准备导出 ${archive.threads.size} 个云端会话")
            }
        }
    }

    fun previewCloudArchive(
        archive: CloudAccountArchive,
        onPreviewReady: (CloudArchiveSummary) -> Unit
    ) {
        val client = api ?: return
        if (!state.value.connected || state.value.busy) return
        action {
            val summary = client.previewArchive(archive)
            if (current() && api === client) onPreviewReady(summary)
        }
    }

    fun importCloudArchive(
        archive: CloudAccountArchive,
        onCompleted: (() -> Unit)? = null
    ) {
        val client = api ?: return
        if (!state.value.connected || state.value.busy) return
        action {
            val summary = client.importArchive(archive)
            val threads = client.listThreads()
            if (current() && api === client) {
                publishThreads(threads)
                explain("已导入 ${summary.threads} 个云端会话")
                onCompleted?.invoke()
            }
        }
    }

    fun archiveSelectedThreads(
        selectedThreadIds: Set<String>,
        onCompleted: ((Int) -> Unit)? = null,
        onFailed: ((String) -> Unit)? = null
    ) = runSelectedThreadMutation("归档", selectedThreadIds, onCompleted, onFailed) { client, thread ->
        client.archiveThread(thread, true)
    }

    fun restoreSelectedThreads(
        selectedThreadIds: Set<String>,
        onCompleted: ((Int) -> Unit)? = null,
        onFailed: ((String) -> Unit)? = null
    ) = runSelectedThreadMutation("恢复", selectedThreadIds, onCompleted, onFailed) { client, thread ->
        client.archiveThread(thread, false)
    }

    fun deleteSelectedThreads(
        selectedThreadIds: Set<String>,
        onCompleted: ((Int) -> Unit)? = null,
        onFailed: ((String) -> Unit)? = null
    ) = runSelectedThreadMutation("删除", selectedThreadIds, onCompleted, onFailed) { client, thread ->
        client.deleteThread(thread)
        try {
            checkedMainCloudSnapshot(thread.id, thread, client.getThread(thread.id))
            throw IOException("Cloud deletion was not confirmed")
        } catch (error: CloudChatHttpException) {
            if (error.status != 404 || error.code != "not_found") throw error
        }
        val accountScope = client.resumableSession()?.accountScope ?: cachedAccountScope
        if (accountScope != null) {
            withContext(Dispatchers.IO) { threadCacheStore?.deleteThread(profile, accountScope, thread.id) }
        }
        thread
    }

    fun openThread(threadId:String){
        val v=state.value
        val listed = v.threads.firstOrNull { it.id == threadId } ?: return
        val client=api
        if (client == null) {
            if (!v.selected || !v.cacheHydrated || v.busy) return
            val scopeKey = cachedAccountScope ?: return
            val selectedProfile = profile
            dismissContinuation()
            remote = listed
            data.update {
                it.copy(
                    conversation = true,
                    threadLoading = true,
                    conversationId = threadId,
                    conversationTitle = listed.title,
                    archived = listed.archived,
                    memoryEnabled = listed.memoryEnabled.takeUnless { _ -> it.memoryAvailable == false },
                    temporary = false,
                    snapshotFresh = false,
                    deleteUnconfirmed = false,
                    runs = emptyList(),
                    note = ""
                )
            }
            action {
                val cached = withContext(Dispatchers.IO) {
                    threadCacheStore?.readSnapshot(selectedProfile, scopeKey, threadId)
                }
                if (!current() || profile !== selectedProfile) return@action
                if (cached != null) {
                    remote = cached.thread
                    data.update {
                        it.copy(
                            conversation = true,
                            threadLoading = false,
                            conversationId = cached.thread.id,
                            conversationTitle = cached.thread.title,
                            archived = cached.thread.archived,
                            memoryEnabled = cached.thread.memoryEnabled.takeUnless { _ -> it.memoryAvailable == false },
                            temporary = false,
                            snapshotFresh = false,
                            runs = cached.runs,
                            note = "当前离线，正在浏览本地缓存。"
                        )
                    }
                } else {
                    data.update {
                        it.copy(
                            threadLoading = false,
                            runs = emptyList(),
                            note = "当前离线，该会话尚未缓存到本地。"
                        )
                    }
                }
            }
            return
        }
        if(!v.selected||v.busy||draft!=null||v.deleteUnconfirmed)return
        val before=remote
        val switching = before?.id != threadId
        if (switching) {
            deactivate()
            data.update {
                it.copy(
                    threadLoading = true,
                    conversationId = threadId,
                    conversationTitle = listed.title,
                    archived = listed.archived,
                    memoryEnabled = listed.memoryEnabled.takeUnless { _ -> it.memoryAvailable == false },
                    temporary = listed.temporary,
                    snapshotFresh = false
                )
            }
        } else {
            dismissContinuation()
            data.update { it.copy(snapshotFresh = false, threadLoading = it.runs.isEmpty()) }
        }
        val selectedProfile = profile
        action(missing=threadId){
            if (switching && !listed.temporary && threadCacheStore != null) {
                val scopeKey = client.resumableSession()?.accountScope ?: cachedAccountScope
                val cached = if (scopeKey != null) {
                    withContext(Dispatchers.IO) { threadCacheStore.readSnapshot(selectedProfile, scopeKey, threadId) }
                } else null
                if (cached != null && current() && api === client && state.value.conversationId == threadId) {
                    remote = cached.thread
                    data.update {
                        it.copy(
                            conversation = true,
                            threadLoading = false,
                            conversationTitle = cached.thread.title,
                            archived = cached.thread.archived,
                            memoryEnabled = cached.thread.memoryEnabled.takeUnless { _ -> it.memoryAvailable == false },
                            snapshotFresh = false,
                            runs = cached.runs
                        )
                    }
                }
            }
            val snap=checkedMainCloudSnapshot(threadId,before,client.getThread(threadId))
            if (current() && api === client) restoreSessionSkills(threadId) { current() && api === client }
            if (current() && api === client) {
                activate(snap.thread, snap.runs)
                data.update { it.copy(createUnconfirmed = false) }
                if (client.answerRoleAvailable || client.nativeMemoryRoles.isNotEmpty())
                    refreshCloudModelState(client) { current() }
                if (current() && api === client && remote?.id == threadId) {
                    val lastModel = snap.runs.lastOrNull()?.modelConfigId
                    data.update { value ->
                        if (value.displayedCloudModelId == null && value.cloudModels.any { it.id == lastModel }) {
                            value.copy(cloudModelId = lastModel)
                        } else value
                    }
                }
            }
        }
    }
    fun refreshOpenedThread(){
        val client=api?:return
        val t=remote?:run {
            state.value.conversationId?.let(::openThread)
            return
        }
        if(!state.value.selected||state.value.busy||draft!=null)return
        dismissContinuation();data.update{it.copy(snapshotFresh=false,threadLoading=it.runs.isEmpty())}
        action(missing=t.id){
            val snap=checkedMainCloudSnapshot(t.id,t,client.getThread(t.id))
            if (current() && api === client) restoreSessionSkills(t.id) { current() && api === client && remote?.id == t.id }
            if (current() && api === client && remote?.id == t.id) {
                activate(snap.thread, snap.runs)
                if (client.answerRoleAvailable || client.nativeMemoryRoles.isNotEmpty())
                    refreshCloudModelState(client) { current() }
            }
        }
    }
    private fun mutableTarget(allowArchived: Boolean = false):Boolean {
        val v=state.value
        return v.selected&&!v.busy&&v.snapshotFresh&&(allowArchived||!v.archived)&&!v.peerRunActive&&!v.deleteUnconfirmed&&draft==null
    }
    fun prepareMemoryEnable(): CloudMemoryEnableConfirmation? {
        val t = remote ?: return null
        if (!mutableTarget() || state.value.memoryAvailable == false || t.memoryEnabled != false) return null
        return CloudMemoryEnableConfirmation(t.id, t.revision, serial, profileRevision)
    }
    fun confirmMemoryEnable(confirmation: CloudMemoryEnableConfirmation) {
        val t = remote ?: return
        if (matchesCloudMemoryEnable(confirmation, t, serial, profileRevision)) changeMemory(true)
        else explain("会话或连接已变化。没有开启记忆，请先刷新并重新确认。")
    }
    fun changeMemory(enabled:Boolean){
        val client=api?:return;val t=remote?:return
        if(!mutableTarget()||state.value.memoryAvailable==false||t.memoryEnabled==null)return
        dismissContinuation();data.update{it.copy(snapshotFresh=false)}
        action{
            val reply=client.changeMemory(t,enabled)
            if(current()&&api===client){remote=reply;data.update{it.copy(snapshotFresh=true,memoryEnabled=reply.memoryEnabled,temporary=false)}}
        }
    }
    fun renameOpenedThread(title: String) {
        val client = api ?: return
        val t = remote ?: return
        val normalized = title.trim()
        if (!mutableTarget() || !state.value.renameAvailable || normalized.isBlank() || normalized == t.title) return
        dismissContinuation()
        data.update { it.copy(snapshotFresh = false) }
        action {
            val reply = client.renameThread(t, normalized)
            if (current() && api === client && remote?.id == t.id) {
                val merged = reply.copy(
                    memoryEnabled = reply.memoryEnabled ?: t.memoryEnabled,
                    updatedAt = reply.updatedAt ?: Instant.now().epochSecond
                )
                remote = merged
                data.update { row ->
                    row.copy(
                        conversationTitle = merged.title,
                        snapshotFresh = true,
                        threads = row.threads.map { existing -> if (existing.id == merged.id) merged else existing }
                            .sortedByActivity()
                    )
                }
            }
        }
    }
    fun deleteOpenedThread(threadId:String?=state.value.conversationId){
        val client=api?:return;val t=remote?:return
        if(threadId!=t.id||!mutableTarget(allowArchived = true)||!(state.value.deleteAvailable ?: (t.memoryEnabled!=null)))return
        dismissContinuation();data.update{it.copy(deleteUnconfirmed=true,snapshotFresh=false)}
        action{
            client.deleteThread(t)
            if(!current()||api!==client)return@action
            try{
                val snap=checkedMainCloudSnapshot(t.id,t,client.getThread(t.id))
                if(current()){activate(snap.thread,snap.runs);explain("服务器仍显示该会话，未确认删除。")}
            }catch(error:CloudChatHttpException){
                if(error.status!=404||error.code!="not_found")throw error
                if (current() && api === client) {
                    skillsByThread.remove(t.id)
                    accountSkills?.forgetThread(t.id)
                    val accountScope = client.resumableSession()?.accountScope ?: cachedAccountScope
                    if (accountScope != null) {
                        withContext(Dispatchers.IO) { threadCacheStore?.deleteThread(profile, accountScope, t.id) }
                    }
                    deactivate()
                    data.update { it.copy(threads = it.threads.filterNot { r -> r.id == t.id }) }
                    if (client.nativeMemoryRoles.isNotEmpty()) refreshCloudModelState(client) { current() }
                }
            }
        }
    }
    fun draftFitsCurrentWire(text: String): Boolean {
        val revision = remote?.revision ?: Int.MAX_VALUE
        val draft = CloudChatDraft("00000000-0000-0000-0000-000000000000", revision, text.trim(), state.value.cloudModelId)
        return encodeCloudRunDraft(draft, api?.runInputMaxUtf8Bytes) != null
    }

    // Foreground-only change detection. A response for a previous account, draft,
    // stream or navigation must never overwrite the newly displayed transcript.
    suspend fun refreshIfChanged() {
        val client = api ?: return
        val thread = remote ?: return
        val ticket = serial
        fun valid() = ticket == serial && api === client && remote == thread && draft == null && state.value.let {
            it.turnVersions && it.selected && it.connected && !it.archived && !it.busy && !it.peerRunActive && !it.deleteUnconfirmed
        }
        if (!valid()) return
        try {
            val skillSync = accountSkills
            // A rejected edit stays visible until the user explicitly refreshes or corrects it.
            if (skillSync != null && !state.value.skillSyncFailed) {
                try {
                    if (skillSync.changed(thread.id) && valid()) restoreSessionSkills(thread.id, ::valid)
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (failure: Exception) {
                    if (failure.rejectsSession()) throw failure
                    // Optional skill refresh must not interrupt transcript refresh.
                }
            }
            if (!valid() || client.threadRevision(thread.id) <= thread.revision || !valid()) return
            val snapshot = checkedMainCloudSnapshot(thread.id, thread, client.getThread(thread.id))
            if (valid()) activate(snapshot.thread, snapshot.runs)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Exception) {
            if (!valid()) return
            if (error.rejectsSession()) invalidateSession(false)
            else if (error is CloudChatHttpException && error.status == 404) deactivate()
        }
    }

    fun compactContext(target: CloudCompactTarget, builder: CloudTurnContextBuilder, feedback: (Int?) -> String) {
        val client = api ?: return
        val thread = remote ?: return
        if (!mutableTarget() || !client.contextCheckpoints || target != state.value.compactTarget() ||
            target.threadId != thread.id || target.revision != thread.revision
        ) return
        action {
            val count = try {
                if (!target.model.onDevice) client.compactContext(thread, target.model.id) else {
                    val model = target.model
                    val address = builder.authorizedEndpoint(model, linkedPlatform(model))
                    if (!current() || api !== client) return@action
                    if (address == null) {
                        explain("请在本机授权 Ollama 后重试。")
                        return@action
                    }
                    val operation = UUID.randomUUID().toString()
                    kotlinx.coroutines.coroutineScope {
                        val job = launch(Dispatchers.IO) {
                            // The first poll may precede request admission. Never retry a claimed round.
                            var claimed = false
                            repeat(8) {
                                kotlinx.coroutines.delay(250)
                                try {
                                    AuthorizedOllama(model, address).serve { payload ->
                                        client.deviceFrame(operation, payload).also { if ("id" in it) claimed = true }
                                    }
                                } catch (cancel: CancellationException) {
                                    throw cancel
                                } catch (error: Exception) {
                                    if (claimed || error !is CloudChatHttpException || error.status != 404) return@launch
                                }
                            }
                        }
                        try { client.compactContext(thread, model.id, operation) } finally { job.cancel() }
                    }
                }
            } catch (error: IOException) {
                if (error.rejectsSession() || error is CloudChatHttpException && error.status == 409) throw error
                null
            }
            if (current() && api === client && remote == thread) explain(feedback(count))
        }
    }

    fun changeVersion(run: CloudChatRun, target: String? = null, text: String? = null, thoughts: String? = null): Boolean {
        val client = api ?: return false
        val thread = remote ?: return false
        if (!client.turnVersions || !mutableTarget() || run !in state.value.runs) return false
        if (target == null && text.isNullOrBlank()) return false
        action {
            client.changeVersion(thread, run.id, target, text, thoughts)
            val snapshot = checkedMainCloudSnapshot(thread.id, thread, client.getThread(thread.id))
            if (current() && api === client) activate(snapshot.thread, snapshot.runs)
        }
        return true
    }

    fun branch(run: CloudChatRun, replacement: String? = null, context: JsonObject? = null): Boolean {
        val client = api ?: return false
        val thread = remote ?: return false
        val displayed = state.value
        if (!mutableTarget() || !client.richTurns || displayed.runs.none { it == run } ||
            (replacement != null && (context == null || !displayed.cloudModelReady))) return false
        if (replacement != null && client.turnVersions) {
            val body = CloudChatDraft(UUID.randomUUID().toString(), thread.revision, replacement,
                displayed.displayedCloudModelId, context = context, replaceRunId = run.id)
            draft = body
            data.update { it.copy(unresolved = true) }
            action(generating = true) { submit(client, thread, body) }
            return true
        }
        action {
            val fork = client.branch(thread, run, inclusive = replacement == null)
            val snapshot = checkedMainCloudSnapshot(fork.id, fork, client.getThread(fork.id))
            if (!current() || api !== client) return@action
            // An account grant is scoped to the original thread. Forks keep
            // legacy local picks only on services without account skill support.
            if (accountSkills == null) skillsByThread[thread.id]?.let { skillsByThread[fork.id] = it }
            else data.update { it.copy(skillSyncFailed = false) }
            activate(snapshot.thread, snapshot.runs)
            if (replacement == null || snapshot.thread.revision != fork.revision || snapshot.thread.archived) return@action
            val body = CloudChatDraft(UUID.randomUUID().toString(), fork.revision, replacement, displayed.displayedCloudModelId, context = context)
            draft = body
            data.update { it.copy(unresolved = true, generating = true, pendingInput = replacement) }
            submit(client, fork, body)
        }
        return true
    }

    fun send(text:String, context: JsonObject? = null):Boolean{
        val client=api?:return false;val t=remote?:return false
        if(!mutableTarget()||!supportsMainCloudDraft(text,false,false,client.runInputMaxUtf8Bytes)||
            !state.value.cloudModelReady)return false
        if (client.richTurns != (context != null)) return false
        val selectedModels = state.value.selectedCloudModelIds
        val model = selectedModels.singleOrNull() ?: if (selectedModels.size > 1) null else if (context == null) state.value.cloudModelId else state.value.displayedCloudModelId
        val body = CloudChatDraft(UUID.randomUUID().toString(), t.revision, text.trim(), model, context = context,
            modelConfigIds = selectedModels.takeIf { it.size > 1 })
        if (context == null && encodeCloudRunDraft(body,client.runInputMaxUtf8Bytes)==null) return false
        dismissContinuation()
        draft=body
        data.update { it.copy(unresolved = true, pendingInput = text.trim()) }
        action(generating=true){submit(client,t,body)};return true
    }
    fun recover(retry:Boolean){
        val client=api?:return;val t=remote?:return;val body=draft?:return
        if(!state.value.selected||state.value.busy)return
        action(generating=true,missing=t.id){
            val snap=checkedMainCloudSnapshot(t.id,t,client.getThread(t.id))
            if(!current()||api!==client)return@action
            if(snap.thread.archived)throw IOException("Archived cloud conversation")
            val existing=snap.runs.filter{it.clientTurnId==body.clientTurnId}
            if(existing.isNotEmpty()){
                val expectedModels = body.modelConfigIds?.toSet() ?: body.modelConfigId?.let(::setOf)
                if(existing.any { it.input!=body.input || expectedModels != null && it.modelConfigId !in expectedModels } ||
                    expectedModels != null && existing.mapNotNull { it.modelConfigId }.toSet() != expectedModels ||
                    accepted!=null && existing.none { it.id==accepted }) throw IOException("Mismatched receipt")
                accepted=existing.first().id
                activate(snap.thread,snap.runs)
                pendingRuns.clear(); pendingRuns.addAll(existing.map { it.id })
                kotlinx.coroutines.coroutineScope {
                    existing.map { recovered -> launch {
                        try { follow(client,recovered,body) }
                        catch (cancel: CancellationException) { throw cancel }
                        catch (failure: Exception) {
                            if (current()) { publish(recovered.copy(status="interrupted")); explain("模型 ${recovered.modelConfigId ?: recovered.id} 的运行未完成：${failure.message ?: "连接错误"}") }
                        } finally { complete(recovered.id) }
                    } }.joinAll()
                }
            }else if (snap.thread.revision > body.expectedRevision) {
                activate(snap.thread, snap.runs)
                complete()
                explain("会话已更新，请检查当前版本。")
            }else if(retry&&accepted==null&&snap.thread.revision==body.expectedRevision)submit(client,t,body)
            else explain("未确认发送，不会自动重发。")
        }
    }
    fun stop() = stop(state.value.peerStopTarget)

    fun stop(peer: PeerRunTarget?) {
        val client = api ?: return
        val value = state.value
        val first = if (peer != null) {
            // A delayed click must never cancel a different account, thread or subsequent turn.
            if (peer != value.peerStopTarget || draft != null || accepted != null || remote?.id != peer.threadId) return
            peerSubscription?.cancel()
            connections?.endApproval(client, peer.runId)
            value.runs.single { it.id == peer.runId }
        } else {
            if (value.peerRunActive) return
            val local = value.runs.lastOrNull { it.id == accepted }
            if (!value.generating && local?.status !in active) return
            serial++
            work?.cancel()
            data.update { it.copy(busy = false, generating = false) }
            if (local == null) {
                explain("已停止等待，服务器是否收到仍未确认。")
                return
            }
            local
        }
        action {
            try {
                val reply = client.cancelRun(first.id)
                if (!current() || api !== client) return@action
                if (reply.id != first.id || reply.clientTurnId != first.clientTurnId || reply.input != first.input ||
                    reply.lastSeq < first.lastSeq || reply.status !in statuses || reply.status in active
                ) throw IOException("Invalid cancel result")
                val stopped = first.applyCancellation(reply)
                publish(stopped)
                confirmTerminal(client, stopped)
            } catch (error: Exception) {
                if (peer != null && current()) data.update { it.copy(snapshotFresh = false) }
                throw error
            }
        }
    }
    fun dismissContinuation(){
        panel++;data.update{it.copy(continuationOpen=false,sourceRefs=null,sourceQuote=null,selectionKnown=false,memorySelection=null,continuationAnswer=null,continuationQuote=null)}
    }
    private fun panelRequest(block:suspend(CloudChatClient,CloudChatThread,()->Boolean)->Unit){
        val client=api?:return;val t=remote?:return
        if(!mutableTarget()||!state.value.allowsContinuation||t.memoryEnabled!=true)return
        val epoch=++panel;data.update{it.copy(continuationOpen=true,continuationAnswer=null,continuationQuote=null)}
        action{
            fun valid()=current()&&panel==epoch&&api===client&&remote==t
            block(client,t,::valid)
        }
    }
    private fun projectSelection(selection:CloudMemorySelection?){data.update{it.copy(selectionKnown=true,memorySelection=selection)}}
    fun loadContinuation()=panelRequest{c,t,now->
        data.update{it.copy(selectionKnown=false,memorySelection=null,sourceRefs=null,sourceQuote=null)}
        val selection=c.getMemorySelection(t.id);if(now())projectSelection(selection)
    }
    fun discoverSources()=panelRequest{c,t,now->
        data.update{it.copy(sourceRefs=null,sourceQuote=null)}
        val refs=c.listMemorySources(t.id,t.revision);if(now())data.update{it.copy(sourceRefs=refs)}
    }
    fun inspectSource(ref:CloudChatSourceRef){
        if(state.value.sourceRefs?.contains(ref)!=true)return
        panelRequest{c,t,now->
            data.update{it.copy(sourceQuote=null)}
            val quote=c.getMemorySource(t.id,t.revision,ref);if(now())data.update{it.copy(sourceQuote=quote)}
        }
    }
    fun grantContinuation(ref:CloudChatSourceRef){
        val verified=state.value.sourceQuote?.takeIf{it.source==ref}?:return
        if(state.value.sourceRefs?.contains(ref)!=true)return
        panelRequest{c,t,now->
            data.update{it.copy(selectionKnown=false,memorySelection=null)}
            val prior=c.getMemorySelection(t.id)
            if(!now()||state.value.sourceQuote!=verified)return@panelRequest
            if(prior!=null){projectSelection(prior);explain("请先撤销已有授权。");return@panelRequest}
            val expected=c.grantMemorySelection(t.id,t.revision,ref)
            if(!now())return@panelRequest
            val after=c.getMemorySelection(t.id)
            if(now()){
                projectSelection(after);data.update{it.copy(sourceRefs=null,sourceQuote=null)}
                if (after != expected) explain("续聊授权已变化。")
            }
        }
    }
    fun askContinuation(question:String):Boolean{
        val selection=state.value.composerContinuation?:return false
        if(!mutableTarget()||!validSourceQuestion(question))return false
        panelRequest{c,t,now->
            data.update{it.copy(selectionKnown=false,memorySelection=null,sourceRefs=null,sourceQuote=null)}
            val before=c.getMemorySelection(t.id)
            if(!now())return@panelRequest
            if(before!=selection){projectSelection(before);explain("续聊授权已变化，未提交问题。");return@panelRequest}
            val answer=c.askMemoryContinuation(t.id,t.revision,selection,question)
            if(!now())return@panelRequest
            val after=c.getMemorySelection(t.id)
            if(now()){projectSelection(after);if(after==selection)data.update{it.copy(continuationAnswer=answer)}
                else explain("续聊授权已变化，未显示答复。")}
        }
        return true
    }
    fun inspectContinuationCitation(displayed: CloudMemoryQuestionAnswer){
        val snapshot=state.value
        val selection=snapshot.memorySelection?.takeIf{snapshot.selectionKnown}?:return
        if(!snapshot.continuationOpen||snapshot.continuationAnswer!=displayed||
            continuationCitation(selection,displayed)==null)return
        panelRequest{client,target,now->
            // Withhold the old answer and quote until the same active grant is confirmed twice.
            data.update{it.copy(selectionKnown=false,memorySelection=null,sourceRefs=null,sourceQuote=null)}
            val verified=readContinuationCitation(selection,displayed,now,
                {client.getMemorySelection(target.id)},
                {client.getMemorySource(target.id,target.revision,it)})
            if(now()){
                if(verified!=null)data.update{it.copy(selectionKnown=true,memorySelection=selection,
                    continuationAnswer=displayed,continuationQuote=verified)}
                else explain("无法核对这条续聊原文，旧答复已隐藏。请刷新后重新核对授权。")
            }
        }
    }
    fun revokeContinuation(){
        val selection=state.value.memorySelection?.takeIf{state.value.selectionKnown}?:return
        panelRequest{c,t,now->
            data.update{it.copy(selectionKnown=false,memorySelection=null,sourceRefs=null,sourceQuote=null)}
            c.revokeMemorySelection(t.id,selection)
            if(!now())return@panelRequest
            val snap=checkedMainCloudSnapshot(t.id,t,c.getThread(t.id))
            val after=c.getMemorySelection(t.id)
            if(now()){activate(snap.thread,snap.runs,true);projectSelection(after);explain("原续聊授权已撤销。")}
        }
    }
    private inner class Operation(private val nonce:Long){
        fun current()=nonce==serial
        fun publish(run:CloudChatRun){data.update{v->
            if(!current())v else if(v.runs.none{it.id==run.id})v.copy(pendingInput=null,runs=v.runs+run)
            else v.copy(runs=v.runs.map{if(it.id==run.id)run else it})
        }}
        val pendingRuns = mutableSetOf<String>()
        fun complete(runId: String? = null) {
            if (runId != null) pendingRuns.remove(runId) else pendingRuns.clear()
            if (pendingRuns.isNotEmpty()) return
            accountSkills?.forgetTurn()
            draft = null
            accepted = null
            acceptedRuns = mutableSetOf()
            data.update { it.copy(unresolved = false, pendingInput = null, generating = false, busy = false) }
        }
        suspend fun submit(client:CloudChatClient,t:CloudChatThread,body:CloudChatDraft){
            // Freeze even an empty tool selection. A retry cannot silently gain new permissions.
            val request = if (body.mcpTools == null && client.supportsHostedMcp) {
                try {
                    body.copy(mcpTools = connections?.selectedTools(client).orEmpty())
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                    // No request was sent. Never silently turn a failed tool lookup into a text-only run.
                    if (current() && api === client) {
                        complete()
                        data.update { it.copy(rejectedInput = body.input, note = "未能加载工具，请检查工具设置后重试。") }
                    }
                    return
                }
            } else body
            if (!current()) return
            val selected = state.value.cloudModels.firstOrNull { it.id == request.modelConfigId }
            if (request.modelConfigIds?.size?.let { it > 1 } == true && (request.deviceInference == true || request.mcpTools?.any { it.startsWith("device:") } == true)) {
                complete(); explain("多模型运行暂不支持设备推理。"); return
            }
            val device = authorizedOllama?.takeIf { it.model == selected && linkedPlatform(it.model) != null }
            if (selected?.onDevice == true && device == null) {
                complete()
                explain("请在本机授权 Ollama 后重试。")
                return
            }
            val frozen = if (device != null) request.copy(deviceInference = true) else request
            // This includes an explicit retry after a lost acknowledgement. Never
            // replay a frozen skill prompt if its package or session was revoked.
            try {
                accountSkills?.verifySubmission(t.id, frozen.context)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                if (current()) {
                    complete()
                    data.update { it.copy(skillSyncFailed = true, rejectedInput = frozen.input) }
                }
                return
            }
            if (!current()) return
            draft = frozen
            val result = try {
                client.createRun(t.id, frozen)
            } catch (error: CloudChatHttpException) {
                if (current() && error.status in setOf(400, 404, 409, 413, 422)) {
                    complete()
                    data.update { it.copy(rejectedInput = request.input) }
                }
                throw error
            }
            if(!current())return
            if(result.revision<=body.expectedRevision)throw IOException("Invalid receipt revision")
            val bumpedThread = t.copy(revision = result.revision, updatedAt = Instant.now().epochSecond)
            remote = bumpedThread
            data.update { row ->
                row.copy(
                    threads = row.threads.map { existing -> if (existing.id == bumpedThread.id) bumpedThread else existing }
                        .sortedByActivity()
                )
            }
            request.replaceRunId?.let { anchor ->
                data.update { row -> row.copy(runs = row.runs.takeWhile { it.id != anchor }) }
            }
            val runs = result.acceptedRuns
            if (device != null && runs.size != 1) throw IOException("Device inference cannot fan out to multiple models")
            pendingRuns.clear()
            pendingRuns.addAll(runs.map { it.id })
            kotlinx.coroutines.coroutineScope {
                runs.map { acceptedRun -> launch {
                    try {
                        if (device == null || !acceptedRun.isStreaming) {
                            follow(client, acceptedRun, frozen)
                        } else {
                            val relay = launch(Dispatchers.IO) {
                                try { device.serve { client.deviceFrame(acceptedRun.id, it) } }
                                catch (cancel: CancellationException) { throw cancel }
                                catch (_: Exception) { /* The terminal snapshot determines success. */ }
                            }
                            try { follow(client, acceptedRun, frozen) } finally { relay.cancel() }
                        }
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (failure: Exception) {
                        if (current()) {
                            publish(acceptedRun.copy(status = "interrupted"))
                            explain("模型 ${acceptedRun.modelConfigId ?: acceptedRun.id} 的运行未完成：${failure.message ?: "连接错误"}")
                        }
                    } finally { complete(acceptedRun.id) }
                } }.joinAll()
            }
        }
        suspend fun follow(client:CloudChatClient,base:CloudChatRun,body:CloudChatDraft){
            if(base.clientTurnId!=body.clientTurnId||base.input!=body.input||
                state.value.runs.any{it.id==base.id&&it.lastSeq>base.lastSeq})throw IOException("Bad receipt")
            acceptedRuns.add(base.id)
            if (accepted == null) accepted = base.id
            publish(base)
            if (base.status !in active) { confirmTerminal(client, base); return }
            if (client.richTurns) {
                val opened = remote ?: return
                val snapshot = recoverCloudPeerRun(opened, base, client::followRun, client::getThread,
                    resumeApproval = { connections?.resumeApproval(client, it) },
                    onEvent = { if (current()) connections?.event(client, it) },
                    endApproval = { connections?.endApproval(client, it) },
                    publish = { if (current()) publish(it) })
                if (current() && api === client) {
                    activate(snapshot.thread, snapshot.runs)
                }
                return
            }
            var cursor=base
            val throttler = CloudRunPublishThrottler({ if (current()) publish(it) })
            try {
                if (base.status == "running" && base.lastSeq > 1) connections?.resumeApproval(client, base.id)
                client.followRun(base.id,base.lastSeq) { event ->
                    if (current()) {
                        cursor = cursor.applyEvent(event)
                        connections?.event(client, event)
                        throttler.onEvent(event, cursor)
                    }
                }
            } finally {
                throttler.flush()
                connections?.endApproval(client, base.id)
            }
            if (current()) {
                if (cursor.status in active) explain("连接中断；可核对同一回合。")
                else confirmTerminal(client, cursor)
            }
        }

        suspend fun confirmTerminal(client: CloudChatClient, terminal: CloudChatRun) {
            val opened = remote
            if ((client.supportsDeviceSessions || state.value.peerRunActive) && opened != null) {
                val snapshot = checkedMainCloudSnapshot(opened.id, opened, client.getThread(opened.id))
                if (!current() || api !== client) return
                val authoritative = snapshot.runs.singleOrNull { it.id == terminal.id }
                if (authoritative == null || authoritative.clientTurnId != terminal.clientTurnId ||
                    authoritative.input != terminal.input || authoritative.status != terminal.status ||
                    authoritative.lastSeq < terminal.lastSeq || authoritative.modelConfigId != terminal.modelConfigId
                ) throw IOException("Cloud terminal turn not confirmed")
                activate(snapshot.thread, snapshot.runs.map {
                    if (it.id == terminal.id) it.withLiveDetails(terminal) else it
                })
            }
        }
    }
    private fun Exception.rejectsSession(): Boolean = this is CloudSessionRejected ||
        this is CloudChatHttpException && (status == 401 || code == "account_changed")

    private fun invalidateSession(authenticating: Boolean) {
        val requireLogin = state.value.connected || state.value.restorePending || state.value.needsLogin || state.value.cacheHydrated
        api?.clearSession()
        clearPersistentCachesAsync()
        clear()
        if (requireLogin) data.update { it.copy(needsLogin = true) }
        val removed = sessionStore?.clear() != false
        explain(when {
            !removed -> "无法清理旧设备登录，请重试退出。"
            authenticating -> "未能登录，请检查邮箱和密码。"
            else -> "云端会话已失效，请重新登录。"
        })
    }

    private fun action(generating:Boolean=false,missing:String?=null,authenticating:Boolean=false,run:suspend Operation.()->Unit){
        if(state.value.busy)return
        val job=Operation(++serial);data.update{it.copy(busy=true,generating=generating,note="")}
        work=scope.launch{
            try{job.run()}catch(cancelled:CancellationException){throw cancelled}
            catch(err:Exception){
                if(job.current()){
                    val failure=err as? CloudChatHttpException
                    val status=failure?.status
                    if (err.rejectsSession()) {
                        invalidateSession(authenticating)
                    } else if (authenticating && !state.value.connected) {
                        explain(when (status) {
                            400, 422 -> "请检查邮箱、密码和注册信息。如果已有账号，请直接登录。"
                            403 -> "此账号或邀请码不可用，请检查后重试。"
                            429 -> "操作过于频繁，请稍后重试。"
                            else -> "暂时无法确认登录结果，请检查网络或稍后重试。"
                        })
                    } else if (state.value.restorePending) {
                        explain("暂时无法连接云端；已保留此设备的登录，可重试。")
                    } else {
                        data.update{it.copy(accountRecall=null)}
                        if(status==404&&failure.code=="not_found"&&missing!=null){
                            if(remote?.id==missing){draft=null;accepted=null;acceptedRuns=mutableSetOf();deactivate()}
                            data.update{it.copy(unresolved=draft!=null,threads=it.threads.filterNot{t->t.id==missing})}
                        }
                        if(status==409)data.update{it.copy(snapshotFresh=false)}
                        explain(when {
                            status == 400 && failure?.code == "invalid_password" -> "当前密码不正确，请检查后重试。"
                            status == 400 -> "请检查输入内容或参数格式后重试。"
                            status == 404 -> "找不到会话或模型，请刷新。"
                            status == 409 -> "内容已变化，请刷新后重试。"
                            status == 429 -> "操作过于频繁，请稍后重试。"
                            status == 503 -> "服务暂不可用，请稍后重试。"
                            status == 413 || status == 422 -> "消息超出模型可用长度，请缩短内容或减少附件。"
                            else -> "暂时无法确认结果，请检查网络。"
                        })
                    }
                }
            }finally{if(job.current())data.update{it.copy(busy=false,generating=false,threadLoading=false)}}
        }
    }
}
