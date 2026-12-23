package cn.nabr.chatwithchat.debug

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import cn.nabr.chatwithchat.data.database.entity.MessageSourceMetadata
import cn.nabr.chatwithchat.data.database.entity.MessageV2
import cn.nabr.chatwithchat.data.database.entity.PlatformV2
import cn.nabr.chatwithchat.data.database.entity.ToolProgressState
import cn.nabr.chatwithchat.data.model.ClientType
import cn.nabr.chatwithchat.data.model.DynamicTheme
import cn.nabr.chatwithchat.data.model.ReasoningMode
import cn.nabr.chatwithchat.data.model.ThemeMode
import cn.nabr.chatwithchat.data.token.TokenUsageRecord
import cn.nabr.chatwithchat.presentation.theme.ChatWithChatTheme
import cn.nabr.chatwithchat.presentation.ui.chat.ChatContent
import cn.nabr.chatwithchat.presentation.ui.chat.ChatGlassScope
import cn.nabr.chatwithchat.presentation.ui.chat.ChatViewModel
import cn.nabr.chatwithchat.presentation.ui.chat.ModelSelectionOption
import cn.nabr.chatwithchat.presentation.ui.chat.StickerAssetResolver
import cn.nabr.chatwithchat.presentation.ui.chat.StreamingRenderDebugConfig
import cn.nabr.chatwithchat.presentation.ui.chat.StreamingRevealMode
import java.io.InputStream
import kotlinx.coroutines.delay

/**
 * Debug-only deterministic streaming replay harness.
 * Not referenced from production UI and not present in release builds.
 *
 * Launch example:
 * adb shell am start -n cn.nabr.chatwithchat/.debug.StreamingReplayActivity \
 *   --es scenario showcase --es tag baseline --ez dark true --ez auto_finish true
 */
class StreamingReplayActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING)

        val scenarioId = intent.getStringExtra("scenario") ?: "showcase"
        val tag = intent.getStringExtra("tag") ?: "baseline"
        val revealMode = intent.getStringExtra("reveal_mode") ?: "default"
        StreamingRenderDebugConfig.revealModeOverride = when (revealMode.lowercase()) {
            "pure_fade", "pure", "a" -> StreamingRevealMode.PURE_FADE
            "blur_fade", "blur", "b" -> StreamingRevealMode.BLUR_FADE
            else -> null
        }
        val darkTheme = intent.getBooleanExtra("dark", true)
        val autoFinish = intent.getBooleanExtra("auto_finish", true)
        val scenario = StreamingReplayScenarios.byId(scenarioId)
        val refreshRate = display?.refreshRate ?: 60f

        val telemetry = StreamingReplayTelemetry(
            tag = tag,
            scenarioId = scenario.id,
            revealMode = revealMode,
            darkTheme = darkTheme,
            refreshRateHz = refreshRate
        )

        setContent {
            ChatWithChatTheme(
                dynamicTheme = DynamicTheme.OFF,
                themeMode = if (darkTheme) ThemeMode.DARK else ThemeMode.LIGHT
            ) {
                val replayPlatform = remember {
                    PlatformV2(
                        id = 1,
                        uid = "replay-platform",
                        name = "Replay",
                        compatibleType = ClientType.OPENAI,
                        enabled = true,
                        apiUrl = "https://replay.local",
                        model = "replay-model"
                    )
                }
                val initialHistory = remember(scenario.id) {
                    buildPriorTurns(scenario.priorTurns, replayPlatform.uid)
                }
                val activeTurnIndex = scenario.priorTurns
                val userMessages = remember(scenario.id) {
                    initialHistory.first + MessageV2(
                        id = 1000 + activeTurnIndex,
                        chatId = 1,
                        content = scenario.userPrompt,
                        platformType = null
                    )
                }
                var assistantText by remember(scenario.id) { mutableStateOf("") }
                var assistantThoughts by remember(scenario.id) { mutableStateOf("") }
                var assistantTools by remember(scenario.id) { mutableStateOf<List<ToolProgressState>>(emptyList()) }
                var assistantSources by remember(scenario.id) { mutableStateOf<List<MessageSourceMetadata>>(emptyList()) }
                var assistantUsage by remember(scenario.id) { mutableStateOf<TokenUsageRecord?>(null) }
                var isStreaming by remember(scenario.id) { mutableStateOf(false) }
                var isThinking by remember(scenario.id) { mutableStateOf(false) }
                var revisionCount by remember(scenario.id) { mutableStateOf(0) }
                var isReadingHistory by remember(scenario.id) { mutableStateOf(false) }
                var benchFinished by remember(scenario.id) { mutableStateOf(false) }

                val inputState = rememberTextFieldState()
                val listState = rememberLazyListState()

                val groupedMessages = remember(
                    userMessages,
                    initialHistory,
                    assistantText,
                    assistantThoughts,
                    assistantTools,
                    assistantSources,
                    assistantUsage,
                    revisionCount
                ) {
                    val activeAssistant = MessageV2(
                        id = 2000 + activeTurnIndex + revisionCount * 100,
                        chatId = 1,
                        content = assistantText,
                        thoughts = assistantThoughts,
                        toolProgress = assistantTools,
                        sourceMetadata = assistantSources,
                        tokenUsage = assistantUsage,
                        platformType = replayPlatform.uid
                    )
                    ChatViewModel.GroupedMessages(
                        userMessages = userMessages,
                        assistantMessages = initialHistory.second + listOf(listOf(activeAssistant))
                    )
                }

                val loadingStates = remember(isStreaming) {
                    listOf(if (isStreaming) ChatViewModel.LoadingState.Loading else ChatViewModel.LoadingState.Idle)
                }
                val thinkingSlots = remember(isThinking, activeTurnIndex) {
                    if (isThinking) setOf(ChatViewModel.assistantSlotKey(activeTurnIndex, 0)) else emptySet()
                }
                val indexStates = remember(userMessages.size) { List(userMessages.size) { 0 } }
                val noOpStickerResolver = remember {
                    object : StickerAssetResolver {
                        override suspend fun openStickerAsset(assetKey: String): InputStream? = null
                    }
                }

                // Frame telemetry sampler
                LaunchedEffect(listState, scenario.id) {
                    while (!benchFinished) {
                        withFrameNanos {
                            telemetry.recordFrame(
                                listState = listState,
                                isStreaming = isStreaming,
                                isUserReadingHistory = isReadingHistory
                            )
                        }
                    }
                }

                // Deterministic scenario driver
                LaunchedEffect(scenario.id) {
                    delay(650L)
                    telemetry.start(window)
                    isStreaming = true
                    for (step in scenario.steps) {
                        when (step) {
                            is ReplayStep.Delay -> delay(step.millis)
                            is ReplayStep.AppendText -> assistantText += step.delta
                            is ReplayStep.AppendThoughts -> assistantThoughts += step.delta
                            is ReplayStep.SetThinking -> isThinking = step.thinking
                            is ReplayStep.SetTools -> assistantTools = step.tools
                            is ReplayStep.SetSources -> assistantSources = step.sources
                            is ReplayStep.SetTokenUsage -> assistantUsage = step.usage
                            is ReplayStep.SetComposerDraft -> inputState.setTextAndPlaceCursorAtEnd(step.text)
                            ReplayStep.SimulateStop -> {
                                isStreaming = false
                                isThinking = false
                            }
                            ReplayStep.SimulateRegenerate -> {
                                revisionCount++
                                assistantText = ""
                                assistantThoughts = ""
                                assistantTools = emptyList()
                                isStreaming = true
                            }
                            ReplayStep.SimulateSseDisconnectAndRecover -> {
                                // Simulates brief transport drop while run stays logically active
                            }
                            ReplayStep.RequestUserScrollUp -> {
                                // Scroll up to earlier turn to emulate reading history
                                val targetTurn = (activeTurnIndex - 3).coerceAtLeast(0)
                                listState.animateScrollToItem(targetTurn, 0)
                                delay(120L)
                                isReadingHistory = true
                                telemetry.startReadingAnchorTracking(listState)
                            }
                            ReplayStep.Complete -> {
                                isThinking = false
                                isStreaming = false
                                telemetry.markStreamCompleted()
                            }
                        }
                    }
                    if (isStreaming) {
                        isThinking = false
                        isStreaming = false
                        telemetry.markStreamCompleted()
                    }
                    // Observe post-completion settling for 1.5s to catch any late jumps or extra scrolls
                    delay(1_500L)
                    benchFinished = true
                    telemetry.finishAndSave(this@StreamingReplayActivity)
                    StreamingRenderDebugConfig.revealModeOverride = null
                    if (autoFinish) {
                        delay(200L)
                        finish()
                    }
                }

                ChatGlassScope(liveCompactSurfaces = !isStreaming) {
                    ChatContent(
                        title = scenario.title,
                        currentModelLabel = "Replay / ${scenario.id}",
                        currentModelOptions = listOf(
                            ModelSelectionOption(
                                platformUid = replayPlatform.uid,
                                model = replayPlatform.model,
                                label = "Replay / ${scenario.id}",
                                selected = true
                            )
                        ),
                        currentReasoningMode = ReasoningMode.AUTO,
                        isMenuItemEnabled = false,
                        isContextCompacted = false,
                        groupedMessages = groupedMessages,
                        indexStates = indexStates,
                        loadingStates = loadingStates,
                        thinkingSlots = thinkingSlots,
                        enabledPlatformLookup = mapOf(replayPlatform.uid to replayPlatform),
                        canUseChat = true,
                        isIdle = !isStreaming,
                        canSubmitOrEdit = !isStreaming,
                        isAttachmentImportInProgress = false,
                        isLoaded = true,
                        inputState = inputState,
                        selectedAttachments = emptyList(),
                        selectedTextSkills = emptyList(),
                        availableTextSkills = emptyList(),
                        sessionTextSkills = emptyList(),
                        stickerAssetResolver = noOpStickerResolver,
                        onBackAction = { finish() },
                        onChatTitleItemClick = {},
                        onContextRangeItemClick = {},
                        onModelOptionSelected = {},
                        onReasoningModeSelected = {},
                        onExportChatItemClick = {},
                        onEditQuestion = {},
                        onEditAssistant = { _, _ -> },
                        onCopyText = {},
                        onPlatformClick = { _, _ -> },
                        onSelectText = {},
                        onRetry = { _, _ -> },
                        onShowPreviousRevision = { _, _ -> },
                        onShowNextRevision = { _, _ -> },
                        bindRichInteraction = { _, _ -> null },
                        onRichInteractionEvent = { _, _ -> },
                        bindOpenUi = { _, _ -> null },
                        onOpenUiAction = {},
                        onFilesSelected = { _, _ -> },
                        onFileRemoved = {},
                        onTextSkillsSelected = { _, _ -> },
                        onTextSkillRemoved = {},
                        onSessionTextSkillEnabled = { _, _ -> },
                        onSessionTextSkillRemoved = {},
                        onStopButtonClick = {
                            isStreaming = false
                            isThinking = false
                        },
                        onSendButtonClick = {},
                        navigationIcon = Icons.AutoMirrored.Filled.ArrowBack,
                        navigationIconContentDescription = "Back",
                        listState = listState
                    )
                }
            }
        }
    }

    private fun buildPriorTurns(
        count: Int,
        platformUid: String
    ): Pair<List<MessageV2>, List<List<MessageV2>>> {
        if (count <= 0) return emptyList<MessageV2>() to emptyList()
        val users = mutableListOf<MessageV2>()
        val assistants = mutableListOf<List<MessageV2>>()
        repeat(count) { idx ->
            users += MessageV2(
                id = 100 + idx,
                chatId = 1,
                content = "历史对话第 ${idx + 1} 轮：请简要回顾流式渲染模块的设计约束。",
                platformType = null
            )
            assistants += listOf(
                MessageV2(
                    id = 500 + idx,
                    chatId = 1,
                    content = "第 ${idx + 1} 轮历史回复：在长会话场景下，历史消息块应当保持稳定的 Compose Key 与解析缓存，避免在最新一轮流式生成时被重复解析或反复重组。同时用户上滑阅读历史时，视口锚点应保持稳定。",
                    platformType = platformUid
                )
            )
        }
        return users to assistants
    }
}
