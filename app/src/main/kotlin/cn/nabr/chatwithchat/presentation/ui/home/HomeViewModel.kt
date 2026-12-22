package cn.nabr.chatwithchat.presentation.ui.home

import android.content.Context
import android.util.Log
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cn.nabr.chatwithchat.data.database.entity.ChatRoomV2
import cn.nabr.chatwithchat.data.database.entity.PlatformV2
import cn.nabr.chatwithchat.data.model.AvailableChatModel
import cn.nabr.chatwithchat.data.model.LastSelectedModel
import cn.nabr.chatwithchat.data.model.ReasoningMode
import cn.nabr.chatwithchat.data.model.coerceReasoningModeForModel
import cn.nabr.chatwithchat.data.model.defaultReasoningMode
import cn.nabr.chatwithchat.data.repository.ChatRepository
import cn.nabr.chatwithchat.data.repository.SettingRepository
import cn.nabr.chatwithchat.data.textskill.PendingTextSkillSelection
import cn.nabr.chatwithchat.data.textskill.SelectedTextSkill
import cn.nabr.chatwithchat.data.textskill.TextSkillPackageRepository
import cn.nabr.chatwithchat.R
import cn.nabr.chatwithchat.presentation.ui.chat.ChatAttachmentDraft
import cn.nabr.chatwithchat.presentation.ui.chat.ChatTurnCoordinator
import cn.nabr.chatwithchat.presentation.ui.chat.MainCloudConversationHost
import cn.nabr.chatwithchat.presentation.ui.chat.isAccountSkill
import cn.nabr.chatwithchat.presentation.ui.chat.skillOptions
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface HomeModelsState {
    data object Loading : HomeModelsState

    data class Ready(
        val models: List<AvailableChatModel>,
        val hasConfiguredPlatforms: Boolean = models.isNotEmpty(),
        val loadFailed: Boolean = false
    ) : HomeModelsState
}

internal fun HomeModelsState.modelsOrEmpty(): List<AvailableChatModel> = when (this) {
    HomeModelsState.Loading -> emptyList()
    is HomeModelsState.Ready -> models
}

internal fun HomeModelsState.canStartChat(): Boolean = this is HomeModelsState.Ready && models.isNotEmpty()

internal fun HomeModelsState.shouldShowAddProvider(): Boolean =
    this is HomeModelsState.Ready && models.isEmpty() && !hasConfiguredPlatforms && !loadFailed

