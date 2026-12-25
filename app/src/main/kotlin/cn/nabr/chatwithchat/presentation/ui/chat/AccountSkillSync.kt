package cn.nabr.chatwithchat.presentation.ui.chat

import cn.nabr.chatwithchat.data.cloud.CloudChatClient
import cn.nabr.chatwithchat.data.context.ContextWindowResolver
import cn.nabr.chatwithchat.data.repository.SettingRepository
import cn.nabr.chatwithchat.data.textskill.PendingTextSkillSelection
import cn.nabr.chatwithchat.data.textskill.SelectedTextSkill
import cn.nabr.chatwithchat.data.textskill.SkillInvocationSource
import cn.nabr.chatwithchat.data.textskill.TextSkillInvocationCandidate
import cn.nabr.chatwithchat.data.textskill.TextSkillInvocationCompiler
import cn.nabr.chatwithchat.data.textskill.TextSkillLimits
import cn.nabr.chatwithchat.data.textskill.TextSkillVariantKey
import cn.nabr.chatwithchat.data.textskill.sha256
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.put

@Serializable
private data class SkillVersions(val revision: Int, val libraryRevision: Int)

@Serializable
private data class DownloadedSkill(val id: String, val digest: String, val content: String)

// One instance per authenticated client. The only retained data are the catalog
// and binding versions. Package bodies are fetched for a preview or a single turn.
internal class AccountSkillSync(
    private val client: CloudChatClient,
    private val devices: (String) -> Map<String, SelectedTextSkill>,
    private val unavailable: () -> String,
    private val onFailure: (Exception) -> Unit,
    private val publish: (AccountSkillLibrary) -> Unit
) {
    private val lock = Mutex()
    private data class SessionVersion(val revision: Int, val bindings: List<AccountSkillBinding>)

    private val sessions = mutableMapOf<String, SessionVersion>()
    private val resolvedLocal = mutableMapOf<String, Set<String>>()
    private var closed = false
    private data class StagedTurn(
        val context: java.lang.ref.WeakReference<JsonObject>,
        val picks: List<TextSkillInvocationCandidate>,
        val localVersions: Set<String>
    )

    private val stagedTurns = mutableListOf<StagedTurn>()
    private var catalog = AccountSkillLibrary(0, emptyList())

    fun close() {
        closed = true
        sessions.clear()
        resolvedLocal.clear()
        synchronized(stagedTurns) { stagedTurns.clear() }
        catalog = AccountSkillLibrary(0, emptyList())
    }

    private suspend fun request(call: suspend CloudChatClient.() -> JsonObject): JsonObject {
        check(!closed)
        return try {
            client.call().also { check(!closed) }
        } catch (failure: Exception) {
            if (!closed) onFailure(failure)
            throw failure
        }
    }

    private fun accept(library: AccountSkillLibrary) {
        check(!closed && library.revision >= catalog.revision)
        library.checked()
        check(library.revision != catalog.revision || library == catalog)
        catalog = library
        publish(library)
    }

    suspend fun seedLibrary(raw: JsonObject) = lock.withLock {
        check(!closed)
        accept(Json.decodeFromJsonElement(raw))
    }

    suspend fun refresh() = lock.withLock {
        check(!closed)
        accept(Json.decodeFromJsonElement(request { accountSkillLibrary() }))
    }

    suspend fun upload(expected: AccountSkillLibrary, content: String, updateOf: String?) = lock.withLock {
        check(!closed && expected == catalog)
        val digest = sha256(content)
        val payload = buildJsonObject {
            put("expectedRevision", expected.revision)
            put("content", content)
            if (updateOf != null) put("updateOf", updateOf)
        }
        val response = request { accountSkillLibrary(payload) }
        val updated = Json.decodeFromJsonElement<AccountSkillLibrary>(response)
        check(updated.revision == expected.revision + 1 && updated.packages.any { it.digest == digest })
        accept(updated)
    }

    suspend fun revoke(expected: AccountSkillLibrary, grant: AccountSkillGrant) = lock.withLock {
        check(!closed && expected == catalog && grant in expected.packages)
        val payload = buildJsonObject {
            put("expectedRevision", expected.revision)
            put("digest", grant.digest)
        }
        val response = request { revokeAccountSkill(grant.id, payload) }
        val updated = Json.decodeFromJsonElement<AccountSkillLibrary>(response)
        check(updated.revision == expected.revision + 1 && updated.packages.none { it.id == grant.id })
        accept(updated)
    }

    suspend fun preview(grant: AccountSkillGrant, settings: SettingRepository): AccountSkillPack {
        check(!closed && grant in catalog.packages)
        val response = request { accountSkillPackage(grant.id) }
        val pack = withContext(Dispatchers.Default) {
            val file = Json.decodeFromJsonElement<DownloadedSkill>(response)
            check(file.id == grant.id && file.digest == grant.digest && sha256(file.content) == grant.digest)
            Json.decodeFromString<AccountSkillPack>(file.content).also { content ->
                check(content.checkedContent(settings.fetchPlatformV2s()) == file.content && content.title == grant.title)
                check(content.variants.map { AccountSkillEntry(it.name, it.references.size, it.dependencies) } == grant.variants)
            }
        }
        check(!closed && grant in catalog.packages)
        return pack
    }

    suspend fun changed(threadId: String): Boolean = lock.withLock {
        check(!closed)
        val state = Json.decodeFromJsonElement<SkillVersions>(request { accountSkillVersions(threadId) })
        val prior = sessions[threadId]
        state.libraryRevision != catalog.revision || state.revision != (prior?.revision ?: 0) ||
            prior != null && prior.resolvedDevices(threadId) != resolvedLocal[threadId]
    }

    private fun SessionVersion.resolvedDevices(threadId: String): Set<String> {
        if (bindings.none { it.id == "device" }) return emptySet()
        val index = devices(threadId)
        return bindings.filter { it.id == "device" && it.digest in index }.mapTo(mutableSetOf()) { it.digest }
    }

    suspend fun load(threadId: String, stillCurrent: () -> Boolean): List<PendingTextSkillSelection>? = lock.withLock {
        check(!closed)
        val session = Json.decodeFromJsonElement<AccountSkillSession>(request { accountSkillSession(threadId) })
        // A concurrent edit must use the revision the user saw, not the one
        // returned by a read that started before the edit.
        if (closed || !stillCurrent()) return@withLock null
        val available = if (session.bindings.any { it.id == "device" }) devices(threadId) else emptyMap()
        val selections = session.selections(available, unavailable())
        check(session.revision >= (sessions[threadId]?.revision ?: 0))
        accept(session.library)
        sessions[threadId] = SessionVersion(session.revision, session.bindings)
        resolvedLocal[threadId] = session.bindings.mapNotNullTo(mutableSetOf()) { if (it.id == "device" && it.digest in available) it.digest else null }
        selections
    }

    suspend fun save(threadId: String, picks: List<PendingTextSkillSelection>) = lock.withLock {
        check(!closed)
        val prior = sessions[threadId]
        val available = if (picks.any { !it.skill.isAccountSkill }) devices(threadId) else emptyMap()
        val bindings = picks.accountBindings(available)
        // A locally replaced package cannot inherit a prior binding through an
        // unrelated edit. Require removal of the old reference before adding it.
        val formerlyResolved = resolvedLocal[threadId].orEmpty()
        if (formerlyResolved.any { it !in available } && bindings.any { it.id == "device" && it.digest !in formerlyResolved && it.digest in available }) {
            error("Device skill changed")
        }
        val revision = prior?.revision ?: 0
        if (bindings == prior?.bindings.orEmpty()) {
            val versions = Json.decodeFromJsonElement<SkillVersions>(request { accountSkillVersions(threadId) })
            check(!closed && versions.revision == revision)
            return@withLock
        }
        val payload = buildJsonObject {
            put("expectedRevision", revision)
            put("bindings", Json.encodeToJsonElement(bindings))
        }
        val updated = Json.decodeFromJsonElement<AccountSkillSession>(request { accountSkillSession(threadId, payload) })
        check(updated.revision == revision + 1 && updated.bindings == bindings)
        updated.selections(available, unavailable())
        accept(updated.library)
        val version = SessionVersion(updated.revision, updated.bindings)
        sessions[threadId] = version
        resolvedLocal[threadId] = version.resolvedDevices(threadId)
    }

    fun localVersions(candidates: List<TextSkillInvocationCandidate>): Set<String> {
        val keys = candidates.map { it.key }.filterNot { it.isAccountSkill }.toSet()
        if (keys.isEmpty()) return emptySet()
        val digests = devices("turn").filterValues { TextSkillVariantKey(it.packageId, it.skillId, it.variantKey) in keys }.keys
        check(digests.size == keys.size)
        return digests.toSet()
    }

    fun stage(context: JsonObject, candidates: List<TextSkillInvocationCandidate>, versions: Set<String>) {
        check(!closed && versions == localVersions(candidates))
        synchronized(stagedTurns) {
            stagedTurns.removeAll { it.context.get() == null || it.context.get() === context }
            if (candidates.isNotEmpty()) {
                stagedTurns += StagedTurn(java.lang.ref.WeakReference(context), candidates.toList(), versions)
            }
        }
    }

    fun forgetThread(threadId: String) {
        sessions.remove(threadId)
        resolvedLocal.remove(threadId)
    }

    fun forgetTurn(context: JsonObject? = null) {
        synchronized(stagedTurns) {
            if (context == null) stagedTurns.clear()
            else stagedTurns.removeAll { it.context.get() == null || it.context.get() === context }
        }
    }

    private fun findStagedTurn(context: JsonObject?): StagedTurn? {
        if (context == null) return null
        return synchronized(stagedTurns) {
            stagedTurns.removeAll { it.context.get() == null }
            stagedTurns.lastOrNull { it.context.get() === context }
        }
    }

    fun checkStagedSkills(context: JsonObject?) {
        val (staged, picks, versions) = findStagedTurn(context) ?: return
        check(context != null && staged.get() === context && versions == localVersions(picks))
    }

    suspend fun verifySubmission(threadId: String, context: JsonObject?) {
        val turn = findStagedTurn(context) ?: return
        verify(threadId, turn.picks)
        val stillPresent = synchronized(stagedTurns) { stagedTurns.any { it === turn } }
        check(stillPresent)
        checkStagedSkills(context)
    }

    // Re-check the actual named grants after attachment uploads, which can take
    // much longer than prompt construction. A stale selection never maps by name.
    suspend fun verify(threadId: String?, candidates: List<TextSkillInvocationCandidate>) = lock.withLock {
        check(!closed)
        val previous = threadId?.let(sessions::get)
        if (threadId != null) {
            val versions = Json.decodeFromJsonElement<SkillVersions>(request { accountSkillVersions(threadId) })
            check(versions.revision == (previous?.revision ?: 0))
            if (versions.libraryRevision != catalog.revision) accept(Json.decodeFromJsonElement(request { accountSkillLibrary() }))
            val available = if (previous?.bindings?.any { it.id == "device" } == true) devices(threadId) else emptyMap()
            val activePicks = previous?.let {
                AccountSkillSession(it.revision, it.bindings, catalog).selections(available, unavailable())
            }.orEmpty().cloudCandidates()
            check(activePicks == candidates.filter { it.source == SkillInvocationSource.SESSION })
        } else if (candidates.any { it.key.isAccountSkill }) {
            accept(Json.decodeFromJsonElement(request { accountSkillLibrary() }))
        }
        check(!closed)
        candidates.filter { it.key.isAccountSkill }.forEach { grantFor(it.key) }
    }

    private fun grantFor(key: TextSkillVariantKey): AccountSkillGrant = catalog.packages.single { grant ->
        key.packageId == "account/${grant.id}" && key.skillId == grant.digest && key.variantKey.toInt() in grant.variants.indices &&
            grant.variants[key.variantKey.toInt()].dependencies.all { it == "mcp" }
    }

    suspend fun resolve(candidates: List<TextSkillInvocationCandidate>, settings: SettingRepository): Map<TextSkillVariantKey, AccountSkillVariant> {
        val keys = candidates.distinctBy { it.key }.map { it.key }
        require(keys.size <= TextSkillLimits.MAX_SKILLS_PER_REQUEST)
        val result = mutableMapOf<TextSkillVariantKey, AccountSkillVariant>()
        var remaining = TextSkillLimits.MAX_REQUEST_TEXT_BYTES
        keys.filter { it.isAccountSkill }.groupBy { grantFor(it) }.forEach { (grant, selected) ->
            val pack = preview(grant, settings)
            selected.forEach { key ->
                val variant = pack.variants[key.variantKey.toInt()]
                remaining -= variant.body.encodeToByteArray().size + variant.references.sumOf { it.text.encodeToByteArray().size }
                require(remaining >= 0)
                result[key] = variant
            }
        }
        return result
    }
}

internal suspend fun AccountSkillSync.turnBuilder(
    candidates: List<TextSkillInvocationCandidate>,
    settings: SettingRepository,
    windows: ContextWindowResolver,
    compiler: TextSkillInvocationCompiler
): CloudTurnContextBuilder {
    val snapshot = resolve(candidates, settings)
    return CloudTurnContextBuilder(settings, { windows.resolve(it) }) { selected ->
        compileAccountSkills(selected, snapshot) { checkNotNull(compiler.compile(it)).prompt }
    }
}
