# CWC 持续实施清单

更新时间：2026-12-21

这份清单用于跨上下文继续工程实施，不代表最终验收完成。所有状态以三个工作区当前源码和测试结果为准。

## 当前开发基线

- Android：`E:\code\ChatWithChat`，`codex/mastra-continuity`
- Server：`E:\code\CWCFamily\ChatWithChatServer`，`codex/mastra-continuity`
- Web/Desktop：`E:\code\ChatWithChatDesktop`，`codex/desktop-web-foundation`
- 保留各工作区已有未提交修改；Server 不使用其他快照。

## 进行中

- [x] Android 本地记忆：已绑定生产 `MemoryRepositoryImpl`，写入/读取链路和定向测试通过；真实模型质量仍待设备验收。
- [x] Android AccountSync：`current=null` 删除物化和测试已完成。
- [x] Server 定时任务：occurrence 幂等、失败复用、重启中断恢复测试已完成。
- [x] Desktop Direct：工具审批 pending/approve/deny/cancel/expire 持久化和恢复已完成。
- [x] Web：上下文预算/压缩 UI 和 Cloud 模型管理入口已接入。
- [x] Desktop：上下文预算/压缩 UI 和 Cloud 模型管理入口已接入。

## 已核实但仍需验收

- Web/Desktop Direct 连续聊天的 revision 读取已修复，但需在最终回归中覆盖两轮及重启。
- Direct 上下文预算已有基础裁剪/拒绝逻辑，需确认所有消息类型和附件成本都受约束。
- Web/Desktop 工具、MCP、技能、附件、设备委派已有部分协议和 UI，真实执行链路及跨设备恢复仍需测试。
- Android 云端多模型、任务执行历史、同步协议已有代码和隔离数据库测试，真实账号/多设备证据仍缺。
- Electron 构建和 smoke 启动已验证；完整账号/用户流程仍未验收。

## 下一轮集成门槛

- 三个工作区 `git diff --check` 无新增错误。
- Android：定向单测、`compileDebugKotlin`，必要时仪器测试。
- Server：一次性隔离 PostgreSQL，`CWC_TEST_DB_DISPOSABLE=1`，禁止生产数据库。
- Web/Desktop：typecheck、Vitest、Vite/electron-vite build。
- 更新功能矩阵，删除已被新实现淘汰的误报，不把“接口存在”写成“完整支持”。

## 最终前仍不得声称完成

- 未验证的真实 Provider、真实账号、多设备同步、附件下载恢复、Electron 启动、通知和跨端恢复。
- 仅有 Schema、SDK、文档、Mock、静态检查或构建通过的能力。

## 2026-12-21 已完成一轮修复

- Android 本地记忆空适配器已替换为生产 MemoryRepositoryImpl 委托，定向单测和 Kotlin 编译通过。
- Android `ACCEPT_REMOTE/current=null` 删除语义已补齐，thread/message_version 仪器测试在 emulator 上 2 项通过。
- Server scheduled occurrence 幂等和重启状态已补齐，一次性 PostgreSQL 测试 4 项通过。
- Web 上下文控制、手动压缩和 Cloud 模型管理已接入页面，Web 15 项测试和 Vite build 通过。
- Desktop Cloud 上下文/模型入口已接入，Desktop 7 项测试和 electron-vite build 通过。
- Direct 工具审批 pending/approve/deny/cancel/expire 已接入并持久化，assistant-runtime 20 项测试通过。

## 当前下一步

- [ ] 对真实 Provider、真实账户、真实远端 MCP、真实附件跨设备恢复和真实 Android 设备继续做联调；没有凭据或远端环境的项目保留“未验证”。
- [ ] 做真实浏览器双标签 Web Locks、系统睡眠恢复和 Electron 完整用户流程验收。
- [ ] 继续补齐跨设备同步的附件映射、冲突 UI、工具/技能/任务结果恢复。
- [ ] 评估 Direct 外部依赖技能、设备委派和通知链路的实际产品入口与安全执行策略。
- [ ] 继续清理重复 Runtime 逻辑，保持矩阵、协议和测试结果同步更新。

## 2026-12-22 交接更新

- Direct Runtime 分支/编辑/重试/切换/恢复已加入，22 项测试通过。
- Web/Desktop 附件恢复半成品已修复：共享 API client/storage 真实接入 upload session、chunk resume 和 download cache；相关 Web/API/Desktop 45 项测试通过，Web/Desktop 构建通过。
- Server MCP 参数校验和 PostgreSQL/HTTP 契约测试通过。
- Android 全量 unit test、Debug APK、migration instrumentation 14 项和 AccountSync instrumentation 2 项已通过；其他完整设备场景仍未全覆盖。

下一步：

- [ ] 更新 Android migration instrumentation 的表集合断言，重新运行定向 migration 测试。
- [ ] 为 Web MCP catalog 增加专门 store 测试。
- [ ] 将 Direct 分支操作接入 Web/Desktop 当前消息操作入口。
- [ ] 继续验证技能实际注入、设备委派、附件跨设备恢复和真实 MCP 网络链路。

- Web/Desktop Direct 分支操作已接入产品消息操作入口，相关测试和构建通过。
- Android 数据库 migration instrumentation 已更新到 schema 35 兼容断言，14 项迁移测试通过。

- Direct 技能持久化和注入链路已接入，纯文本/JSON 技能可在本地恢复；有外部依赖的技能明确阻止执行。

## 2026-12-22 验证补充

- API client attachment recovery cache test added; API client tests 23 passed。
- Web store tests 17 passed；Desktop renderer tests 10 passed；Direct Runtime/domain tests 27 passed。
- Android migration instrumentation 14 项通过；全量 unit tests 2245 项通过；Debug APK：`E:\code\ChatWithChat\app\build\outputs\apk\debug\app-debug.apk`。
- Web build：`E:\code\ChatWithChatDesktop\apps\web\dist`；Desktop build：`E:\code\ChatWithChatDesktop\apps\desktop\out`。
- Electron runtime 已安装并通过 `--smoke`；完整账号流程、真实 Provider 和 Electron 端到端操作仍未验收。

