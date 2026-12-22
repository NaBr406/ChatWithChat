# ChatWithChat UI 组件手册（UI_COMPONENTS.md）

> [!CAUTION]
> **最高优先级原则**
>
> **新功能必须优先复用本手册中的已有组件与页面模板。严禁在业务页面里重造风格相似的按钮、弹窗、菜单、顶栏或玻璃容器；若现有组件为文件级 `private`（下文已标注），应先将其提取为公共组件，而非复制代码另起一套。**

配套文档：[DESIGN.md](./DESIGN.md)（设计规范与信息架构）、[UI_REVIEW.md](./UI_REVIEW.md)（验收门禁与历史台账）。

---

## 1. 快速选型决策表

| 你想做什么 | 唯一推荐组件 / 修饰符 | 所在文件 |
| --- | --- | --- |
| 绘制页面主背景（含深色光晕） | `Modifier.settingsCanvasBackground()` | [SettingsMaterial.kt](../../app/src/main/kotlin/cn/nabr/chatwithchat/presentation/common/SettingsMaterial.kt) |
| 二级页/设置页顶部导航栏 | `SettingsTopAppBar` | [SettingsMaterial.kt](../../app/src/main/kotlin/cn/nabr/chatwithchat/presentation/common/SettingsMaterial.kt) |
| 聊天/抽屉等叠加滚动内容的顶栏 | `CenterAlignedTopAppBar` + `Modifier.chatTopBarBackground()` + `ChatGlassIconButton` | [ChatGlass.kt](../../app/src/main/kotlin/cn/nabr/chatwithchat/presentation/ui/chat/ChatGlass.kt) |
| 分组卡片容器 | `SettingsMaterialGroup` | [SettingsMaterial.kt](../../app/src/main/kotlin/cn/nabr/chatwithchat/presentation/common/SettingsMaterial.kt) |
| 设置页分区与单行卡片 | `SettingsSection`（设置页内部分区）+ `SettingsRow`（`internal`，账号、记忆及提供商页共用） | [SettingScreen.kt](../../app/src/main/kotlin/cn/nabr/chatwithchat/presentation/ui/setting/SettingScreen.kt) |
| 表单字段标题与问号解释气泡 | `SettingsFieldTitle` / `SettingsHelpTooltipIcon` | [SettingsHelpTooltip.kt](../../app/src/main/kotlin/cn/nabr/chatwithchat/presentation/common/SettingsHelpTooltip.kt) |
| 供应商协议/地址/高级连接表单 | `ProviderConnectionFields` | [ProviderConnectionFields.kt](../../app/src/main/kotlin/cn/nabr/chatwithchat/presentation/common/ProviderConnectionFields.kt) |
| 确认 / 警告 / 单字段轻量编辑弹窗 | `HigActionDialog` | [HigActionDialog.kt](../../app/src/main/kotlin/cn/nabr/chatwithchat/presentation/common/HigActionDialog.kt) |
| 顶栏更多菜单 / 长按操作菜单 | `OverflowMenuButton` / `OverflowMenu` + `OverflowMenuItem` | [OverflowMenu.kt](../../app/src/main/kotlin/cn/nabr/chatwithchat/presentation/common/OverflowMenu.kt) |
| 底部玻璃选择面板 | `ChatGlassSelectionSheet` | [ChatGlass.kt](../../app/src/main/kotlin/cn/nabr/chatwithchat/presentation/ui/chat/ChatGlass.kt) |
| 模型与推理强度切换 | `ModelSelectionMenu` | [ModelSelectionMenu.kt](../../app/src/main/kotlin/cn/nabr/chatwithchat/presentation/ui/chat/ModelSelectionMenu.kt) |
| 对话输入框（折叠/展开两态） | `ChatComposer` | [ChatComposer.kt](../../app/src/main/kotlin/cn/nabr/chatwithchat/presentation/ui/chat/ChatComposer.kt) |
| 管理列表页悬浮创建按钮 | `SettingsGlassFab` | [SettingsLiquidGlass.kt](../../app/src/main/kotlin/cn/nabr/chatwithchat/presentation/ui/setting/SettingsLiquidGlass.kt) |

---

## 2. 主题、材质与基础配色函数

全部定义于 `cn.nabr.chatwithchat.presentation.common`（[SettingsMaterial.kt](../../app/src/main/kotlin/cn/nabr/chatwithchat/presentation/common/SettingsMaterial.kt)）。

### 2.1 状态读取与画布背景

```kotlin
// 读取插值中的中性色板（随 280ms 主题过渡同步变化）
val colors: SettingsMaterialColors = settingsMaterialColors()

// 读取目标明暗态（离散开关必须用它，避免主题切换中点闪切与逐帧重组）
val isDark: Boolean = isSettingsDarkTheme()
```

