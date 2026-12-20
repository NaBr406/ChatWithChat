package cn.nabr.chatwithchat.presentation.ui.chat

import cn.nabr.chatwithchat.data.cloud.*
import cn.nabr.chatwithchat.data.database.entity.PlatformV2
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val defaultCloudOrigin = CloudChatOrigin.parse("https://127.0.0.1:8787")

internal data class MainCloudState(
    val selected: Boolean = false,
    val connected: Boolean = false,
    val restorePending: Boolean = false,
    val accountEpoch: Long = 0,
    val registrationOffer: CloudRegistrationOffer? = null,
    val devicesAvailable: Boolean = false,
    val devices: List<CloudDeviceInfo>? = null,
    val byok: Boolean = false,
    val byokProtocols: Set<String> = emptySet(),
    val cloudModels: List<CloudModelRef> = emptyList(),
    val cloudModelId: String? = null,
    val answerRoleAvailable: Boolean = false,
    val answerRole: CloudAnswerRole? = null,
    val nativeMemoryRoles: Set<String> = emptySet(),
    val nativeMemory: CloudNativeMemory? = null,
    val autoSyncPlatformUids: Set<String> = emptySet(),
    val origin: String = defaultCloudOrigin.canonical,
    val privateTrust: Boolean = false,
    val profileInvalid: Boolean = false,
    val restoredProfile: Boolean = false,
    val memoryAvailable: Boolean? = null,
    val deleteAvailable: Boolean? = null,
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
    val note: String = "",
    val runs: List<CloudChatRun> = emptyList()
) {
    val displayedCloudModelId: String? get() = cloudModelId ?: answerRole?.modelConfigId
    val cloudModelReady: Boolean get() = !byok || cloudModels.any { it.id == displayedCloudModelId }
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
private val statuses = active + setOf("succeeded","cancelled","interrupted")
internal fun checkedMainCloudSnapshot(id:String, before:CloudChatThread?, snapshot:CloudChatSnapshot):CloudChatSnapshot {
    val t=snapshot.thread
    if(t.id!=id || t.revision<0 || t.title.isBlank() ||
        (before?.id==id && t.revision<before.revision) ||
        snapshot.runs.distinctBy{it.id}.size!=snapshot.runs.size ||
        snapshot.runs.distinctBy{it.clientTurnId}.size!=snapshot.runs.size ||
        snapshot.runs.any{!it.id.matches(remoteUuid)||it.status !in statuses||it.lastSeq<1})
        throw IOException("Invalid or stale cloud snapshot")
    return snapshot
}
internal fun cloudRunMemoryLabel(run: CloudChatRun, memoryAvailable: Boolean?): String? {
    if (run.accountMemoryUsed == true) {
        return "本轮已提供账号记忆".takeIf { run.status == "succeeded" }
    }
    if (memoryAvailable == false) return null
    return when (run.memoryState) {
        "observed" -> "本轮收到云端观察上下文"
        "recent" -> "本轮使用此会话近期原文"
        "partial" -> "本轮上下文已按模型窗口节选"
        "degraded" -> "记忆整理暂不可用，本轮优先使用近期原文"
        "off" -> "本轮云端记忆未开启"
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
    private val migrate: (suspend (String, CloudChatClient) -> LegacyResult)? = null,
    val connections: AccountConnections? = null,
    private val legacyMigration: AutomaticLegacyMigration? = null,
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
    private var accountEpoch = 0L
    private val data=MutableStateFlow(disconnectedState(false))
    val state=data.asStateFlow()
    private var api:CloudChatClient?=null
    private var remote:CloudChatThread?=null
    private var draft:CloudChatDraft?=null
    private var accepted:String?=null
    private var work:Job?=null
    private var migration: Job? = null
    @Volatile private var serial=0L
    private var panel=0L
    private var accountRecallFloor: CloudAccountRecall? = null
    private var modelLinks: List<CloudModelLink> = emptyList()

    fun selectCloud() {
        data.update { it.copy(selected = true) }
        if (state.value.busy) return
        if (api == null && state.value.restorePending) restoreSavedSession()
    }

    /** Initial startup and deliberate retry use the same server-authoritative verification. */
    fun restoreSavedSession() {
        val storage = sessionStore ?: return
        if (state.value.busy || api != null || profileInvalid) return
        val selectedProfile = profile
        action {
            when (val saved = withContext(Dispatchers.IO) { storage.read(selectedProfile) }) {
                MainCloudSessionRead.Missing -> data.update { it.copy(restorePending = false) }
                MainCloudSessionRead.Invalid -> {
                    storage.clear()
                    data.update { it.copy(restorePending = false, note = "已保存的登录已失效，请重新登录。") }
                }
                MainCloudSessionRead.Unavailable -> data.update {
                    it.copy(restorePending = true, note = "暂时无法读取此设备登录，请重试。")
                }
                is MainCloudSessionRead.Valid -> {
                    if (!current() || profile !== selectedProfile) return@action
                    data.update { it.copy(restorePending = true) }
                    val client = CloudChatClient.resumeAccount(selectedProfile, saved.value)
                    installAccount(client, selectedProfile, saved.value.modelLinks)
                }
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
        clear()
        // Detach locally; switching origins is not a sign-out or retry to the old host.
        previous?.clearSession()
        explain("已切换云端连接。旧账号视图、待发和续聊已清空，请重新登录。")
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

    private suspend fun Operation.installAccount(client: CloudChatClient, selectedProfile: MainCloudProfile,
        links: List<CloudModelLink> = emptyList()) {
        if (!current() || profile !== selectedProfile) {
            client.clearSession()
            return
        }
        api = client
        modelLinks = links
        var note = "已登录。"
        if (client.supportsDeviceSessions && sessionStore != null) {
            val saved = client.resumableSession()
            val retained = saved != null && withContext(Dispatchers.IO) {
                if (!current()) false else runCatching {
                    if (!restoredProfile) profileStore?.write(selectedProfile)
                    sessionStore.write(selectedProfile, MainCloudSavedSession(saved.accountScope, saved.cookie, links))
                }.isSuccess
            }
            if (!retained) note = "已登录，本次会话无法在重启后保留。"
        }
        if (!current() || api !== client) return
        data.update { it.copy(connected = true, restorePending = false, registrationOffer = null,
            devicesAvailable = client.devicesAvailable, byok = client.supportsByok, byokProtocols = client.byokProtocols,
            answerRoleAvailable = client.answerRoleAvailable, nativeMemoryRoles = client.nativeMemoryRoles,
            autoSyncPlatformUids = modelLinks.mapTo(mutableSetOf()) { it.platformUid },
            memoryAvailable = client.memoryAvailable, deleteAvailable = client.deleteAvailable,
            continuationAvailable = client.continuationAvailable, accountRecallAvailable = client.accountRecallAvailable,
            accountMemoryControls = client.accountMemoryControls,
            runInputMaxUtf8Bytes = client.runInputMaxUtf8Bytes, note = note) }
        startLegacyMigration(client, selectedProfile)
        if (client.supportsDeviceSessions) {
            val threads = client.listThreads()
            if (current() && api === client) data.update { it.copy(threadsLoaded = true, threads = threads) }
        }
        if (client.supportsByok) refreshCloudModelState(client) { current() }
        if (client.accountRecallAvailable && client.nativeMemoryRoles.isEmpty()) {
            val preference = client.getAccountRecall()
            if (current() && api === client) publishAccountRecall(preference)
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
                explain("已退出选定设备。")
            }
        }
    }

    private suspend fun refreshCloudModelState(client: CloudChatClient, current: () -> Boolean) {
        val models = client.listModels()
        if (!current() || api !== client) return
        data.update { state ->
            state.copy(cloudModels = models, cloudModelId = state.cloudModelId?.takeIf { id -> models.any { it.id == id } },
                answerRole = null, nativeMemory = null)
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
    }

    fun refreshCloudModels() {
        val client = api?.takeIf { it.supportsByok } ?: return
        if (!state.value.busy) action { refreshCloudModelState(client) { current() } }
    }

    fun chooseCloudModel(id: String) {
        val state = state.value
        if (!state.byok || state.busy || state.cloudModels.none { it.id == id }) return
        data.update { it.copy(cloudModelId = id) }
    }

    fun useAccountAnswerModel() {
        val value = state.value
        if (value.connected && value.answerRoleAvailable && !value.busy)
            data.update { it.copy(cloudModelId = null) }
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
                    explain("云端设置或模型已变更。本次未重试，请重新检查。")
                }
                return@action
            }
            if (current() && api === client) {
                refreshCloudModelState(client) { current() }
                if (current()) explain(if (state.value.answerRole == acknowledged)
                    "已同步默认答复模型。" else "已重新读取云端默认模型，请检查。")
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
                if (current()) explain(if (synced != null && synced.revision == acknowledged.revision &&
                    synced.enabled == acknowledged.enabled && synced.sourceRecall == sourceRecall &&
                    synced.observerModelConfigId == observer?.id &&
                    synced.reflectorModelConfigId == reflector?.id) {
                    if (enabling) "已启用账号云记忆。" else "已关闭账号云记忆。"
                } else "已重新读取云记忆设置，请检查。")
            }
        }
    }

    fun prepareModelUpload(platform: PlatformV2, model: String): CloudModelUploadConsent? {
        val v = state.value
        if (!v.connected || !v.byok || v.busy) return null
        val plan = prepareCloudModel(platform, model, v.byokProtocols) ?: return null
        return CloudModelUploadConsent(plan, profile.origin.canonical, serial)
    }

    fun uploadModel(consent: CloudModelUploadConsent, currentPlatform: PlatformV2, automatic: Boolean = false) {
        val client = api?.takeIf { it.supportsByok } ?: return
        val plan = prepareCloudModel(currentPlatform, consent.plan.upstreamModel, client.byokProtocols)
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
                    it.label == consent.plan.label && it.protocol == consent.plan.protocol }) {
                explain("同名云模型已经存在。没有重复上传密钥。")
                refreshCloudModelState(client) { current() }
                return@action
            }
            val created = client.addModel(consent.plan, key)
            if (!current() || api !== client) return@action
            refreshCloudModelState(client) { current() }
            if (!current() || api !== client) return@action
            if (state.value.cloudModels.none { it == created }) {
                explain("云端已接受配置，列表尚未核对，请刷新。")
                return@action
            }
            val autoSaved = automatic && persistModelLinks(client,
                modelLinks + CloudModelLink(consent.plan.platformUid, created))
            if (current()) explain(when {
                autoSaved -> "模型已同步。此设备以后修改这个密钥时，会同步到同一云模型。"
                automatic -> "模型已同步。未保存自动同步授权。"
                else -> "模型已同步，现在可以在云聊天里选择。"
            })
        }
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
            if (current()) explain(if (saved) "已关闭此平台的自动同步。" else "无法核对自动同步设置，未更改。")
        }
    }

    /** Only invoked after the user changes this specific local API key. Never queues or replays. */
    fun autoSyncChangedKey(platform: PlatformV2) {
        val client = api?.takeIf { it.supportsByok && state.value.connected } ?: return
        val authorized = modelLinks.filter { it.platformUid == platform.uid }
        val key = platform.token ?: return
        if (!validCloudProviderKey(key) || authorized.isEmpty()) return
        if (state.value.busy) {
            explain("设备密钥已保存；云端忙，本次未自动同步。")
            return
        }
        action {
            val known = client.listModels()
            if (!current() || api !== client) return@action
            var changed = 0
            for (link in authorized) {
                val plan = prepareCloudModel(platform, link.ref.upstreamModel, client.byokProtocols)
                if (!current() || api !== client) return@action
                if (plan == null || plan.baseUrl != link.ref.baseUrl || plan.protocol != link.ref.protocol ||
                    known.none { it == link.ref }) continue
                val updated = client.rotateModel(link.ref, key)
                if (!current() || api !== client) return@action
                changed++
                if (!persistModelLinks(client, modelLinks.map { if (it == link) it.copy(ref = updated) else it })) {
                    explain("云端已接收密钥更新，但未能保存同步状态。不会自动重试。")
                    return@action
                }
            }
            refreshCloudModelState(client) { current() }
            if (current()) explain(when (changed) {
                0 -> "设备密钥已保存；授权范围或云端模型已变化，本次未同步。"
                authorized.size -> "设备与已授权云模型的密钥已更新。"
                else -> "部分云模型已更新；已变化的模型没有收到此密钥。"
            })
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
    }

    fun refreshAccountRecall() {
        val client = api?.takeIf { it.accountRecallAvailable } ?: return
        if (!state.value.selected) return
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
        state.value.takeIf { it.selected && it.connected && !it.busy && it.accountRecallAvailable }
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
                    explain("已重新核对账号召回状态，未重试更改。")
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
        connections?.clear()
        migration?.cancel()
        migration = null
        serial++;panel++;accountEpoch++;work?.cancel();work=null;api=null;remote=null;draft=null;accepted=null
        accountRecallFloor = null
        modelLinks = emptyList()
        data.value = disconnectedState(state.value.selected)
    }
    fun close(){api?.clearSession();clear()}
    fun disconnect() {
        if (state.value.busy) return
        val previous = api
        val cached = if (previous == null && state.value.restorePending) sessionStore?.read(profile) else null
        val oldProfile = profile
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
                if (current()) explain(if (removed) "已退出云端。" else "服务端已退出；未能清理本机存储。")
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
        dismissContinuation();remote=null
        data.update{it.copy(conversation=false,conversationId=null,conversationTitle=null,memoryEnabled=null,temporary=false,
            archived=false,peerRunActive=false,snapshotFresh=false,deleteUnconfirmed=false,runs=emptyList())}
    }
    private fun activate(t:CloudChatThread,runs:List<CloudChatRun>,keepPanel:Boolean=false){
        if(!keepPanel)dismissContinuation()
        remote=t
        data.update{row->row.copy(conversation=true,conversationId=t.id,conversationTitle=t.title,temporary=t.temporary,
            memoryEnabled=t.memoryEnabled.takeUnless { row.memoryAvailable == false },archived=t.archived,peerRunActive=runs.any{it.status in active && it.id!=accepted},
            snapshotFresh=true,deleteUnconfirmed=false,runs=runs.takeLast(50),
            threads=if(!row.threadsLoaded)row.threads else listOf(t)+row.threads.filterNot{it.id==t.id})}
    }
    fun create() = createThread(false)

    fun createTemporary() = createThread(true)

    private fun createThread(temporary: Boolean) {
        val client=api?:return;val v=state.value
        if(!v.selected||v.busy||draft!=null||v.createUnconfirmed||v.deleteUnconfirmed)return
        if (temporary && !client.accountMemoryControls) return
        deactivate();data.update{it.copy(createUnconfirmed=true)}
        action{
            val t = client.createThread(if (temporary) "临时云会话" else "Android 云端会话", temporary)
            if(current()&&api===client){
                checkedMainCloudSnapshot(t.id,null,CloudChatSnapshot(t,emptyList()))
                if(!t.id.matches(remoteUuid))throw IOException("Invalid conversation")
                val saved = if (client.supportsDeviceSessions) checkedMainCloudSnapshot(t.id, t, client.getThread(t.id))
                    else CloudChatSnapshot(t, emptyList())
                if (temporary && client.atomicTemporaryThreads && !saved.thread.temporary) throw IOException("Temporary exclusion changed")
                if (current() && api === client) {
                    activate(saved.thread, saved.runs)
                    val note = if (temporary) "此会话不参与长期记忆。聊天记录仍保存在云端，可手动删除。" else "已创建云会话。"
                    data.update { it.copy(createUnconfirmed = false, note = note) }
                    if (client.answerRoleAvailable || client.nativeMemoryRoles.isNotEmpty())
                        refreshCloudModelState(client) { current() }
                }
            }
        }
    }
    // Not a composer operation. Navigation and new turns must not cancel an import;
    // logout or changing the server must cancel it, including in-flight HTTP calls.
    private fun startLegacyMigration(client: CloudChatClient, target: MainCloudProfile) {
        val account = client.migrationScope() ?: client.connectionScope() ?: return
        val owner = legacyDigest("${target.origin.canonical}\n$account")
        if (legacyMigration != null) connections?.attach(client, target.origin.canonical, owner, legacyMigration)
        val run = migrate ?: return
        if (client.migrationScope() == null) return
        val epoch = accountEpoch
        fun current() = accountEpoch == epoch && api === client && client.migrationScope() == account
        migration = scope.launch {
            for (wait in listOf(0L, 3_000L, 20_000L)) {
                kotlinx.coroutines.delay(wait)
                if (!current()) return@launch
                val result = try {
                    withContext(Dispatchers.IO) { run(owner, client) }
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
                        val threads = client.listThreads()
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
        }
    }

    fun refreshThreadList(){
        val client=api?:return
        if(!state.value.selected||state.value.busy)return
        dismissContinuation()
        action{
            val threads=client.listThreads()
            if(!current()||api!==client)return@action
            val r=remote
            if(r!=null){
                val listed=threads.firstOrNull{it.id==r.id}
                if(listed==null) data.update{it.copy(snapshotFresh=false,runs=emptyList())}
                else if(listed.revision>r.revision) data.update{it.copy(snapshotFresh=false)}
            }
            data.update{it.copy(threadsLoaded=true,threads=threads,note="已刷新此账号的云会话。")}
        }
    }
    fun openThread(threadId:String){
        val client=api?:return;val v=state.value
        if(!v.selected||v.busy||draft!=null||v.deleteUnconfirmed||v.threads.none{it.id==threadId})return
        val before=remote
        if(before?.id!=threadId)deactivate() else {dismissContinuation();data.update{it.copy(snapshotFresh=false)}}
        action(missing=threadId){
            val snap=checkedMainCloudSnapshot(threadId,before,client.getThread(threadId))
            if (current() && api === client) {
                activate(snap.thread, snap.runs)
                data.update { it.copy(createUnconfirmed = false) }
                if (client.answerRoleAvailable || client.nativeMemoryRoles.isNotEmpty())
                    refreshCloudModelState(client) { current() }
                if (current()) explain("已打开云会话。")
            }
        }
    }
    fun refreshOpenedThread(){
        val client=api?:return;val t=remote?:return
        if(!state.value.selected||state.value.busy||draft!=null)return
        dismissContinuation();data.update{it.copy(snapshotFresh=false)}
        action(missing=t.id){
            val snap=checkedMainCloudSnapshot(t.id,t,client.getThread(t.id))
            if (current() && api === client && remote?.id == t.id) {
                activate(snap.thread, snap.runs)
                if (client.answerRoleAvailable || client.nativeMemoryRoles.isNotEmpty())
                    refreshCloudModelState(client) { current() }
                if (current()) explain("已刷新服务器会话。")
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
                    deactivate()
                    data.update { it.copy(threads = it.threads.filterNot { r -> r.id == t.id }) }
                    if (client.nativeMemoryRoles.isNotEmpty()) refreshCloudModelState(client) { current() }
                    if (current()) explain("服务器已确认删除此云会话。")
                }
            }
        }
    }
    fun draftFitsCurrentWire(text: String): Boolean {
        val revision = remote?.revision ?: Int.MAX_VALUE
        val draft = CloudChatDraft("00000000-0000-0000-0000-000000000000", revision, text.trim(), state.value.cloudModelId)
        return encodeCloudRunDraft(draft, api?.runInputMaxUtf8Bytes) != null
    }

    fun send(text:String):Boolean{
        val client=api?:return false;val t=remote?:return false
        if(!mutableTarget()||!supportsMainCloudDraft(text,false,false,client.runInputMaxUtf8Bytes)||
            !state.value.cloudModelReady)return false
        val body=CloudChatDraft(UUID.randomUUID().toString(),t.revision,text.trim(),state.value.cloudModelId)
        if (encodeCloudRunDraft(body,client.runInputMaxUtf8Bytes)==null) return false
        dismissContinuation()
        draft=body
        data.update{it.copy(unresolved=true)}
        action(generating=true){submit(client,t,body)};return true
    }
    fun recover(retry:Boolean){
        val client=api?:return;val t=remote?:return;val body=draft?:return
        if(!state.value.selected||state.value.busy)return
        action(generating=true,missing=t.id){
            val snap=checkedMainCloudSnapshot(t.id,t,client.getThread(t.id))
            if(!current()||api!==client)return@action
            if(snap.thread.archived)throw IOException("Archived cloud conversation")
            val existing=snap.runs.singleOrNull{it.clientTurnId==body.clientTurnId}
            if(existing!=null){
                if(existing.input!=body.input||(accepted!=null&&accepted!=existing.id)||
                    (body.modelConfigId!=null&&existing.modelConfigId!=body.modelConfigId))throw IOException("Mismatched receipt")
                accepted=existing.id
                activate(snap.thread,snap.runs)
                follow(client,existing,body)
            }else if(retry&&accepted==null&&snap.thread.revision==body.expectedRevision)submit(client,t,body)
            else explain("未确认发送，不会自动重发。")
        }
    }
    fun stop(){
        val client=api?:return
        val first=state.value.runs.lastOrNull{it.id==accepted}
        if(!state.value.generating&&first?.status !in active)return
        serial++;work?.cancel();data.update{it.copy(busy=false,generating=false)}
        if(first==null){explain("已停止等待，服务器是否收到仍未确认。");return}
        action{
            val reply=client.cancelRun(first.id)
            if(!current())return@action
            if(reply.id!=first.id||reply.clientTurnId!=first.clientTurnId||reply.input!=first.input||
                reply.lastSeq<first.lastSeq||reply.status !in statuses||reply.status in active)throw IOException("Invalid cancel result")
            publish(first.applyCancellation(reply))
            confirmTerminal(client, reply)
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
                explain(if(after==expected)"已核对续聊授权。" else "续聊授权已变化。")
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
            if(!current())v else if(v.runs.none{it.id==run.id})v.copy(runs=(v.runs+run).takeLast(50))
            else v.copy(runs=v.runs.map{if(it.id==run.id)run else it})
        }}
        fun complete(){draft=null;accepted=null;data.update{it.copy(unresolved=false)}}
        suspend fun submit(client:CloudChatClient,t:CloudChatThread,body:CloudChatDraft){
            val request = if (body.mcpTools == null) body.copy(mcpTools = connections?.selectedTools(client)) else body
            if (!current()) return
            draft = request
            val result=client.createRun(t.id,request)
            if(!current())return
            if(result.revision<=body.expectedRevision)throw IOException("Invalid receipt revision")
            remote=t.copy(revision=result.revision)
            follow(client,result.run,body)
        }
        suspend fun follow(client:CloudChatClient,base:CloudChatRun,body:CloudChatDraft){
            if(base.clientTurnId!=body.clientTurnId||base.input!=body.input||(accepted!=null&&accepted!=base.id)||
                state.value.runs.any{it.id==base.id&&it.lastSeq>base.lastSeq})throw IOException("Bad receipt")
            accepted=base.id;publish(base)
            if (base.status !in active) { confirmTerminal(client, base); return }
            var cursor=base
            try {
                if (base.status == "running" && base.lastSeq > 1) connections?.resumeApproval(client, base.id)
                client.followRun(base.id,base.lastSeq) { event ->
                    if (current()) {
                        cursor = cursor.applyEvent(event)
                        connections?.event(client, event)
                        publish(cursor)
                    }
                }
            } finally {
                connections?.endApproval(client, base.id)
            }
            if (current()) {
                if (cursor.status in active) explain("连接中断；可核对同一回合。")
                else confirmTerminal(client, cursor)
            }
        }

        suspend fun confirmTerminal(client: CloudChatClient, terminal: CloudChatRun) {
            val opened = remote
            if (client.supportsDeviceSessions && opened != null) {
                val snapshot = checkedMainCloudSnapshot(opened.id, opened, client.getThread(opened.id))
                if (!current() || api !== client) return
                val authoritative = snapshot.runs.singleOrNull { it.id == terminal.id }
                if (authoritative == null || authoritative.clientTurnId != terminal.clientTurnId ||
                    authoritative.input != terminal.input || authoritative.status != terminal.status ||
                    authoritative.lastSeq < terminal.lastSeq || authoritative.modelConfigId != terminal.modelConfigId
                ) throw IOException("Cloud terminal turn not confirmed")
                activate(snapshot.thread, snapshot.runs.map {
                    if (it.id == terminal.id) it.copy(accountMemoryUsed = terminal.accountMemoryUsed) else it
                })
            }
            if (current()) complete()
        }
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
                    if (status == 401 || failure?.code == "account_changed" || err is CloudSessionRejected) {
                        api?.clearSession()
                        clear()
                        val removed = sessionStore?.clear() != false
                        explain(when {
                            !removed -> "无法清理旧设备登录，请重试退出。"
                            authenticating -> "未能登录，请检查邮箱和密码。"
                            else -> "云端会话已失效，请重新登录。"
                        })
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
                            if(remote?.id==missing){draft=null;accepted=null;deactivate()}
                            data.update{it.copy(unresolved=draft!=null,threads=it.threads.filterNot{t->t.id==missing})}
                        }
                        if(status==409)data.update{it.copy(snapshotFresh=false)}
                        explain(when(status){
                            404->"云端请求不可访问。未改走直连。"
                            409->"云会话或授权版本已变化，请刷新。未改走直连。"
                            503->"云端服务暂不可用。未改走直连。"
                            else->"无法确认云端结果，不会自动重发或切换直连。"
                        })
                    }
                }
            }finally{if(job.current())data.update{it.copy(busy=false,generating=false)}}
        }
    }
}