## 2026-12-22 当前未闭环项

- Direct 本地定时任务：Web/Desktop Direct 已由共享 Runtime 持久化任务定义、恢复运行状态并提供创建/编辑/启停/立即运行/删除；应用关闭后的后台调度和系统休眠恢复仍未验收。
- 真实 Provider、真实账号、真实远端 MCP、跨设备附件下载恢复、Electron 窗口启动仍缺环境证据；不能用模拟 SSE、构建或协议测试替代。

## 2026-12-22 Direct 本地定时任务实施

- Direct Runtime now persists local scheduled tasks in runtime state, restores them, and checks due tasks while the app is running.
- Web Direct and Desktop Direct expose create/edit/enable/disable/run-now/delete controls.
- Supported schedules: `@every` seconds/minutes/hours/days and a one-shot ISO timestamp.
- Same occurrence uses a stable client turn ID. If an existing run is failed/uncertain, scheduler records failure and does not blindly send another model request. User can manually run again.
- Browser/Desktop shutdown background execution is not guaranteed; this is shown in the UI. Cloud/Android retain server/WorkManager scheduling.
- Latest validation: all 6 package/app TS typechecks pass; 87 targeted Vitest tests pass; Web and Desktop builds pass; Electron smoke pass.

The direct local scheduler core and both Web/Desktop entry points are now implemented. The supported recurrence forms are `@every` with seconds, minutes, hours or days, plus one-shot ISO timestamps. Runtime state persists task definitions and occurrence identity. Scheduler timers run only while the app runtime is alive; the UI states this. Typecheck and 87 targeted tests pass, both web/desktop builds pass, and the Electron smoke test passes after installing Electron 45.8.2.
- Direct task local scheduler implementation is now present in shared Runtime and persisted RuntimeState; Web/Desktop task CRUD controls are wired. Verified with task Runtime tests and Electron smoke.


## 2026-12-22 定时任务恢复安全修正

- Direct Runtime 不再把重启后遗留的 `running` occurrence 复位为 `idle` 自动重放；现改为 `failed`，保留 occurrence 时间并提示执行结果可能未知，避免重复请求 Provider。
- 新增中断恢复回归测试：重启后不会发出第二次 Provider 请求；assistant-runtime 定向测试 29 项通过。
- Web Runtime 已用 Web Locks 协调多标签任务执行，并在 Runtime 双实例测试中验证单次请求；仍需用真实浏览器双标签验收 Web Locks、睡眠恢复和真实 Provider 幂等边界。

## 2026-12-22 Web/Direct 定时任务集成回归

- `CwcDirectRuntime` 增加了调度协调器。Web 通过 Web Locks 申请跨标签锁；拿到锁后会重新读取持久化 Runtime 状态；任务 CRUD、消息发送/编辑/重试、分支操作、上下文更新和压缩都通过同一把锁；跨标签串行化，并在锁内重新读取持久状态。
- 增加双 Runtime 并发测试，验证并发创建不会丢任务、同一 occurrence 只发送一次、同一线程陈旧 revision 会冲突；进程中断的任务保持失败状态，不会自动重放。`packages/assistant-runtime` 29 项测试通过。
- Web store 17 项测试通过；CWC 的 `apps`、`packages` 共 11 个测试文件、89 项测试通过。6 个 TypeScript 项目类型检查通过；Web Vite 和 Desktop Electron-Vite 构建通过。
- 全仓 Vitest 还收集了无关的 `experiments/openui/android-component-reuse` 测试；其中 7 个套件因缺少 `@playwright/test` 和 `@openuidev/*` 依赖失败。这部分不计入 CWC 产品测试，也不是调度功能失败。
- 仍未验证：真实浏览器双标签 Web Locks、系统睡眠后恢复、真实 Provider 请求和跨设备定时任务同步。
## 2026-12-22 Web/Desktop Direct 语义压缩

- Direct Runtime 新增按活动分支压缩历史：使用所选本地 Provider 分块总结较早回合，默认保留最近两个 Run；生成的摘要作为持久化 checkpoint 注入后续请求，原始消息和分支不删除。
- 压缩期间拒绝正在运行的会话；OpenAI-compatible、Anthropic 和 Gemini 流式摘要都通过对应协议读取；Provider 请求失败或摘要为空时不写 checkpoint。编辑/切换到不含 checkpoint 覆盖 Run 的分支时，不注入该摘要。
- Web 上下文面板和 Desktop Direct 上下文对话框均可调预算并手动压缩；AUTO_COMPACT 策略会在历史超预算时自动生成摘要；RAW_PREFERRED 保持原文优先，超过预算时仍可能裁剪。用户也可手动提前压缩。
- Direct Runtime 35 项测试通过；覆盖摘要请求、近期回合保留、持久化恢复；apps/packages 共 95 项测试通过，六个 TypeScript 项目检查及 Web/Desktop 构建通过。
- 尚未用真实 Provider 验证多轮分块摘要质量、跨平台 checkpoint 同步和真实长对话效果。
## 2026-12-22 Web/Desktop Direct MCP 实链

- 新增 `CwcDirectMcpClient` 和 `CwcDirectMcpRepository`：Web/Desktop Direct 使用 Streamable HTTP MCP，完成 initialize、分页 `tools/list`、工具 Schema 校验、受控 `tools/call`、Token 隔离存储、endpoint/revision/catalog 失效保护。
- Direct Runtime 可按 server/revision/toolName 选择 MCP 工具，将其作为模型函数工具暴露；MCP 工具调用进入现有 approval broker，批准后执行并把结果写入 Run tool event，拒绝和过期沿用已有状态语义。
- Web Direct Provider 设置和 Desktop Direct sidebar 均提供 MCP Server 添加、刷新、启停、删除和工具选择入口；Web 使用页面内存 Token，Desktop 使用 Electron safeStorage。
- Direct MCP 客户端/仓库/Runtime 工具循环测试已加入；CWC `apps`、`packages` 测试共 12 个文件、100 项通过，6 个 TypeScript 项目检查通过，Web/Desktop 构建通过。
- 仍未验证：真实远端 MCP Server 网络、复杂 JSON Schema 参数、断线/重连、MCP 工具副作用的真实审批恢复和跨设备 MCP 配置同步。MCP 凭据不进入同步资源。
## 2026-12-22 隔离集成回归与 Android 单测

