# AGENTS.md

This file provides guidance to AI coding agents working on this Android codebase.

## Project Overview

ChatWithChat is an Android chat app supporting multiple AI providers (OpenAI, Anthropic, Google, Groq, Ollama, OpenRouter). Built with Kotlin, Jetpack Compose, MVVM architecture, and Hilt DI.

## Build Commands

```bash
# Development build
./gradlew assembleDebug

# Release build
./gradlew assembleRelease
./gradlew bundleRelease  # AAB format for Play Store

# Run all unit tests
./gradlew test

# Run a single test class
./gradlew test --tests "cn.nabr.chatwithchat.ExampleUnitTest"

# Run a single test method
./gradlew test --tests "cn.nabr.chatwithchat.ExampleUnitTest.addition_isCorrect"

# Instrumented tests (requires device/emulator)
./gradlew connectedAndroidTest

# Run single instrumented test
./gradlew connectedAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=cn.nabr.chatwithchat.ExampleInstrumentedTest

# Clean build
./gradlew clean assembleDebug
```

## Linting

- **Tool**: ktlint 1.3.1 (enforced via GitHub Actions)
- **Style**: `android_studio` code style
- **Run locally**: Use ktlint CLI or IDE integration
- Linting runs automatically on PRs to main branch
- Try `ktlint --format` and check before committing
- For annotations, A comment inside or on same line after a 'value_parameter' is not allowed. It may be placed on a separate line above.

## Code Style Guidelines

### Formatting

- **Indentation**: 4 spaces (no tabs)
- **Line length**: No hard limit (max_line_length = off)
- **Trailing commas**: Disabled
- **Final newline**: Required
- **Line endings**: LF
- **Checkstyle tool**: ktlint

### Imports

Order imports as follows (alphabetically within each group):
1. Android imports (`android.*`)
2. AndroidX imports (`androidx.*`)
3. Third-party libraries (`ai.koog.*`, `com.*`, `io.ktor.*`)
4. Dagger/Hilt (`dagger.*`)
5. Project imports (`cn.nabr.chatwithchat.*`)
6. Java stdlib (`java.*`)
7. Javax (`javax.*`)
8. Kotlin/Kotlinx (`kotlin.*`, `kotlinx.*`)

Wildcard imports allowed for: `java.util.*`, `kotlinx.android.synthetic.**`

### Naming Conventions

| Element | Convention | Example |
|---------|------------|---------|
| Classes | PascalCase | `ChatViewModel`, `MessageV2` |
| Interfaces | PascalCase | `ChatRepository`, `SettingDataSource` |
| Implementations | `*Impl` suffix | `ChatRepositoryImpl` |
| ViewModels | `*ViewModel` suffix | `HomeViewModel` |
| Composables | PascalCase | `ChatScreen`, `UserChatBubble` |
| Functions | camelCase | `fetchMessages()`, `updateChatTitle()` |
| Variables | camelCase | `chatRoom`, `enabledPlatforms` |
| Private backing fields | `_` prefix | `_chatRoom`, `_question` |
| Constants | SCREAMING_SNAKE_CASE | `DB_NAME`, `DB_NAME_V2` |
| Boolean flags | `is*` prefix | `isLoaded`, `isSelectionMode` |
| Entities (versioned) | `*V2` suffix | `MessageV2`, `ChatRoomV2` |

### File Organization

- One primary class per file
- File name matches primary class name
- Related private composables can be in same file
- Package structure: `data/`, `di/`, `presentation/`, `util/`

## Type Patterns

### StateFlow for UI State

```kotlin
private val _chatRoom = MutableStateFlow(ChatRoomV2(...))
val chatRoom = _chatRoom.asStateFlow()

// Update pattern
_chatRoom.update { it.copy(title = newTitle) }
```

### Sealed Classes for States

```kotlin
sealed class ApiState {
    data object Loading : ApiState()
    data class Success(val textChunk: String) : ApiState()
    data class Error(val message: String) : ApiState()
    data object Done : ApiState()
}
```