**页面画布标准骨架**：
```kotlin
Scaffold(
    modifier = Modifier
        .fillMaxSize()
        .settingsCanvasBackground(),
    topBar = {
        SettingsTopAppBar(
            title = stringResource(R.string.example_title),
            onNavigationClick = onBack
        )
    },
    containerColor = Color.Transparent // 必须透明，否则会遮挡深色光晕
) { innerPadding ->
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(innerPadding)
            .consumeWindowInsets(innerPadding)
            .padding(horizontal = 16.dp)
    ) {
        // ...
    }
}
```

### 2.2 Material 3 原生控件单色配色桥接

所有新界面中的 M3 控件必须显式传入以下配色函数，禁止依赖默认紫色/Teal 主题色：

| 控件 | 必须传入的配色函数 | 说明 |
| --- | --- | --- |
| `Button` | `colors = settingsButtonColors()` | 主操作反色填充（`primaryLabel` 底 + `canvas` 字） |
| `TextButton` | `colors = settingsTextButtonColors()` | 次级文字按钮（`primaryLabel` 字） |
| `OutlinedTextField` | `colors = settingsTextFieldColors()`, `shape = RoundedCornerShape(10.dp)` | `field` 填底，聚焦边框 `primaryLabel`，未聚焦 `separatorStrong` |
| `Switch` | `colors = settingsSwitchColors()` | 开启 `primaryLabel` 轨 + `canvas` 滑块，关闭 `controlFill` 轨 |
| `Checkbox` | `colors = settingsCheckboxColors()` | 单色高对比勾选 |
| `RadioButton` | `colors = settingsRadioButtonColors()` | 单色高对比单选 |
| `Slider` | `colors = settingsSliderColors()` | 单色轨道与滑块 |
| `DropdownMenuItem` | `colors = settingsDropdownMenuItemColors()` | 菜单项主/副/禁用色对齐 |

---

## 3. 液态玻璃体系（Liquid Glass）

定义于 [ChatGlass.kt](../../app/src/main/kotlin/cn/nabr/chatwithchat/presentation/ui/chat/ChatGlass.kt)、[ComposerGlass.kt](../../app/src/main/kotlin/cn/nabr/chatwithchat/presentation/ui/chat/ComposerGlass.kt) 与 [SettingsLiquidGlass.kt](../../app/src/main/kotlin/cn/nabr/chatwithchat/presentation/ui/setting/SettingsLiquidGlass.kt)。

### 3.1 `ChatGlassScope` 与背景采集
- **适用场景**：聊天页、空聊天页、侧边历史抽屉等存在玻璃悬浮控件的区域。
- **关键参数**：
  - `backdrop: LayerBackdrop = rememberLayerBackdrop()`
  - `enabled: Boolean = true`
  - `liveCompactSurfaces: Boolean = true`（流式生成期间传 `isIdle`，自动将 40dp 小圆钮切至低开销 `AmbientChatBackdrop`）
- **列表采集**：
  - 内容滚动层调用 `Modifier.captureChatBackdrop(backdrop, useOffscreenLayer)`（无 OpenUI 的普通页面如抽屉直接用 `Modifier.layerBackdrop(backdrop)`）。
  - 含 OpenUI WebView 的页面必须先经 `ChatGlassPolicy.requiresOffscreenCompositing(...)` 检查，防止硬件 WebView 触发 Vulkan 崩溃。

### 3.2 玻璃控件与修饰符

| 组件 / 修饰符 | 可见性 | 关键参数 | 适用场景与注意项 |
| --- | --- | --- | --- |
| `ChatGlassIconButton` | `internal` | `onClick`, `content` | 顶栏与抽屉的 40dp 视觉圆钮（外包 48dp 触控热区）。流式期间自动降级至环境画布采样。 |
| `ChatGlassSelectionSheet` | `internal` | `onDismissRequest`, `content` | 底部弹层（顶角 `28dp` + `DragHandle` + `chatSelectionGlass`）。用于引用来源、技能选择、上下文范围。 |
| `Modifier.composerGlass` | `internal` | `backdrop: Backdrop?`, `shape: Shape`, `tintAlpha: Float? = null` | 大面玻璃（`blur 6dp / lens 10,16dp`）。`backdrop == null` 时自动降级为 `grouped` + `0.5dp separatorStrong`。 |
| `Modifier.compactComposerGlass` | `internal` | `backdrop: Backdrop?` | 小圆钮玻璃（`blur 2dp / lens 12,24dp`）。深色降级自带垂直渐变与顶部高光环。 |
| `Modifier.chatSelectionGlass` | `internal` | `shape: Shape`, `tintAlpha: Float? = null` | 跨窗口 Popup/Dialog/Sheet 玻璃，内部自动通过 `WindowAlignedBackdrop` 对齐主窗口坐标。 |
| `Modifier.chatTopBarBackground` | `internal` | 无 | 顶栏垂直渐隐遮罩（`0.96 → 0.85 → 0.30 → 0`），用于内容滚入顶栏下方时柔和过渡。 |
| `SettingsGlassFab` | `internal` | `backdrop`, `label`, `icon`, `onClick`, `shape = CircleShape` | 设置/管理列表页悬浮主操作按钮（注意：后续需补齐统一低配降级判断，见 [UI_REVIEW.md](./UI_REVIEW.md)）。 |