- Server 使用独立一次性 PostgreSQL、`CWC_TEST_DB_DISPOSABLE=1` 分别运行：账户集成 2 项通过；multi-run 1 项通过；sync PG 1 项通过；sync HTTP 1 项通过；scheduled tasks PG 2 项通过；MCP PostgreSQL/HTTP 1 项通过。
- 把多个会初始化 Better Auth、Store worker 和迁移的测试同时放进一个 disposable 实例会产生建表冲突、worker 锁冲突或迁移死锁；这属于测试隔离方式问题，组合运行不计为产品失败，也不计为全绿。后续按测试进程独立数据库运行。
- Android `./gradlew testDebugUnitTest` 重新执行通过；`AccountSyncEngineInstrumentedTest` 2 项 connected tests 通过；`ChatDatabaseV2MigrationInstrumentedTest` 14 项 connected tests 通过；`assembleDebug` 通过，APK 位于 `app/build/outputs/apk/debug/app-debug.apk`。
## 2026-12-22 Direct 多模型并行

- `CwcDirectRuntime.sendParallel` 支持多个本地 Provider 在同一用户回合建立独立 Run，共享 turn group 和一次 thread revision；模型结果作为并行兄弟 Run 保留，活动分支可同时显示全部结果。
- Web Direct Provider 列表和模型选择使用全部已启用本地 Provider；选择多个模型时走并行 Runtime，单模型仍走原有发送路径。编辑/重试继续针对单个 Run，避免把版本操作误变成并行请求。
- 新增并行 Runtime 回归测试，覆盖独立 modelConfigId、共享 turn group、单次 revision 和分支可见性。
- Direct Runtime 38 项测试通过；CWC `apps`、`packages` 测试统计随本批次更新为 101 项。真实多 Provider 网络、不同供应商流式错误、并行工具副作用隔离仍未验收。
## 2026-12-22 Direct 本地记忆基础链路

- Web/Desktop Direct Runtime 增加本地记忆仓库：记忆可手动保存、启用/禁用、删除，数据保存在 Direct 本地 Runtime state，不进入 Cloud sync，也不上传 Provider。
- 启用记忆会作为受控 system context 注入后续 Direct 请求；禁用记忆不会发送。Web Direct 设置面板已有 CRUD 入口，Desktop 复用 Direct sidebar 继续补入口。
- Direct Runtime 39 项测试通过，覆盖记忆持久化和启用过滤；自动提炼、来源追踪、跨设备同步和记忆质量仍未验收。
## 2026-12-22 Cloud archive、批量会话与 Direct 记忆继续实施

- Server 固定基线新增选择性 archive 导出、线程 archive/restore/delete；选择参数严格拒绝空 token、重复参数、未知参数和无效 UUID。账户 archive preview/import 不再错误返回 404。`archive.integration.test.ts` 一次性 PostgreSQL 4 项通过。
- Web/Desktop Cloud archive、会话搜索筛选、多选、批量归档/恢复/删除、Cloud 账户记忆控制已接入真实 SDK/Runtime；Direct 批量 mutation 改为 Runtime 内部锁和持久化，拒绝 active run，清理 branch/checkpoint/approval/candidate job/task 关联。
- Direct 记忆支持自动候选提炼、来源 Run/Thread、用户确认/拒绝/编辑/失败重试、重启恢复任务、providerId 恢复、attempts、去重来源、记忆预算和受控不可信注入；Web/Desktop 已提供候选操作和正式记忆恢复入口。
- Direct 正式 archive v1 已接入 Web/Desktop 导入导出，Provider key/MCP token 不进入交换文件；当前 archive 仍需真实跨设备恢复验收，附件和外部依赖不随凭据迁移。
- Android Cloud 已接入多选、批量归档/恢复/删除和严格 archive API/checksum；文件选择器导入导出仍在补齐。
- 验证：Android `testDebugUnitTest --rerun-tasks` 通过；Desktop/Web 当前类型检查、测试和构建通过；Server archive 集成按独立 disposable PostgreSQL 进程运行。真实 Provider、真实账号、多设备和 Electron 窗口仍未验收。

- Server account-mode `rename-thread.integration.test.ts` now also verifies authenticated archive GET, preview and import; disposable PostgreSQL test passed after the route was opened for account access.

- Direct Gemini 工具调用已接通：请求携带 `functionDeclarations/toolConfig`，解析 `functionCall`，调用现有本地工具/审批/MCP 分发，再以 `functionResponse` 回传；assistant-runtime 55 项测试通过，Web/Desktop 类型检查、测试和构建回归通过。

- Web Direct 记忆写操作已通过 Web Locks 与 Direct scheduler 使用同一跨标签互斥，覆盖保存、启停、删除、恢复及候选确认/拒绝/编辑/重试；Web 20 项测试继续通过。

- 2026-12-22 回归复跑：multi-run 1 项、sync PG 1 项、scheduled tasks PG 2 项、MCP PostgreSQL/HTTP 1 项、archive 4 项、account 2 项分别在独立 disposable PostgreSQL 进程通过；组合启动仍不作为全绿证据。

- Direct archive 导出已支持按选中 threadIds 裁剪 threads/messages/runs/events/tasks/candidate jobs；不会因为选择一个会话而导出整个本地 Runtime。

- Electron 当前构建目录已确认存在 `electron.exe`，运行 `electron out/main/index.js --smoke` 返回 `CWC_DESKTOP_SMOKE_PASS`；这只证明窗口/renderer 启动，不替代真实账号和完整用户流程验收。

- Direct Runtime 已解析 OpenAI reasoning delta、Anthropic thinking delta 和 Gemini thought parts，并写入独立 reasoning Run 事件；assistant-runtime 55 项测试通过。