### Data Classes with Defaults

```kotlin
data class Platform(
    val name: ApiType,
    val selected: Boolean = false,
    val token: String? = null
)
```

## Error Handling

### Flow-based API Error Handling

```kotlin
return client.executeStreaming(prompt, model = model)
    .map { chunk -> ApiState.Success(chunk.text) }
    .catch { throwable -> emit(ApiState.Error(throwable.message ?: "Unknown Error")) }
    .onStart { emit(ApiState.Loading) }
    .onCompletion { emit(ApiState.Done) }
```

### Null Safety Patterns

```kotlin
// Elvis operator for defaults
val token = platform.token ?: ""

// Safe call with let
platform.systemPrompt?.let { system(it) }

// Safe collection access
assistantMessages.getOrNull(idx)?.takeIf { idx < userMessages.lastIndex }

// checkNotNull for required SavedStateHandle values
private val chatRoomId: Int = checkNotNull(savedStateHandle["chatRoomId"])
```

### Early Returns for Validation

```kotlin
fun retryChat(platformIndex: Int) {
    if (platformIndex >= enabledPlatformsInChat.size || platformIndex < 0) return
    val platform = _enabledPlatformsInApp.value.firstOrNull { ... } ?: return
    // proceed with valid data
}
```

## Coroutine Patterns

### ViewModel Scope

```kotlin
init {
    viewModelScope.launch { fetchMessages() }
}

fun askQuestion() {
    viewModelScope.launch {
        chatRepository.completeChat(...).handleStates(...)
    }
}
```

### Composable Side Effects

```kotlin
LaunchedEffect(isIdle) {
    listState.animateScrollToItem(...)
}

val scope = rememberCoroutineScope()
scope.launch { /* one-off action */ }
```

## Compose Patterns

### State Collection

```kotlin
val chatRoom by chatViewModel.chatRoom.collectAsStateWithLifecycle()
```

### Hilt ViewModel Injection

```kotlin
@Composable
fun ChatScreen(
    chatViewModel: ChatViewModel = hiltViewModel(),
    onBackAction: () -> Unit
)
```

### Scaffold Structure

```kotlin
Scaffold(
    topBar = { ... },
    bottomBar = { ... },
    floatingActionButton = { ... }
) { innerPadding ->
    LazyColumn(modifier = Modifier.padding(innerPadding)) { ... }
}
```

### Modifier Chaining

```kotlin
Modifier
    .fillMaxWidth()
    .padding(horizontal = 16.dp)
    .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(24.dp))
```

## Dependency Injection

### Module Pattern

```kotlin
@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {
    @Provides
    @Singleton
    fun provideNetworkClient(): NetworkClient = NetworkClient(CIO)
}
```

### Repository Binding

```kotlin
@Provides
@Singleton
fun provideChatRepository(...): ChatRepository = ChatRepositoryImpl(...)
```

## Architecture Notes

- **Min SDK**: 31 (Android 12)
- **Target SDK**: 36
- **Java**: 17
- **Pattern**: MVVM with Repository layer
- **DI**: Hilt
- **Database**: Room with schema versioning
- **Network**: Ktor with CIO engine
- **Serialization**: kotlinx.serialization
- **UI**: Material 3 with dynamic theming

## UI Design Specification

Before adding or modifying any UI screen, flow, dialog, or component, read and follow the UI specification suite:

- `docs/ui/DESIGN.md` — Design philosophy, information architecture (including cloud feature placement), color & WCAG AA contrast rules, glass degradation matrix, subtitle/radius constraints, and motion rules.
- `docs/ui/UI_COMPONENTS.md` — Existing reusable components, modifiers, calling conventions, and selection guidelines.
- `docs/ui/UI_REVIEW.md` — Mandatory PR review checklist, red-line prohibitions, P0–P3 severity rubric, and tracked legacy debt.