---

## 4. 导航栏、卡片容器与设置/表单组件

### 4.1 `SettingsTopAppBar`
- **位置**：[SettingsMaterial.kt](../../app/src/main/kotlin/cn/nabr/chatwithchat/presentation/common/SettingsMaterial.kt)（`public`）
- **关键参数**：`title: String`, `onNavigationClick: () -> Unit`, `navigationEnabled: Boolean = true`, `titleStyle: TextStyle = MaterialTheme.typography.titleMedium`, `actions: @Composable RowScope.() -> Unit = {}`
- **行为**：自带 `Modifier.settingsCanvasBackground()` 与透明容器，居中 SemiBold 标题 + 左侧返回图标。**新页面禁止传入非常规 `titleStyle`**，保持全局统一。

### 4.2 `SettingsMaterialGroup`
- **位置**：[SettingsMaterial.kt](../../app/src/main/kotlin/cn/nabr/chatwithchat/presentation/common/SettingsMaterial.kt)（`public`）
- **关键参数**：`shape: Shape = RoundedCornerShape(12.dp)`, `showBorder: Boolean = false`, `content: @Composable ColumnScope.() -> Unit`
- **适用场景**：设置独立行卡片、表单属性分组卡片、状态提示卡片。默认无边框（`grouped` 底色与 `canvas` 形成柔和对比）。

### 4.3 设置分区与行组件（`SettingsSection` / `SettingsRow` / `SettingItem`）
- **`SettingsSection` & `SettingsRow`**（[SettingScreen.kt](../../app/src/main/kotlin/cn/nabr/chatwithchat/presentation/ui/setting/SettingScreen.kt)）：
  - `SettingsRow` 已开放模块内复用，开关由整行响应，尾部 `Switch` 的 `onCheckedChange` 传 `null`。`SettingsSection` 目前只在设置页内部使用。`AdvancedSettingsRow(title, expanded, onClick)` 共用于账号记忆与提供商高级设置，默认收起。
  - `SettingsSection(title, helpText, content)`：分区标题（`top 28dp / bottom 16dp`）+ 子卡片间 `4dp` 间距。
  - `SettingsRow(title, onClick, leadingIcon, leadingIconTint, toggleValue, enabled, destructive, titleTrailingContent, trailingContent)`：单行独立 `12dp` 卡片、最小高 `48dp`、`22dp` 图标居中于 `28dp` 槽位、右侧状态文字或 `Switch`（内部已归零 `LocalMinimumInteractiveComponentSize` 防止开关行变高）。**默认单行无解释副标题**。
- **`SettingItem`**（[SettingItem.kt](../../app/src/main/kotlin/cn/nabr/chatwithchat/presentation/common/SettingItem.kt)，`public`）：
  - 既有二级页（如 `AboutScreen`、`PlatformSettingScreen`）使用的带 `ListItem` 与可选 `HorizontalDivider` 行组件。**新增功能仅在「同卡内展示实际业务键值」（如平台名称/版本号）时才使用，禁止用来堆砌解释性副标题。**

### 4.4 账号与授权组件