- 最新回归：Desktop/Web workspace 6 项 typecheck 通过，packages/apps 测试 119 项通过（domain 2、api-client 26、storage 10、assistant-runtime 55、web 20、desktop 6）；Web/Desktop build 通过，Electron `--smoke` 返回 `CWC_DESKTOP_SMOKE_PASS`；Android `testDebugUnitTest --rerun-tasks`、`compileDebugKotlin`、`assembleDebug` 通过。

- Direct memory candidate recovery at startup now uses the same scheduler/Web Locks coordination as sends and memory mutations, avoiding duplicate recovery work across Web tabs. Runtime 55 tests remain green.

## 2026-12-22 后续工程修复

- Direct Memory Repository 增加按 `direct/memory` 的独占写入：优先使用浏览器 Web Locks，Memory/非浏览器环境使用进程内串行锁；保存、删除、恢复、候选状态变化和导入都在同一临界区执行。`assistant-runtime` 定向测试 56 项通过，storage/assistant-runtime 类型检查通过。
- Android 定时任务失败通知已接入：重启中断、没有可用模型和模型调用失败会写入失败状态并使用定时任务通知渠道提示用户；错误文本限制为 240 字符，补充定向测试。
- Server 修复 `attachScheduledTaskRun()` 未返回绑定结果的问题，并禁止终态 execution 重新绑定 Run；独立 disposable PostgreSQL scheduled task 测试 5 项通过，multi-run 集成测试 1 项通过。
- Web/Desktop 附件恢复记录按 origin/account scope 隔离；Web 上传与同步 metadata 使用 `fileId`、`textBytes` 和 `links`，多模型 Run 会记录全部链接。Web 测试 23 项、API client 27 项、Desktop 定向测试 6 项通过，workspace typecheck 通过。
- 仍未验证：真实浏览器双标签、真实账号跨设备附件下载恢复、系统睡眠后的任务恢复、真实 Provider/MCP/设备委派和 Android 设备通知展示。

- Android 本地定时任务已增加 `chat_scheduled_task_runs` 执行历史表、Room DAO、任务详情历史区域和错误/结果摘要；schema 36 已由 Room 生成，Kotlin/AndroidTest 编译通过，模拟器上的 `freshSchema36_opensAndReopensWithCurrentState` 定向迁移测试通过。
- Server scheduled execution history 已补 HTTP 404、错误/结果/run event 关联验证；独立 disposable PostgreSQL HTTP 集成 1 项通过。

- Server scheduled task failures now pass through the same redaction/truncation path as Run failures before being persisted to execution history.

- Desktop smoke 发现并修复了生产构建中 renderer 路径相对 `out/main` 计算错误的问题；改为相对 `import.meta.dirname` 加载 `../renderer/index.html` 后，`electron out/main/index.js --smoke` 输出 `CWC_DESKTOP_SMOKE_PASS`。

- Web/Desktop Cloud 定时任务面板已接入 `listScheduledTaskRuns`，显示最近执行状态、时间、Run ID、错误或结果摘要；Web typecheck/22 项测试/Vite build，Desktop typecheck/6 项测试/electron-vite build 和 smoke 均通过。

- Android after schema 36/task-history changes: `./gradlew.bat testDebugUnitTest --rerun-tasks --no-daemon` completed successfully; `compileDebugAndroidTestKotlin` and the targeted schema 36 emulator migration test also passed.

- Android `ScheduledReplyInstrumentedTest` now verifies the persisted scheduled-task history row/result; after fixing the missing `assertTrue` import, the emulator test passed.

- Sync materialization now maps canonical attachment resources and their `links` back onto restored Cloud Runs, preserving file metadata across account/device state recovery; storage typecheck and 10 tests pass. Binary download still occurs on demand through the existing attachment client/cache.

- Cloud scheduled tasks now persist selected `mcpTools` in PostgreSQL, expose them through POST/PATCH and the SDK, and pass them into the scheduled Run draft; Web/Desktop creation uses the currently selected tool set. Server scheduled PG/HTTP tests pass.

- Cloud MCP selection UI now emits the server/revision/catalog-index reference format expected by `parseToolSelection`; previous name-based references would have been rejected by Server. Web/Desktop typecheck and tests pass.

- Direct Skill dependency handling now permits `mcp` skills only when a Direct MCP adapter exists and the run selects at least one MCP tool; selected descriptors are still validated for current server revision before execution. `script` and `device` dependencies remain rejected until their adapters exist. assistant-runtime 56 tests pass.

- Direct runtime regression now includes a real MCP-dependent skill bound to a thread, selected MCP tool, approval, and successful MCP tool result in the tool loop.

- After scheduled-task `mcp_tools` schema changes, isolated Better Auth account integration still passes 2/2 tests on disposable PostgreSQL.

- Android real AVD evidence: fixed the disposable Windows QA harness to generate its TLS certificate through the installed Python `cryptography` package (Windows has no OpenSSL binary) and adjusted disposable Windows BYOK vault opening flags. With `adb reverse tcp:28787 tcp:28787`, owner registration and `tools` phase both passed on `ChatWithChat_API35_16K_X86_64`; the synthetic in-process provider exercised Android device-tool approval flow.

- Scheduled Run binding now checks for an existing execution binding before updating, avoiding a noisy PostgreSQL unique-constraint exception when a stale worker tries to reuse a Run; PG scheduled tests remain green.

- Android synthetic fixture composer phase now passes on `ChatWithChat_API35_16K_X86_64` after forcing a clean cloud selection (`restore=false`) before sign-in; it covered ordinary sends, reasoning, edit/branch, version restore, and manual answer/thought version edits.

- Android synthetic AVD peer phase also passed after owner setup: account device listing, model/thread recovery, Run SSE replay, final result/reasoning verification, and peer-device revocation were exercised on `ChatWithChat_API35_16K_X86_64`.

- Desktop Direct service wiring was corrected: renderer now creates one `createElectronDirectRuntime()` service and shares its `runtime`, ProviderRepository, and local tool registry. This removes duplicate scheduler/state instances. `@cwc/assistant-runtime` typecheck passed; 57 tests passed; Desktop typecheck passed.

