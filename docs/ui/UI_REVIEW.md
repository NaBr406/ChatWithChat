# ChatWithChat UI 验收标准与遗留台账（UI_REVIEW.md）

> [!CAUTION]
> **最高优先级原则（PR 一票否决红线）**
>
> **新功能必须优先复用现有页面结构与组件。禁止因新增业务功能擅自重构既有 UI，禁止将服务端内部概念直接映射为用户界面，禁止重复建设已有功能入口。**

配套文档：[DESIGN.md](./DESIGN.md)（设计规范与信息架构）、[UI_COMPONENTS.md](./UI_COMPONENTS.md)（组件与调用手册）。

---

## 1. 禁止事项（Red Lines）

以下任一项出现在新增页面、新功能或云端重构 PR 中，**直接打回**：

1. **禁止擅自翻新既有页面**：非本次任务范围内的既有页面与既有弹窗保持原样，不得借新增功能顺手重写旧界面。
2. **禁止暴露服务端内部概念**：禁止在普通用户界面展示「凭据版本」「授权代次」「revision」「unconfirmed」「sync cursor」「Observer/Reflector 原始调试态」等工程术语或原始异常堆栈/错误码。
3. **禁止重复造入口**：API Key 同步必须复用现有供应商编辑器（`ProviderConnectionFields` / `PlatformSettingScreen`），模型选择必须复用 `ModelSelectionMenu`，禁止在聊天页顶部或消息流中堆叠一排裸 `TextButton`（类似调试面板）。
4. **禁止常驻解释性副标题**：新增设置页、管理页、导航入口及配置项禁止在行下添加常驻解释副标题（状态同行展示，补充说明放 `SettingsHelpTooltipIcon`；错误提示、必要授权说明与真实业务内容除外）。
5. **禁止不达标文字对比度**：浅色模式下严禁直接用 `AppleGreen`（2.22:1）、`AppleOrange`（2.20:1）、`AppleRed`（3.55:1）作为文字颜色；语义文字必须使用通过 WCAG AA（≥ 4.5:1）的 `successText / warningText / errorText`。
6. **禁止绕过玻璃降级与渲染安全**：禁止任何页面裸调 `drawBackdrop` 绕过设备内存/省电降级判定；含 OpenUI WebView 的页面严禁启用不安全的 live backdrop capture；禁止两层 `lens()` 玻璃嵌套叠加。
7. **禁止在新增代码中使用原生 `AlertDialog` 或硬编码文案**：新弹窗一律使用 `HigActionDialog`；所有面向用户的文案必须进入 `strings.xml`（同步中英资源）。
8. **禁止破坏预测性返回与键盘隔离**：Pop 方向转场禁止使用 `spring` 或前段过陡曲线；抽屉开启期间不得让背后聊天页随键盘顶起。

---

## 2. 新页面 / 新功能验收清单（UI Review Checklist）