- [FirstAccountScreen.kt](../../app/src/main/kotlin/cn/nabr/chatwithchat/presentation/ui/main/FirstAccountScreen.kt) 的 `AccountLoginForm`、`AccountRestoreActions`、`AccountLogoutDialog` 供首次启动与 [CloudAccountScreen.kt](../../app/src/main/kotlin/cn/nabr/chatwithchat/presentation/ui/chat/CloudAccountScreen.kt) 共用。登录、注册和恢复登录的回调由所在页面处理。
- [CloudAccountModelRoles.kt](../../app/src/main/kotlin/cn/nabr/chatwithchat/presentation/ui/setting/CloudAccountModelRoles.kt) 中 `CloudAccountModelRoles` 仅供模型管理设置默认回答模型；`CloudAccountMemorySettings` 在账号页管理记忆。`CloudConsentCheckbox` 让说明文字和复选框共享一个触控与无障碍节点。
- [AccountSkillsPanel.kt](../../app/src/main/kotlin/cn/nabr/chatwithchat/presentation/ui/setting/AccountSkillsPanel.kt) 嵌入 `SkillsScreen`，用 `SettingsRow` 列出账号版本，用 `HigActionDialog` 和 `SkillContentBlock` 审阅上传或撤销。聊天两处输入区共用 `skillOptions` 与原技能选择器，不在设置页重复提供启用入口。
- [CloudModelSyncSettings.kt](../../app/src/main/kotlin/cn/nabr/chatwithchat/presentation/ui/setting/CloudModelSyncSettings.kt) 只嵌入现有提供商编辑页。选择模型后显示上传确认，单次同步与以后自动同步分别授权。

### 4.5 表单专用组件

| 组件 | 位置 | 关键参数 | 适用场景 |
| --- | --- | --- | --- |
| `SettingsFieldTitle` | [SettingsHelpTooltip.kt](../../app/src/main/kotlin/cn/nabr/chatwithchat/presentation/common/SettingsHelpTooltip.kt) | `title`, `helpText = null`, `trailing = null` | 表单输入框上方标题行（替代浮动 label），自带 `?` 帮助气泡入口 |
| `SettingsHelpTooltipIcon` | [SettingsHelpTooltip.kt](../../app/src/main/kotlin/cn/nabr/chatwithchat/presentation/common/SettingsHelpTooltip.kt) | `helpText` | 非聚焦帮助气泡（最大 `300×260dp`，优先锚点上方弹出，不收起键盘） |
| `ProviderConnectionFields` | [ProviderConnectionFields.kt](../../app/src/main/kotlin/cn/nabr/chatwithchat/presentation/common/ProviderConnectionFields.kt) | 协议、名称、URL、headers、策略、`credentialField` | **所有供应商新增与编辑场景（含云端 API Key 同步扩展）必须复用**，已内置「基本信息 / 连接凭据 / 折叠高级项」三卡结构 |
| `SecretVisibilityToggle` | [TokenInputField.kt](../../app/src/main/kotlin/cn/nabr/chatwithchat/presentation/common/TokenInputField.kt) | `visible`, `onToggle` | 密码/API Key/Token 输入框尾部的显隐切换按钮 |
| `RadioItem` | [RadioItem.kt](../../app/src/main/kotlin/cn/nabr/chatwithchat/presentation/common/RadioItem.kt) | `value`, `selected`, `title`, `description`, `onSelected` | 底部面板或单选页中的单选条目（如 `ContextRangeSheet`） |
| `PrimaryLongButton` | [PrimaryLongButton.kt](../../app/src/main/kotlin/cn/nabr/chatwithchat/presentation/common/PrimaryLongButton.kt) | `enabled`, `onClick`, `text` | 全宽 `56dp` 主操作按钮（登录/向导下一步）；新增独立按钮建议使用 `10dp` 圆角 |

---

## 5. 弹窗与浮层组件（Dialogs & Overlays）

### 5.1 `HigActionDialog`（标准模态弹窗）
- **位置**：[HigActionDialog.kt](../../app/src/main/kotlin/cn/nabr/chatwithchat/presentation/common/HigActionDialog.kt)（`public`）
- **关键参数**：
  - `title: String`, `message: String?`, `detail: String? = null`
  - `primaryActionLabel: String`, `onPrimaryAction: () -> Unit`, `isPrimaryActionEnabled: Boolean = true`
  - `secondaryActionLabel: String? = null`, `onSecondaryAction: (() -> Unit)? = null`
  - `primaryActionColor: Color = settingsInteractiveColor()`（危险/破坏性操作传语义 `errorText`）
  - `isDismissible: Boolean = true`
  - `content: @Composable ColumnScope.() -> Unit = {}`（支持嵌入 `OutlinedTextField` 等轻量表单）
- **适用场景**：删除/退出/清除二次确认、权限前置说明、单字段改名、同步冲突二选一决策。**禁止在新代码中使用原生 Material `AlertDialog`。**