- Desktop Direct scheduled execution history is now durable in the shared Direct Runtime state (`scheduledTaskRuns`), restored across restart, marked interrupted when a prior execution was running, and shown in Web/Desktop Direct task panels. Direct Runtime tests now cover successful and failed execution history.
- Cloud scheduled task skill bindings now have a real HTTP/storage/dispatch path: POST/PATCH captures the selected thread skill bindings (or validates explicit bindings), PostgreSQL persists them, scheduler passes them into Run creation, and the initial Run status event records them. Account skill integration and scheduled HTTP/PG tests pass on disposable PostgreSQL.
- Server provider/model failures are now recorded as `failed`; `interrupted` is reserved for lifetime cancellation/abort. Scheduled HTTP integration was updated and passed.
- Android production DI now binds `MemoryRepositoryImpl` directly instead of the retired compatibility wrapper. Android compile, scheduled runner unit test, and Android-test Kotlin compilation passed.
- Windows account-skill HTTPS integration now generates its disposable certificate through the installed Python cryptography helper; the full four-test account-skills suite passes with `CWC_TEST_DB_DISPOSABLE=1`.

- Server Cloud skill/scheduled-task 独立回归：真实 disposable PostgreSQL/HTTP 测试验证 scheduled task 的 `skillBindings` 持久化、Run 首个 status 事件、同一 `clientTurnId` 重放和 Provider 状态。修复 PostgreSQL JSONB 键顺序导致的 skill binding 幂等误冲突；普通 Provider 异常保持 `failed`，服务生命周期中止写入 `interrupted`。`account-skills` 4 项、scheduled PG 6 项、scheduled HTTP 2 项、主 HTTP/SSE 1 项均通过。

- Android scheduled-task notifications now have an in-app fallback: `ScheduledTaskAttentionStore` persists unread failed/interrupted task IDs even when notification permission or channel delivery is unavailable; the settings task screen shows the unread count and opens the relevant task. Targeted `ScheduledTaskAttentionStoreTest` + `ScheduledChatRunnerTest` passed, Android test Kotlin compilation passed.
- Web capability loading now uses per-capability `Promise.allSettled` handling. MCP, skill, device, memory, scheduled task, MCP catalog, and scheduled history failures are visible in the capability panel and do not silently replace data with empty state. Web 23 tests and typecheck passed; Desktop typecheck passed.
- Server skill binding comparison now ignores PostgreSQL JSON object key order and compares binding fields semantically; account skills 4 tests and scheduled HTTP 2 tests passed.

- Independent review follow-up: normal Cloud chat already resolves the persisted thread skill session in `Store.createRun()` when no explicit `skillBindings` are supplied; the account-skills HTTPS integration test exercises a bound thread and verifies the injected skill prompt. The review's claim that ordinary Cloud chat drops thread skills was therefore not reproduced.
- Direct recurring scheduled tasks now advance to the next occurrence after a provider failure instead of remaining permanently skipped in `failed`; the failed occurrence remains in execution history and one-shot/disabled tasks still remain failed for manual retry. 58 assistant-runtime tests pass.
- Android scheduled retry receiver now only clears the notification when a retry was actually queued; an invalid/deleted/still-running task keeps its unread attention state.

- Cloud skill dependency parity advanced: account skill bindings now accept MCP-only dependency variants, Cloud Web/Desktop skill selectors allow them only when an MCP tool is selected, Run creation rejects MCP-dependent skills without selected tools, and script/device dependencies remain explicitly rejected until their adapters exist. Account-skills and Web typecheck/tests pass; full MCP-dependent Cloud live execution still needs a dedicated disposable HTTP fixture.

- Android Debug APK rebuilt after the notification fallback, DI and scheduled-task changes: `app/build/outputs/apk/debug/app-debug.apk` (269,086,212 bytes, December 22, 2026).

- Latest Android AVD checks on `ChatWithChat_API35_16K_X86_64`: `ScheduledTasksScreenInstrumentedTest` passed; `ChatTaskCardInstrumentedTest` passed on isolated rerun after one initial keyboard-visibility timeout in the two-test run. APK installed successfully on `emulator-5554`.

- Android AVD `ChatGenerationServiceInstrumentedTest` (5 tests) passed after the notification/DI changes. An attempted class name `ScheduledChatRunnerInstrumentedTest` was invalid and is not evidence; the actual service test class was run successfully.

- Full Android `:app:testDebugUnitTest --no-daemon` rerun after all notification, DI, retry and scheduled-task changes passed (December 22, 2026).

- Desktop Cloud scheduled tasks now have a working edit path in the capability panel; updates persist prompt/schedule/timezone, current model/MCP/skill bindings, revision and sync operation. Web received the matching update action. Web typecheck + 23 tests + Vite build pass; Desktop typecheck + 6 tests + electron-vite build + Electron smoke pass.