### 2.1 信息架构与复用
- [ ] 是否优先复用了现有页面结构与 [UI_COMPONENTS.md](./UI_COMPONENTS.md) 中的组件（若依赖文件内 `private` 组件，已先提取至公共位置而非复制代码）？
- [ ] 页面层级符合 [DESIGN.md §2.1](./DESIGN.md#21-层级与容器决策规则)（高频才进一级设置，流程/长列表用二级页，轻量选择用 Sheet，不可逆确认用 `HigActionDialog`）？
- [ ] 云端相关能力严格落在 [DESIGN.md §2.2](./DESIGN.md#22-云端与新增功能信息架构映射表) 映射位置，普通用户对服务端连接默认无感，同步冲突仅在发生时出现？
- [ ] 单页主要操作不超过 1 个，界面复杂度未退化为管理后台？

#### 云端文案与状态专项
- [ ] 两处登录提交前均说明自动迁移范围；跳过、恢复登录、切换账号和退出登录的后果明确？
- [ ] 本机不能在其他设备列表中被误退出；远程退出确认里的登录时间与选中行一致？
- [ ] 账号记忆、单条会话记忆和跨会话授权分开。清空与暂停的后果明确，跨会话原文及密钥自动同步均默认不勾选？
- [ ] 续聊确认显示来源和目标名称、发送范围和撤销方式；无出处时不冒充原话，有出处时不显示内部 ID 或版本？检查 `MainCloudContinuationDisclosureTest`，用 `MainCloudScopedComposerWireTest` 验证实际来源绑定。
- [ ] 技能同步是否逐包确认账号、资源与依赖？两台设备分别验证会话选择、暂停、单次使用、更新与撤销。缺少原设备、版本变化、冲突及断网时不能静默代用；只备份的技能不得获得脚本、设备或 MCP 权限。
- [ ] 云端模型选择器对旧服务、未知模型、只有账号默认项的情况隐藏思考选择，对已知模型只显示支持的档位？检查 `ModelSelectionMenuTest`，另在设备上验证切换模型后发送所选档位。
- [ ] 提供商密钥仅显示是否已设置；同步确认列明目标和范围，删除本机提供商不暗示同时删除云端模型？

### 2.2 视觉、排版与对比度
- [ ] 色彩读取自 `settingsMaterialColors()` 及 `settings*Colors()`，未引用 `Color.kt` 遗留 Teal 色值，所有容器 `tonalElevation = 0.dp`？
- [ ] 所有正文、按钮、状态及错误文字在浅色（`#FFFFFF` / `#F8F8FA`）和深色（`#0D0E0F` / `#1C1C1E`）下对比度均 ≥ 4.5:1？
- [ ] 新组件圆角严格落在 7 档收敛表内（`4 / 10 / 12 / 16 / 20 / 28 / Full`）？
- [ ] 新增设置/管理项无常驻解释性副标题，补充说明已收进 `?` 帮助气泡？
- [ ] 中文、英文及 `1.3x` 系统字体缩放下无截断、无横向裁切、无按钮文字换行错位？

### 2.3 材质、玻璃与功耗
- [ ] 使用 `Modifier.settingsCanvasBackground()` 的 `Scaffold` / `TopAppBar` 已设 `containerColor = Color.Transparent`，且同一视口内未重复叠加绘制光晕？
- [ ] 离散明暗判断读取 `isSettingsDarkTheme()`（`LocalIsDarkTheme`），明暗切换 280ms 过渡无中点闪切？
- [ ] 所有玻璃组件接入统一能力判断，已在省电模式 / 低内存降级路径下确认边框与文字清晰可读？
- [ ] 持续动画（光晕、流光、旋转指示）在后台不可见与 `ANIMATOR_DURATION_SCALE == 0` 时不空转？

### 2.4 交互、状态与无障碍
- [ ] 一级操作热区 ≥ `48dp × 48dp`，设置行 ≥ `48dp`（含 `Switch` 行高度与普通行一致），次级密集行 ≥ `44dp`？
- [ ] 空状态、首次加载、刷新加载、网络中断、请求失败、权限缺失 6 类状态均有清晰、可恢复的人话表现？
- [ ] 预测性返回手势（Predictive Back）、软键盘弹出/收起与 Edge-to-Edge 系统栏避让无闪烁、无遮挡？
- [ ] 所有纯图标按钮具备有意义的 `contentDescription`，且列表开关/单选具备正确 `Role` 语义？

---

## 3. 优先级划分标准（P0–P3）

| 优先级 | 定义范围 | 处理原则 |
| --- | --- | --- |
| **P0** | 渲染崩溃、内容不可读、关键操作不可用 | 立即阻断发布并优先修复 |
| **P1** | 性能降级缺失、触控热区不达标、文字对比度不足、布局溢出/遮挡、持续高功耗风险 | 纳入近期必改项，新页面禁止引入 |
| **P2** | 顶栏光晕接缝、非核心组件视觉差异、设置页分组/字号一致性 | 随相关模块迭代顺带收口 |
| **P3** | 历史遗留色值清理、Token 读取方式统一、非阻断代码风格整理 | 低优先级背景清理，不单开大重构 |

---

## 4. 历史遗留问题台账（Tracked Legacy Debt）

> [!NOTE]
> **明确搁置项（暂不改动）**
> - **既有旧弹窗迁移**（[ChatDialogs.kt](../../app/src/main/kotlin/cn/nabr/chatwithchat/presentation/ui/chat/ChatDialogs.kt)、[ChatTaskCards.kt](../../app/src/main/kotlin/cn/nabr/chatwithchat/presentation/ui/chat/ChatTaskCards.kt) 中已稳定运行的原生 `AlertDialog`）：**继续搁置**，仅强制要求新增弹窗使用 `HigActionDialog`。
> - **既有组件历史圆角特例**（`6dp / 8dp / 14dp / 18dp`）与**既有页面已有副标题**：**保持原样**，不为了绝对统一去翻修既有页面。

### P0（阻断级）
- 当前核心 UI 壳层无未解 P0 崩溃项。*(注：OpenUI WebView 与 `layerBackdrop` 共存引发的真机 Vulkan 崩溃已通过 `ChatGlassPolicy` 隔离规避，新接入任何 `AndroidView` / WebView 仍须经 P0 级渲染安全回归验证。)*

### P1（高优治理）
| 编号 | 问题 | 涉及位置 | 整改方向 |
| --- | --- | --- | --- |
| **UI-101** | **语义文字对比度不足**（浅色白底上直接用 `AppleGreen / AppleOrange / AppleRed` 渲染文字） | [SettingsMaterial.kt](../../app/src/main/kotlin/cn/nabr/chatwithchat/presentation/common/SettingsMaterial.kt)、[ToolActivityLine.kt](../../app/src/main/kotlin/cn/nabr/chatwithchat/presentation/ui/chat/ToolActivityLine.kt)、[SettingScreen.kt](../../app/src/main/kotlin/cn/nabr/chatwithchat/presentation/ui/setting/SettingScreen.kt) | 在 `SettingsMaterialColors` 中拆分 `successIcon/Text`、`warningIcon/Text`、`errorIcon/Text`，文字改用达标 AA 色值（`#1B7A38 / #9A5B00 / #C8231A` 及深色对应色）。 |
| **UI-102** | **设置页液态玻璃缺少统一低配/省电降级** | [SettingsLiquidGlass.kt](../../app/src/main/kotlin/cn/nabr/chatwithchat/presentation/ui/setting/SettingsLiquidGlass.kt) | 抽出全应用统一的玻璃能力判定（含省电、低内存、算力受限、采样失败兜底），令 `SettingsGlassFab` 与聊天玻璃共用同一套降级逻辑。 |
| **UI-103** | **深色画布光晕长时间静态阅读功耗风险** | [SettingsMaterial.kt](../../app/src/main/kotlin/cn/nabr/chatwithchat/presentation/common/SettingsMaterial.kt) | 补充后台停止、无交互超时静止、省电模式静态帧，并检查避免 `Scaffold` 与内部 `LazyColumn` 重复挂载 `settingsCanvasBackground()` 导致双倍绘制与叠加过曝，随后做真机 GPU/功耗实测。 |
| **UI-104** | **云端异常状态及授权面板回归** | `MainCloudConversationUi.kt`、`CloudAccountScreen.kt` | 账号、设备、记忆已归入设置，续聊出处已移除内部标识。仍需验证断网恢复、授权撤销、大字体和窄屏；既有续聊确认弹窗的交互迁移另行处理。 |

### P2（体验与视觉一致性）
| 编号 | 问题 | 涉及位置 | 整改方向 |
| --- | --- | --- | --- |
| **UI-201** | **向导顶栏不透明切断深色光晕** | [SetupAppBar.kt](../../app/src/main/kotlin/cn/nabr/chatwithchat/presentation/ui/setup/SetupAppBar.kt) | 改为 `Modifier.settingsCanvasBackground()` + `containerColor = Color.Transparent` 或直接复用 `SettingsTopAppBar`。 |
| **UI-202** | **「回到底部」悬浮按钮与玻璃语言不一致** | [ChatScreen.kt](../../app/src/main/kotlin/cn/nabr/chatwithchat/presentation/ui/chat/ChatScreen.kt) | `ScrollToBottomButton` 适时对齐聊天页 40dp 液态玻璃圆钮（复用 `ChatGlassIconButton` / `compactComposerGlass`）。 |
| **UI-203** | **设置行复用** | `SettingScreen.kt`、`SkillsScreen.kt` | 技能页已使用默认顶栏，`SettingsRow` 可在模块内复用。`SettingsSection` 仍为私有；如需跨功能复用分区，迁移到公共组件后再接入。 |

### P3（清理与风格统一）
| 编号 | 问题 | 涉及位置 | 整改方向 |
| --- | --- | --- | --- |
| **UI-301** | **历史 Teal 色值与未用扩展色板** | [Color.kt](../../app/src/main/kotlin/cn/nabr/chatwithchat/presentation/theme/Color.kt)、[Theme.kt](../../app/src/main/kotlin/cn/nabr/chatwithchat/presentation/theme/Theme.kt) | 确认不再恢复 Teal / `ExtendedColorScheme` 后逐步清理冗余定义。 |
| **UI-302** | **Token 读取双轨与零散硬编码中文** | [TokenUsageRow.kt](../../app/src/main/kotlin/cn/nabr/chatwithchat/presentation/ui/chat/TokenUsageRow.kt)、[ChatBubble.kt](../../app/src/main/kotlin/cn/nabr/chatwithchat/presentation/ui/chat/ChatBubble.kt) | 业务组件逐步统一至 `settingsMaterialColors()`，硬编码中文迁入 `strings.xml`。 |