**Highest-priority UI rule**: New features must reuse existing page structures and components first. Do not refactor unrelated existing UI when adding features, do not map internal server concepts directly into user-facing UI, and do not duplicate existing entry points.

## Testing

Test files location:
- Unit tests: `app/src/test/kotlin/`
- Instrumented tests: `app/src/androidTest/kotlin/`

Test naming: `methodName_condition_expectedResult` or simple descriptive names

##attention
调整 CWC 的长期产品目标与架构方向。

CWC 应当提供统一的 AI 聊天产品体验，直连与云端属于两种执行方式。除客观依赖云端基础设施的能力外，所有用户可感知的功能均需要双向对齐。

对齐必须是双向的。直连已有的功能需要在云端实现，云端已有且技术上能够在本地完成的功能也需要在直连实现。不得通过删除、隐藏、降级现有功能实现表面一致。

优先复用现有成熟 UI 和业务逻辑，保留原有设计语言，不进行无关的视觉重设计。逐步消除重复的聊天界面、输入组件、模型管理、消息渲染及会话操作实现。

允许两种模式采用不同的数据存储、网络传输、工具执行、任务调度和记忆引擎，但必须统一用户操作、业务语义、消息结构及状态表达。

首先对 Android 客户端和 ChatWithChatServer 最新源码进行完整审查，覆盖所有设置项、菜单、长按操作、消息操作、工具调用和实际请求链路。建立可持续维护的功能对齐矩阵，明确每项功能的实现状态、差异、原因及验收标准。

不得将当前服务端尚未实现、协议尚未支持、客户端尚未接入等工程缺口归类为云端固有限制。所有例外必须给出具体的技术依赖依据。

后续新增功能默认要求同时支持直连和云端，并纳入双模式回归测试。

## CWC 全平台功能对齐规范

- Android、Web、Desktop 属于同一产品；直连和云端是两种执行方式。新增通用能力必须评估适用平台与两种 Runtime，不得只按单一页面或模式实现。
- 双向对齐：已有直连能力需评估云端实现，已有云端能力需评估是否可在本地实现；不得通过删除、隐藏或降级已有能力制造一致。
- 公共消息结构、运行事件、状态语义和业务操作由共享协议定义。协议修改要同步更新 Server、Android、Web/Desktop SDK 与消费者测试。
- 存储、传输、Provider 调用、工具执行和调度可以按 Runtime/平台适配；用户操作和业务语义保持一致。
- 任何平台差异都要记录具体的浏览器、OS、硬件或云端依赖依据。协议未实现、入口未接入或测试未跑属于工程缺口。
- 新功能要接通 UI 操作、业务执行、持久化和重启恢复，并纳入 Direct/Cloud 回归；接口、Schema、Mock 或构建成功不能单独作为交付证明。
- 功能矩阵和工具矩阵随实际实现更新。标注未验证时说明缺少的证据，不把局部测试扩大为端到端验收。
- UI 优先复用本平台现有页面结构和组件，保留设计语言，不做无关重设计或重复入口。

## CWC Git 与工作区管理规则

正式开发目录仅限 `E:\code\CWCFamily` 下的 `ChatWithChat`（Android）、`ChatWithChatServer`（Server）和 `ChatWithChatDesktop`（Desktop/Web）。三个项目各自保留独立 Git 仓库。

1. 未经用户明确授权，禁止创建新的 Git Worktree、仓库副本或额外开发分支。
2. 禁止在 `E:\code` 下随意创建项目副本，包括临时克隆和解压的开发快照。
3. 禁止通过复制整个仓库实现并行开发。
4. 多 Agent 默认在同一工作区按文件划分职责，避免同时修改同一文件。
5. 禁止擅自切换开发基线。操作前核对仓库根目录、当前分支、HEAD 和未提交修改。
6. 禁止遗留无归属的临时开发目录。临时材料须注明用途、归属和清理安排。