- 2026-12-22 Android 同步删除补齐：`AccountSyncEngine` 处理远端 `scheduled_task` tombstone 时会删除本地任务、取消对应 WorkManager、清理 remote cache、binding/resource binding、相关 outbox/conflict 和 materialization issue；无关资源保留，cursor 继续推进。`compileDebugAndroidTestKotlin` 与 AVD `connectedDebugAndroidTest`（3 tests）通过。
- 2026-12-22 Android scheduled-task attention fallback 改为同步 `SharedPreferences.commit()`，并在持久化失败时记录警告；更新过程加锁，避免进程快速终止时丢失关键未读标记。`ScheduledTaskAttentionStoreTest` 定向单测通过。
- 2026-12-22 Server delivery image `cwc-server:delivery-20261222` 已构建；使用一次性 Docker PostgreSQL 和独立网络启动容器，`/health/ready` 返回 `ready`，容器已清理，未使用生产数据库。
- 2026-12-22 Server disposable PostgreSQL 复验：`account-skills.test.mjs` 4/4 通过，覆盖技能隔离、绑定恢复、撤销、跨设备恢复和 HTTPS turn；`main.integration.test.ts` 1/1 通过，覆盖 Cloud HTTP/SSE 幂等、断连恢复、取消、鉴权和重启。
- 2026-12-22 Desktop Direct 调度已迁到 Electron Main 进程：Renderer 使用 passive Runtime，Main 持有唯一 active scheduler；Direct 状态改用 `userData/direct-runtime-storage.json` 串行原子写入，旧 localStorage 数据在 Renderer 初始化时迁移。关闭窗口时隐藏窗口而不退出宿主，有启用任务时 Main 继续调度；退出应用仍停止执行。assistant-runtime 54 项、Desktop direct-actions 6 项通过，Desktop typecheck、electron-vite build、Windows unpacked package 和 packaged smoke (`CWC_DESKTOP_SMOKE_PASS`) 通过。未宣称真实窗口关闭后的长时间运行测试。
- 2026-12-22 Desktop 打包复验：Electron Main 依赖的 workspace runtime 已从 `electron-vite` 主进程外部依赖列表排除并打包进 `out/main/index.js`，修复 packaged app 运行时找不到 `packages/domain/src/*.js` 的问题。`electron-vite build`、Windows unpacked package 和 packaged `--smoke` 均通过，输出 `CWC_DESKTOP_SMOKE_PASS`。


## 2026-12-22 持续实施记录：共享聊天 UI 与 Direct continuation

- Web/Desktop 聊天页已经切换到 workspace 共享 `@cwc/chat-ui`，使用 assistant-ui 官方 `thread` / `thread-list` 预样式组件；登录页使用 shadcn/Base UI 组件和指定的 `app-icon-white.svg`。Web Direct、Web Cloud、Desktop Direct、Desktop Cloud 都有 CWC port 适配，设置入口保留为独立页面/对话框。
- Desktop Cloud 现在把完整 cloud thread 列表、创建、选择、归档、删除接入共享组件；Cloud 原有 Run 执行、附件、工具审批、分支和账户设置仍由 CloudRuntime 管理。
- Web Direct continuation 曾因一个统一 guard 拒绝 `sourceRunId`，并且 `baseRequest` 没带 continuation lineage。已只保留设备委派拒绝，把 `sourceRunId` 传入 Direct `send` / `sendParallel`，并扩展 Web Direct Runtime 集成测试。`pnpm --filter @cwc/web test` 23 项通过。
- 最近一轮 Web/Desktop workspace typecheck 通过；Web `pnpm test` 130 项通过（domain 2、storage 10、api-client 27、assistant-runtime 62、Web 23、Desktop 6），Web 和 Electron renderer build 通过。
- Android agent 对定向 JVM 场景及 AVD AccountSync/任务历史/回复仪器用例报告 10/10 通过；云端真实编辑/分支合成 HTTP 端到端因 `127.0.0.1:28787` 当前无隔离合成服务监听而未运行，不能计入通过。
- 第一阶段聊天/登录页截图已交付；页面视觉确认与后续管理页迁移仍需用户确认。此次持续实施没有迁移其他管理页面。
- 仍需补齐：assistant-ui `sourceId` 编辑语义跨 Direct/Cloud/Desktop 的回归；Cloud 聊天 header 操作收拢到 Settings；真实 Provider/账号/MCP/附件跨设备恢复/浏览器多标签锁/休眠后的运行验收；原始矩阵中的其余 Android/Web/Desktop 双向差异。Server disposable PostgreSQL MCP/skill 集成验证和桌面 sourceId/Settings 修复由并行任务继续处理。

- Independent Server disposable-PG rerun from `server/scripts/test-db.mjs`: new `account-mcp-scheduled.pg.http.test.mjs` 1/1, `account-skills.test.mjs` 4/4, `account-mcp.pg.http.test.mjs` 1/1, and `scheduled-tasks.http.integration.test.ts` 2/2 passed. Each process used a fresh loopback `cwc_test` database and the harness removed its temporary database after completion.


## 2026-12-22 Cloud 附件 HTTPS 端到端补证

- Server 新增 `CloudAttachments.http.integration.test.mjs` 并在 `127.0.0.1:51724` 提供真实 HTTPS API；测试 Provider 仅为 loopback HTTP 接收器（`:51723`），Server 和 PostgreSQL 使用一次性隔离测试实例。Run 请求正文验证文档与 PNG 附件；覆盖 chunk 冲突/不完整上传、预算拒绝、失败绑定清理、Run/事件/附件重启恢复、事件续读、幂等重放、分支继承和跨账号隔离。HTTP 集成 1/1，附件 helper 2/2。
- Android `AndroidCloudAccountRuntimeTest#actualAndroidTlsAndSecureDeviceSession` 在临时 API 35 x86_64 AVD + 隔离 HTTPS fixture 上的 `owner`、`peer`、`owner-cold`、`tools`、`composer` 五阶段通过。`real`、`documents`、`check-sync`、`restore-version` 没有运行，不能记作通过。临时 AVD、数据库、账号和服务均已清理，现有模拟器与 ADB 映射未动。
- Web/Desktop Logo 来源哈希与用户 `app-icon-white.svg` 相同；浏览器标签 favicon、Electron 窗口 ICO 和 Windows builder icon 均改为从该资产生成。Desktop 登录页及共享聊天页已保存实际浅/深色截图，Web 登录页截图已保存；Web 本地聊天切换（登录页→本地聊天→侧栏切回登录）已在 Edge 实际生产构建中运行并截图；Desktop 登录、聊天和明暗主题也在 Electron 实际运行中检查，最新工作树 bundle 已另外通过 electron-builder Windows unpacked package 运行截图。

