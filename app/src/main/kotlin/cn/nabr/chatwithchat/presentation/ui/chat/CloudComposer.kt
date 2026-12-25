package cn.nabr.chatwithchat.presentation.ui.chat

import android.content.Context
import cn.nabr.chatwithchat.R
import cn.nabr.chatwithchat.data.cloud.CloudChatRun
import cn.nabr.chatwithchat.data.cloud.onDevice
import cn.nabr.chatwithchat.data.context.ContextWindowResolver
import cn.nabr.chatwithchat.data.repository.SettingRepository
import cn.nabr.chatwithchat.data.textskill.PendingTextSkillSelection
import cn.nabr.chatwithchat.data.textskill.SkillInvocationSource
import cn.nabr.chatwithchat.data.textskill.TextSkillInvocationCandidate
import cn.nabr.chatwithchat.data.textskill.TextSkillInvocationCompiler
import cn.nabr.chatwithchat.data.textskill.TextSkillSelectionScope
import cn.nabr.chatwithchat.data.textskill.TextSkillVariantKey
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

@EntryPoint
@InstallIn(SingletonComponent::class)
internal interface CloudComposerEntryPoint {
    fun turnContextBuilder(): CloudTurnContextBuilder
    fun skillSettings(): SettingRepository
    fun skillWindows(): ContextWindowResolver
    fun skillCompiler(): TextSkillInvocationCompiler
}

internal fun List<PendingTextSkillSelection>.cloudCandidates() = filter { it.isEnabled }
    .sortedBy { it.scope != TextSkillSelectionScope.SESSION }
    .map { (skill, scope) ->
        TextSkillInvocationCandidate(
            TextSkillVariantKey(skill.packageId, skill.skillId, skill.variantKey),
            if (scope == TextSkillSelectionScope.SESSION) SkillInvocationSource.SESSION else SkillInvocationSource.ONE_SHOT
        )
    }

/** Both composers snapshot the same preferences. Check the target again after asynchronous file/Skill reads. */
internal suspend fun MainCloudConversation.prepareCloudTurn(
    app: Context,
    displayed: MainCloudState,
    input: String,
    files: List<ChatAttachmentDraft>,
    skills: List<TextSkillInvocationCandidate>,
    original: CloudChatRun? = null,
    existingSkillThread: String? = null,
    submit: (String, JsonObject?) -> Boolean
): Boolean {
    fun sameTarget(): Boolean {
        val now = state.value
        return now.connected && !now.busy && !(now.accountSkillsAvailable && now.unresolved) && now.accountEpoch == displayed.accountEpoch &&
            now.conversationId == displayed.conversationId && now.selected == displayed.selected &&
            now.cloudHome == displayed.cloudHome && now.displayedCloudModelId == displayed.displayedCloudModelId &&
            now.cloudReasoning == displayed.cloudReasoning && now.cloudModels == displayed.cloudModels
    }
    if (!sameTarget()) return false
    if (skills.isNotEmpty() && !displayed.accountSkillsAvailable && skills.any { it.key.isAccountSkill }) {
        explain(app.getString(R.string.skill_sync_changed))
        return false
    }
    if (!displayed.richTurns) {
        if (files.isNotEmpty() || skills.isNotEmpty() || original != null) {
            explain("当前服务暂不支持这条消息，请更新服务后重试。")
            return false
        }
        return submit(input, null)
    }
    if (skills.any { it.key.packageId == "device/missing" }) {
        explain(app.getString(R.string.skill_unavailable_device))
        return false
    }
    val hasFiles = files.isNotEmpty() || original?.attachments?.isNotEmpty() == true
    val client = if (hasFiles) attachmentClient(displayed.accountEpoch) ?: return false else null
    val staged = mutableListOf<String>()
    var sent = false
    try {
        val model = displayed.cloudModels.single { it.id == displayed.displayedCloudModelId }
        val entry = EntryPointAccessors.fromApplication(app.applicationContext, CloudComposerEntryPoint::class.java)
        val sync = accountSkills
        val versions = sync?.localVersions(skills).orEmpty()
        val builder = if (skills.any { it.key.isAccountSkill }) {
            try {
                checkNotNull(sync).turnBuilder(skills, entry.skillSettings(), entry.skillWindows(), entry.skillCompiler())
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                if (sameTarget()) explain(app.getString(R.string.skill_sync_changed))
                return false
            }
        } else {
            entry.turnContextBuilder()
        }
        if (model.onDevice) {
            val address = builder.authorizedEndpoint(model, linkedPlatform(model))
            if (address == null || !sameTarget() || !authorizeInference(displayed.accountEpoch, model, address)) {
                explain("请在这台设备的 Ollama 设置中授权此模型。")
                return false
            }
        }
        val prompt = builder.build(
            model,
            linkedPlatform(model),
            displayed.cloudReasoning[model.id],
            skills,
            usePlatformCounter = displayed.contextCheckpoints,
            includeTimezone = displayed.cloudScheduledTaskTools || displayed.temporalAwareness,
            serverTemporalAwareness = displayed.temporalAwareness
        )
        val context = if (client == null) prompt else {
            if (!sameTarget()) return false
            val previous = original?.takeIf { it.attachments.isNotEmpty() }?.let { attachments(it, required = true) }
            prepareCloudAttachments(app.applicationContext, client, prompt, files, previous ?: JsonArray(emptyList()), staged, ::sameTarget)
        }
        if (!sameTarget() || (client != null && attachmentClient(displayed.accountEpoch) !== client)) return false
        val question = input.trim().ifBlank { if (hasFiles) app.getString(R.string.cloud_attachment_question) else "" }
        if (!supportsMainCloudDraft(question, false, false, displayed.runInputMaxUtf8Bytes)) {
            explain("消息过长或为空，请修改后发送。")
            return false
        }
        if (sync != null && (skills.any { it.key.isAccountSkill } || existingSkillThread != null)) {
            if (existingSkillThread != null && state.value.skillSyncFailed) {
                explain(app.getString(R.string.skill_sync_changed))
                return false
            }
            try {
                sync.verify(existingSkillThread, skills)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                if (sameTarget()) explain(app.getString(R.string.skill_sync_changed))
                return false
            }
            if (!sameTarget() || accountSkills !== sync || existingSkillThread != null && state.value.skillSyncFailed) return false
        }
        sync?.stage(context, skills, versions)
        sent = submit(question, context)
        if (!sent) sync?.forgetTurn(context)
        return sent
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (error: Exception) {
        if (sameTarget()) explain((error as? CloudAttachmentException)?.message ?: "无法准备消息，请检查模型设置、附件和技能。")
        return false
    } finally {
        if (!sent && client != null) discardCloudUploads(client, staged)
    }
}