@OptIn(FlowPreview::class)
@HiltViewModel
class HomeViewModel @Inject constructor(
    private val chatRepository: ChatRepository,
    private val settingRepository: SettingRepository,
    private val textSkillPackageRepository: TextSkillPackageRepository,
    private val chatTurnCoordinator: ChatTurnCoordinator,
    @param:ApplicationContext private val skillContext: Context,
    private val savedStateHandle: SavedStateHandle
) : ViewModel() {

    companion object {
        private const val SEARCH_DEBOUNCE_MS = 300L
        private const val TAG = "HomeViewModel"
        private const val KEY_EMPTY_CHAT_ATTACHMENTS = "empty_chat_attachment_paths"
    }

    data class ChatListState(
        val chats: List<ChatRoomV2> = listOf(),
        /**
         * Chats with a turn running right now.
         *
         * Turns outlive their screen, so without this the list is the only place the user looks and the
         * only place that cannot tell them anything — including which chat is sitting on an unanswered
         * tool-approval prompt.
         */
        val runningChatIds: Set<Int> = emptySet(),
        val isSelectionMode: Boolean = false,
        val isSearchMode: Boolean = false,
        val selectedChats: List<Boolean> = listOf(),
        val selectedCloudThreadIds: Set<String> = emptySet(),
        val showDeleteWarningDialog: Boolean = false
    )

    private val _chatListState = MutableStateFlow(ChatListState())
    val chatListState: StateFlow<ChatListState> = _chatListState.asStateFlow()

    private val _platformState = MutableStateFlow(listOf<PlatformV2>())
    val platformState = _platformState.asStateFlow()

    private val _lastSelectedModel = MutableStateFlow<LastSelectedModel?>(null)
    val lastSelectedModel = _lastSelectedModel.asStateFlow()

    private val _homeModelsState = MutableStateFlow<HomeModelsState>(HomeModelsState.Loading)
    val homeModelsState: StateFlow<HomeModelsState> = _homeModelsState.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery = _searchQuery.asStateFlow()

    // Installed Skills, so a Skill can be invoked on the landing page before any chat row exists.
    private val _availableTextSkills = MutableStateFlow<List<SelectedTextSkill>>(emptyList())
    val availableTextSkills: StateFlow<List<SelectedTextSkill>> = _availableTextSkills.asStateFlow()

    // The landing page's draft lives here rather than in the composable: rotation, a theme change or opening
    // the attachment preview all dispose that composition, and disposing it used to delete the user's files.
    private val _emptyChatAttachments = MutableStateFlow(
        savedStateHandle.get<ArrayList<String>>(KEY_EMPTY_CHAT_ATTACHMENTS).orEmpty()
            .filter { File(it).exists() }
            .map { path -> ChatAttachmentDraft(sourceFilePath = path, status = ChatAttachmentDraft.Status.Ready, cleanupOnDiscard = true) }
    )
    val emptyChatAttachments: StateFlow<List<ChatAttachmentDraft>> = _emptyChatAttachments.asStateFlow()

    private val _emptyChatTextSkills = MutableStateFlow<List<PendingTextSkillSelection>>(emptyList())
    val emptyChatTextSkills: StateFlow<List<PendingTextSkillSelection>> = _emptyChatTextSkills.asStateFlow()

    init {
        viewModelScope.launch {
            val session = MainCloudConversationHost.forApplication(skillContext)
            session.skillOptions(textSkillPackageRepository, skillContext.getString(R.string.cloud_source), skillContext.getString(R.string.skill_original_device), home = true).collect { options ->
                _availableTextSkills.value = options
                _emptyChatTextSkills.update { picks ->
                    picks.filterNot { it.skill.isAccountSkill && it.skill !in options }
                }
            }
        }
        viewModelScope.launch {
            chatTurnCoordinator.runningChatIds.collect { running ->
                _chatListState.update { it.copy(runningChatIds = running) }
            }
        }
        // Set up debounced search
        _searchQuery
            .debounce(SEARCH_DEBOUNCE_MS)
            .distinctUntilChanged()
            .onEach { query -> searchChats(query) }
            .launchIn(viewModelScope)
    }

    fun updateEmptyChatAttachments(attachments: List<ChatAttachmentDraft>) {
        _emptyChatAttachments.value = attachments
        savedStateHandle[KEY_EMPTY_CHAT_ATTACHMENTS] = ArrayList(attachments.map { it.sourceFilePath })
    }

    fun updateEmptyChatTextSkills(skills: List<PendingTextSkillSelection>) {
        _emptyChatTextSkills.value = skills
    }

    /** The new chat owns the files now, so the draft is dropped without deleting them. */
    fun releaseEmptyChatDraft() {
        updateEmptyChatAttachments(emptyList())
        _emptyChatTextSkills.value = emptyList()
    }

    override fun onCleared() {
        _emptyChatAttachments.value
            .filter { it.cleanupOnDiscard }
            .forEach { File(it.sourceFilePath).delete() }
        super.onCleared()
    }

    fun updateSearchQuery(query: String) {
        _searchQuery.update { query }
    }

    private fun searchChats(query: String) {
        viewModelScope.launch {
            val chats = chatRepository.searchChatsV2(query)
            _chatListState.update { state -> state.withChats(chats) }
        }
    }

    fun openDeleteWarningDialog() {
        _chatListState.update { it.copy(showDeleteWarningDialog = true) }
    }

    fun closeDeleteWarningDialog() {
        _chatListState.update { it.copy(showDeleteWarningDialog = false) }
    }

    fun deleteSelectedChats() {
        viewModelScope.launch {
            val selectedChats = _chatListState.value.chats.filterIndexed { index, _ ->
                _chatListState.value.selectedChats[index]
            }

            // Dropped before the rows go, and dropped rather than saved: `saveChat` upserts, so letting a
            // running turn finish would recreate the chat the user just deleted.
            chatTurnCoordinator.cancelForChats(selectedChats.map { it.id }.toSet())
            chatRepository.deleteChatsV2(selectedChats)
            reloadChatsForCurrentQuery()
            disableSelectionMode()
        }
    }

    fun duplicateSelectedChat() {
        viewModelScope.launch {
            val selectedChats = _chatListState.value.chats.filterIndexed { index, _ ->
                _chatListState.value.selectedChats[index]
            }
            val selectedChat = selectedChats.singleOrNull() ?: return@launch

            chatRepository.duplicateChatV2(selectedChat)
            reloadChatsForCurrentQuery()
            disableSelectionMode()
        }
    }

    // Selection can now be made inside search results, so the refresh keeps the user's filter.
    private suspend fun reloadChatsForCurrentQuery() {
        val query = _searchQuery.value
        val chats = if (query.isBlank()) chatRepository.fetchChatListV2() else chatRepository.searchChatsV2(query)
        _chatListState.update { it.copy(chats = chats) }
    }

    fun disableSelectionMode() {
        resetDrawerSelection()
    }

    fun toggleCloudThreadSelection(threadId: String) {
        if (threadId.isBlank()) return
        _chatListState.update { state ->
            val next = state.selectedCloudThreadIds.toMutableSet().apply {
                if (!add(threadId)) remove(threadId)
            }
            state.copy(selectedCloudThreadIds = next)
        }
    }

    fun clearCloudThreadSelection() {
        _chatListState.update { it.copy(selectedCloudThreadIds = emptySet()) }
    }

    fun resetDrawerSelection() {
        _chatListState.update(::resetDrawerSelectionState)
    }

    fun disableSearchMode() {
        _chatListState.update { it.copy(isSearchMode = false) }
        _searchQuery.update { "" }
    }

    // Search stays as it is: clearing the query here made the debounced search reload the full list 300 ms
    // later and wipe the selection the long-press had just made.
    fun enableSelectionMode() {
        _chatListState.update { it.copy(isSelectionMode = true) }
    }

    fun enableSearchMode() {
        disableSelectionMode()
        _chatListState.update { it.copy(isSearchMode = true) }
    }

    fun fetchChats() {
        viewModelScope.launch {
            val chats = chatRepository.fetchChatListV2()

            _chatListState.update {
                it.copy(
                    chats = chats,
                    selectedChats = List(chats.size) { false },
                    isSelectionMode = false
                )
            }
        }
    }

    fun fetchPlatformStatus() {
        viewModelScope.launch {
            var platforms = emptyList<PlatformV2>()
            var availableModels = emptyList<AvailableChatModel>()
            var selectedModel: LastSelectedModel? = null
            var loadFailed = false
            try {
                platforms = settingRepository.fetchPlatformV2s()
                availableModels = settingRepository.fetchEnabledChatModels()
                val lastSelectedModel = settingRepository.fetchLastSelectedModel()
                selectedModel = selectUsableLastSelectedModel(
                    availableModels = availableModels,
                    lastSelectedModel = lastSelectedModel,
                    defaultModel = settingRepository.resolveDefaultChatModel()
                )
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: Exception) {
                loadFailed = true
                Log.e(TAG, "Failed to load home platform models", exception)
            }
            _platformState.value = platforms
            _lastSelectedModel.value = selectedModel
            _homeModelsState.value = HomeModelsState.Ready(
                models = availableModels,
                hasConfiguredPlatforms = platforms.isNotEmpty() || availableModels.isNotEmpty(),
                loadFailed = loadFailed
            )
        }
    }

    fun updateLastSelectedModel(platformUid: String, model: String, reasoningMode: ReasoningMode? = null) {
        val sanitizedModel = model.trim()
        if (platformUid.isBlank() || sanitizedModel.isBlank()) return

        val selectedModel = _homeModelsState.value.modelsOrEmpty().firstOrNull { availableModel ->
            availableModel.platformUid == platformUid && availableModel.modelId == sanitizedModel
        }
        val nextReasoningMode = selectedModel?.let { availableModel ->
            availableModel.platform.coerceReasoningModeForModel(
                reasoningMode ?: _lastSelectedModel.value?.reasoningMode ?: availableModel.platform.defaultReasoningMode(),
                availableModel.modelId
            )
        } ?: (reasoningMode ?: ReasoningMode.AUTO)

        _lastSelectedModel.update {
            LastSelectedModel(
                platformUid = platformUid,
                model = sanitizedModel,
                reasoningMode = nextReasoningMode
            )
        }
        viewModelScope.launch {
            settingRepository.updateLastSelectedModel(platformUid, sanitizedModel, nextReasoningMode)
        }
    }

    fun updateLastSelectedReasoningMode(reasoningMode: ReasoningMode) {
        val selectedModel = _lastSelectedModel.value ?: _homeModelsState.value.modelsOrEmpty().firstOrNull()?.let { availableModel ->
            LastSelectedModel(
                platformUid = availableModel.platformUid,
                model = availableModel.modelId,
                reasoningMode = availableModel.platform.defaultReasoningMode()
            )
        } ?: return

        updateLastSelectedModel(selectedModel.platformUid, selectedModel.model, reasoningMode)
    }

    fun selectChat(chatRoomIdx: Int) {
        if (chatRoomIdx < 0 || chatRoomIdx >= _chatListState.value.chats.size) return

        _chatListState.update {
            it.copy(
                selectedChats = it.selectedChats.mapIndexed { index, b ->
                    if (index == chatRoomIdx) {
                        !b
                    } else {
                        b
                    }
                }
            )
        }

        if (_chatListState.value.selectedChats.count { it } == 0) {
            disableSelectionMode()
        }
    }

    private fun selectUsableLastSelectedModel(
        availableModels: List<AvailableChatModel>,
        lastSelectedModel: LastSelectedModel?,
        defaultModel: AvailableChatModel?
    ): LastSelectedModel? {
        lastSelectedModel?.let { lastSelected ->
            availableModels.firstOrNull { model ->
                model.platformUid == lastSelected.platformUid && model.modelId == lastSelected.model
            }?.let { model ->
                return LastSelectedModel(
                    platformUid = model.platformUid,
                    model = model.modelId,
                    reasoningMode = model.platform.coerceReasoningModeForModel(lastSelected.reasoningMode, model.modelId)
                )
            }
        }

        return defaultModel?.let { model ->
            LastSelectedModel(
                platformUid = model.platformUid,
                model = model.modelId,
                reasoningMode = model.platform.coerceReasoningModeForModel(model.platform.defaultReasoningMode(), model.modelId)
            )
        } ?: availableModels.firstOrNull()?.let { model ->
            LastSelectedModel(
                platformUid = model.platformUid,
                model = model.modelId,
                reasoningMode = model.platform.coerceReasoningModeForModel(model.platform.defaultReasoningMode(), model.modelId)
            )
        }
    }
}

/** Swaps the list while keeping the selection, matched by chat id, so a reload never drops what is selected. */
internal fun HomeViewModel.ChatListState.withChats(newChats: List<ChatRoomV2>): HomeViewModel.ChatListState {
    val selectedIds = chats.filterIndexed { index, _ -> selectedChats.getOrElse(index) { false } }
        .mapTo(mutableSetOf()) { it.id }
    return copy(
        chats = newChats,
        selectedChats = newChats.map { it.id in selectedIds }
    )
}

internal fun resetDrawerSelectionState(state: HomeViewModel.ChatListState): HomeViewModel.ChatListState = state.copy(
    selectedChats = List(state.chats.size) { false },
    isSelectionMode = false,
    showDeleteWarningDialog = false,
    selectedCloudThreadIds = emptySet()
)

internal fun shouldResetSelectionAfterDrawerTransition(
    wasOpenOrOpening: Boolean,
    isFullyClosed: Boolean
): Boolean = wasOpenOrOpening && isFullyClosed