### 5.2 `OverflowMenu` 家族（操作菜单）
- **位置**：[OverflowMenu.kt](../../app/src/main/kotlin/cn/nabr/chatwithchat/presentation/common/OverflowMenu.kt)（`internal`）
- **组件**：
  - `OverflowMenuButton(contentDescription) { dismiss -> ... }`：自带 `36dp` 圆形激活底纹 `MoreHoriz` 图标按钮 + 菜单。
  - `OverflowMenu(expanded, onDismissRequest) { ... }`：独立菜单体（宽 `208..280dp`，`20dp` 圆角，`field` 实底 + `0.5dp separator` + `12dp` 阴影）。
  - `OverflowMenuSurface { ... }`：用于自定义定位 Popup（如输入框 `+` 菜单）复用相同菜单视觉。
  - `OverflowMenuItem(@StringRes label, icon, enabled = true, isDestructive = false, supportingText = null, onClick)` + `OverflowMenuDivider()`。
- **适用场景**：顶栏二级操作、消息气泡长按菜单、附件菜单。

---

## 6. 聊天核心组件（Chat Domain）

| 组件 | 位置 | 适用场景与约束 |
| --- | --- | --- |
| `ChatShellScreen` | [ChatShellScreen.kt](../../app/src/main/kotlin/cn/nabr/chatwithchat/presentation/ui/chat/ChatShellScreen.kt) | 统一承载侧边抽屉（`ChatHistoryDrawer`）、IME 隔离、返回手势栈与删除/复制弹窗。空会话与会话详情共享此壳。 |
| `ModelSelectionMenu` | [ModelSelectionMenu.kt](../../app/src/main/kotlin/cn/nabr/chatwithchat/presentation/ui/chat/ModelSelectionMenu.kt) | 顶栏居中模型与推理模式切换器（点击在正下方弹 `16dp` 玻璃面板）。**云端模型与本地模型统一走此入口**，来源标签由菜单按语言显示，`subtitle` 用于同名模型。`chatModelOptions` 读取 `richTurns`，复用 `reasoningCapabilityForModel`；仅显示云模型可配置的档位。 |
| `ChatComposer` | [ChatComposer.kt](../../app/src/main/kotlin/cn/nabr/chatwithchat/presentation/ui/chat/ChatComposer.kt) | 折叠/展开两态玻璃输入框；发送与停止复用同一 `32dp` 圆形按钮；支持可选 `taskHeader` 融合顶部任务条；`availableTextSkills` 无默认值防漏传。 |
| `UserChatBubble` / `OpponentChatBubble` | [ChatBubble.kt](../../app/src/main/kotlin/cn/nabr/chatwithchat/presentation/ui/chat/ChatBubble.kt) | 用户右侧 `#0062CC` 气泡（纯图不绘空框）；助手无气泡全宽正文，内置 `ThinkingBlock`、Markdown/RichContent/OpenUI 路由、引用胶囊、表情包、动作栏与修订翻页。 |
| `ThinkingBlockContent` | [ThinkingBlock.kt](../../app/src/main/kotlin/cn/nabr/chatwithchat/presentation/ui/chat/ThinkingBlock.kt) | 思考与工具执行过程折叠块，绑定 `Orb` 状态球、`1700ms` 扫光与穿插 `ToolActivityLine`。 |
| `RoundNavigatorOverlay` + `CompletedRoundButton` | [RoundNavigatorOverlay.kt](../../app/src/main/kotlin/cn/nabr/chatwithchat/presentation/ui/chat/RoundNavigatorOverlay.kt) | 顶栏轮次计数与右上角玻璃导航面板（最大宽 `420dp`、`14dp` 圆角），用于长会话快速跳转。 |
| `SourceMetadataBlock` + `CitationSourcesSheet` | [InlineCitations.kt](../../app/src/main/kotlin/cn/nabr/chatwithchat/presentation/ui/chat/InlineCitations.kt) | 行内引用芯片与回答底部 3 站点叠标来源胶囊，点击打开玻璃底部面板查看来源卡片。 |
| `TokenUsageRow` | [TokenUsageRow.kt](../../app/src/main/kotlin/cn/nabr/chatwithchat/presentation/ui/chat/TokenUsageRow.kt) | 回答底部的可折叠紧凑 Token 与缓存命中率行。 |
| `ChatMarkdown` / `RichChatContent` / `OpenUiChatContent` | [ChatMarkdown.kt](../../app/src/main/kotlin/cn/nabr/chatwithchat/presentation/ui/chat/ChatMarkdown.kt)、[RichChatContent.kt](../../app/src/main/kotlin/cn/nabr/chatwithchat/presentation/ui/chat/richcontent/RichChatContent.kt)、[OpenUiContent.kt](../../app/src/main/kotlin/cn/nabr/chatwithchat/presentation/ui/chat/openui/OpenUiContent.kt) | 助手回答三类内容渲染器，统一接入 `LocalStreamingReveal` 与明暗主题。 |