- 共享 `CwcChatThread` 现在 memoize assistant-ui external-store adapter/runtime input，避免用户切换分支、切换线程或 sidebar 本地状态更新时重新投影导入完整消息。Web Direct 分支下拉和消息 fork 已接到 store/Runtime；共享消息编辑/重生成通过 `sourceId`→Run lineage 回调。Web/assistant-runtime 最新 workspace test 分别 23/69 项通过，workspace typecheck、Web production build、Desktop renderer/main build 通过。
- Web 登录、Web 亮/暗聊天与窄屏登录截图分别见 `artifacts/web-login.png`、`web-login-dark.png`、`web-chat.png`、`web-chat-dark.png`、`web-mobile-login.png`；Desktop 对应见 `desktop-login.png`、`desktop-login-dark.png`、`desktop-chat.png`、`desktop-chat-dark.png`。这些截图使用与用户附件 SHA256 相同的 logo asset。
- Electron 打包含用户 logo 的窗口 ICO，并在独立 `dist-icon-final-2/win-unpacked` 输出实际运行验证；旧 `dist/win-unpacked` 曾被 Electron/系统文件句柄锁定，故 QA 包采用旁路输出目录。

- Independent Web/Desktop review found that Desktop Cloud's `CwcChatPort.subscribe` was a no-op. It now registers listeners and publishes only memoized chat snapshot changes; the user-visible thread list and chat snapshots remain CWC-owned. Desktop typecheck, 6 direct-action tests, electron-vite build passed after this change. This closes the statically confirmed notification wiring gap; a live Cloud account stream/approval UI test remains unverified.
- Cloud 订阅修复后再次将当前工作树打包为 `apps/desktop/dist-icon-final-2/win-unpacked/ChatWithChat.exe`；unpacked package 启动截图覆盖登录、切换本地、明暗聊天和返回登录。旧标准 `dist/win-unpacked` 不做递归清理，用户已有工作区保持原样。

- Server `hosted-mcp/remote.integration.test.mjs` 独立 review 后 9/9 通过。测试运行生产 `remoteMcp` 与官方 MCP SDK/Streamable HTTP transport，临时 HTTPS MCP server 位于 loopback；验证 initialize/list pagination/call/session DELETE、Bearer 只在 header、重定向禁止、压缩响应拒绝、timeout/caller abort、DNS abort 和 loopback unsafe answer 拒绝。DNS/Agent 注入用于确保 fixture socket 仅连接 `127.0.0.1`，所以不是公网 DNS/TLS egress 验收。矩阵已更正此边界。

- Android MCP scheduled-task capability source is the existing app-level enabled-tool selection from `AccountConnections.selectedTools(api)` (the same source used for ordinary Android Cloud Runs); account-skill bindings are read from the selected thread session. Matrix wording now distinguishes those scopes. The Android picker has only client/selection unit tests so far, not Compose user-flow→HTTP Server fixture coverage.

- Android Cloud 任务能力列表失败已处理：创建显示加载/失败和重试，未成功加载时不能保存；编辑失败不丢已有 MCP/技能绑定且提示重试。新增 CloudScheduledTaskStatusTest。验证：`:app:compileDebugKotlin` 与 CloudChatClientTest、MainCloudSnapshotTest、CloudScheduledTaskStatusTest 定向单测通过。没有为新 Compose picker 做实际 Server fixture 用户流测试。

- The follow-up static review questioned whether create remained enabled after capabilities failed, based on a stale read. The current source explicitly sets `isPrimaryActionEnabled = cloudScheduledTaskCreateAllowed(prompt, selectedThreadId, createCapabilityState)`; the helper returns true only for nonblank prompt/thread + `LOADED`, with tests for LOADING/FAILED/LOADED. I rechecked the current lines; creation cannot submit empty bindings after failed capability fetch. Edit intentionally remains saveable after a failed capability read because its bound MCP/skill lists are retained and included in PATCH; failure is visible with retry.

- Desktop Direct 多模型已补齐：选中多个 Provider 时 `direct-actions.ts` 调用共享 `DirectRuntime.sendParallel`，为每个模型创建独立 Run，同时保留共同 turn group；编辑/重试继续按每个 Run 的 modelConfigId。Direct action tests 8/8、Desktop typecheck 通过。
- 最终版当前工作树验证：Web/Desktop workspace test 130+（本轮 desktop direct action 8/8）、workspace typecheck、Web Vite build、Desktop electron-vite build 全通过；当前 Desktop delivery unpacked package 位于 `E:\code\ChatWithChatDesktop\apps\desktop\dist-delivery-current\win-unpacked\ChatWithChat.exe`，实际运行覆盖登录、本地模式、聊天及明暗主题。Android `assembleDebug` 通过，APK 更新为 `E:\code\ChatWithChat\app\build\outputs\apk\debug\app-debug.apk`。
- Server `remote.integration.test.mjs` 本轮修复了生产调用合同：普通 `remoteMcp` 不再接受可覆盖 DNS/Agent/fetch 的第四参数；依赖注入仅通过显式 `remoteMcpForTest` 供隔离测试使用。MCP session cleanup 使用独立有界 signal 尝试 DELETE，不复用已取消的调用 signal；9/9 通过。

- MCP transport 安全修复已完成：生产 `remote.mjs` 只暴露固定依赖的 `remoteMcp(config, operation, signal)`；DNS/Agent/fetch 注入移到 test-only `remote.test-support.mjs`。`remote-core.mjs` 负责共享实现；session 清理用独立 750ms signal 尝试 DELETE，caller abort/timeout 不复用已取消 signal。新增 HTTP 明文拒绝与生产入口无依赖注入表面测试，`remote.integration.test.mjs` 9/9 通过。

- 重新使用 `server/scripts/test-db.mjs` 运行 Cloud attachments HTTPS 集成：`node scripts/test-db.mjs node --test CloudAttachments.http.integration.test.mjs`，1/1 通过（Server HTTPS、loopback Provider、一次性 embedded PostgreSQL，测试后清理）。这次不再把未设置 `CWC_TEST_DB_DISPOSABLE` 的 skip 当作结果。

- Android full JVM regression rerun after Cloud scheduled-task capability changes: `:app:testDebugUnitTest --no-daemon` passed (40 Gradle actions, 3m47s). This is unit-test evidence only; it does not replace the missing Compose→Server fixture user-flow test or real provider/account validation.

- Server same-account attachment transfer integration uses two actual Better Auth HTTPS sessions in a disposable PG database; A uploads and binds an attachment via Store Run creation, B pulls canonical sync metadata and downloads the linked binary and text, then sees revision conflict and delete tombstone/404. This proves separate authenticated sessions on one accountScope, not physical-device or production deployment behavior.
- Web/Desktop Direct capability gap has been made explicit instead of silently overclaiming device delegation: `DirectRuntimeCapabilities` reports local approval as supported/persisted/restorable and device delegation as missing because no Direct device claim/approval relay/result persistence protocol exists. Web blocks device inference with user-readable copy; Desktop Direct displays the same limitation. Full workspace checks/tests passed: assistant-runtime 70, Web 24, Desktop 8, API-client 28 plus domain/storage suites.

- Sync same-account attachment HTTP integration plus `sync.pg.test.ts` pass together (2/2). Sync `push` now handles a baseRevision-null upsert when `reconcileOwner()` already found the exact same canonical live value: it skips reapplying canonical attachment links, appends a real sync change row/head revision with the request opId and exact canonical value, and stores an idempotent receipt. This prevents the reconciled-resource stale-create conflict and preserves a real cursor/change-log record instead of acknowledging a phantom seq. Deleted/missing canonical attachment is still rejected by validation/head conflict; tombstone regression verifies subsequent download stays 404.

- Canonical replay regression is now explicitly verified for both `attachment` and `thread`: after canonical reconciliation creates the exact matching value, a client create with `baseRevision:null` is accepted as a new real sync change (own opId/seq/revision), not returned as a receipt pointing at another operation's log row. Replaying the same opId returns the same change; a tombstoned thread stale-create remains `revision_conflict`, while deleting the attachment prevents stale resurrection via `invalid_parent`. Disposable attachment HTTP + sync PG tests 2/2 pass together. Integration test cleanup is registered immediately after isolated DB allocation and uses nested finally for partial setup failures.

- Direct capability state classifies all four device delegation paths—request, approval, persistence and restore—as `missing`; local Direct approval remains supported/implemented. Updated the capability contract/tests, workspace typecheck and assistant-runtime 70/Desktop 8 targeted tests pass.

- After Direct capability status and sync changes, current Desktop `apps/desktop/out` was rebuilt and packaged to `apps/desktop/dist-delivery-current/win-unpacked`. The actual packaged executable was driven through Web-compatible Electron smoke interactions (login, local mode, light/dark chat, return to login); new `desktop-login*.png` and `desktop-chat*.png` artifacts now include the Direct device-delegation status. Web Vite build was rerun against the latest source.
- Final Server sync regression after canonical replay ack refinement: disposable account attachment HTTP + sync PG 2/2 pass; disposable account skills 4/4, attachment HTTPS 1/1, scheduler/MCP HTTP 1/1; MCP transport integration 9/9. Each database-backed command used `server/scripts/test-db.mjs` with fresh loopback embedded PostgreSQL and teardown.

- Rebuilt `cwc-server:delivery-20261222-final` after splitting production MCP entry/core: fixed Docker context to include `hosted-mcp/remote-core.mjs` in both `.dockerignore` allowlist and Dockerfile `COPY`. A container module-load smoke (`import('./hosted-mcp/remote.mjs')`) prints `CWC_REMOTE_MCP_MODULE_PASS`, confirming the deployed image will not start with a missing remote-core import. No production deployment was performed.

- Final regression after the latest sync and Direct capability changes: Server disposable attachment/sync PG tests 2/2, MCP transport 9/9, Web/Desktop workspace tests (Web 24, Desktop 8, assistant-runtime 70 plus domain/storage/api suites) and workspace typecheck passed; Android `:app:testDebugUnitTest --no-daemon` passed.

- Rebuilt the final current Desktop package after moving the Direct delegation status from the always-visible chat header into the Direct settings view. Package: `E:\code\ChatWithChatDesktop\apps\desktop\dist-delivery-current\win-unpacked\ChatWithChat.exe`; packaged login/local-chat/light-dark smoke and screenshots pass.

## 2026-12-22 Android QA continuation and icon correction

- 修复 Android 云端设备推理的长等待超时：`CloudChatClient.deviceFrame()` 使用独立 180 秒读取超时，普通账户请求仍保持原有 35 秒超时。此前设备本地模型在提示词处理超过 35 秒时会被客户端标记为 `Cloud stream interrupted`；修复后，隔离合成 HTTPS fixture + 本机 Qwen3-0.6B 设备模型完成 `documents`，日志确认九个文本附件、账户技能引用和最后一项 `CODE-9` 均到达模型。
- Android synthetic fixture 实测记录：同一隔离账号的 `owner`、`peer`、`composer`、`tools`、`real`、`documents`、`check-sync`、`restore-version` 均通过；`owner-cold` 在独立干净 run 中通过。`documents` 阶段使用 `adb forward` 暴露设备推理 socket，模型通过 `adb reverse` 连接本机合成模型；没有使用公网 Provider、生产数据库或现有用户数据。
- 修正 Android parity 测试的测试隔离问题：文档阶段使用与 owner 相同的 run-specific session vault，恢复时按持久化 run input 查找线程；文档阶段显式重新绑定当前设备模型，避免依赖另一个测试阶段的内存状态。
- Android 新增 `CloudScheduledTaskPickerInstrumentedTest` 已进入 androidTest APK 并通过编译。它可以创建合成技能、发送任务并验证服务端绑定；在当前 AVD 的 Compose 重挂载场景中，编辑器入口未在 20 秒内出现，不能把该 Compose→Server 编辑恢复用例标为通过。
- Android 资源已改为使用用户提供的 `C:\Users\NaBr\Desktop\app-icon-white.svg` 的等价 VectorDrawable：应用启动图标、首次账户页和主页 logo 不再引用旧的 `chatwithchat_*png` 图标。`:app:assembleDebug` 和 `:app:assembleDebugAndroidTest` 均成功。

- 更正：Android Compose 定时任务 picker 的临时实验测试未形成通过证据，已删除该临时测试文件，避免把已知失败的实验用例带入回归套件。当前仍缺少该 UI 点击到 Server fixture 的自动化验收，已有的生产功能代码和定向单测未受影响。
