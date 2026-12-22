# CWC 六维功能对齐矩阵

审查日期：2026-12-22

## 审查基线

- Android：`E:\code\ChatWithChat`，分支 `codex/mastra-continuity`，HEAD `91982a55`。
- 服务端主审版本：`E:\code\CWCFamily\ChatWithChatServer`，分支 `codex/mastra-continuity`，HEAD `6a5df41`。该工作区有未提交改动，矩阵以当前文件内容为准。
- Web/Desktop：`E:\code\ChatWithChatDesktop`，分支 `codex/desktop-web-foundation`，HEAD `3dfce7f`。
- `E:\code\ChatWithChatServer` 是较旧的 `review/server-bootstrap` 快照，`E:\code\ChatWithChat-Server` 是独立的私有预览快照。它们不能替代上面的主审版本。

状态含义：

- **完整支持**：源码、调用链和现有测试能够证明功能已闭环；仍需真实环境验证的部分会单独标注。
- **部分支持**：有可用链路，但场景、入口或状态恢复不完整。
- **仅有接口**：协议或底层方法存在，产品入口或调用链未闭合。
- **未接入**：当前代码没有对应的有效实现。
- **需要实际验证**：静态源码不足以证明真实服务、真实模型或跨设备行为。
- **平台限制**：只有浏览器安全、操作系统权限或设备硬件造成的差异才使用此状态。

## 功能矩阵

| 功能 | Android 直连 | Android 云端 | Desktop 直连 | Desktop 云端 | Web 直连 | Web 云端 | 差异原因 | 实施状态 | 验收结果 |
|---|---|---|---|---|---|---|---|---|---|
| 登录、会话恢复 | 不适用 | 完整支持（`CloudChatClient` + Better Auth Cookie） | 未接入 | 部分支持（Electron Cookie transport） | 未接入 | 部分支持（邮箱密码登录） | Desktop/Web 尚未完成本地账号与完整错误恢复 | P0 | Android 单测通过；Web/Desktop 未完成真实登录联调 |
| 本地独立使用 | 完整支持 | 需要账号 | 部分支持（Direct Runtime + Electron IPC） | 需要账号 | 部分支持（Browser Direct Runtime） | 需要账号 | Direct Provider 已接入；真实 Provider/CORS 和 Electron 启动仍待验收 | P0 | Android/Web/Desktop 构建与定向测试通过 |
| Provider 编辑 | 完整支持 | 云端模型引用 | 部分支持（Direct Provider 新增、编辑、删除） | 部分支持（Cloud 模型新增、删除、密钥轮换） | 部分支持（Direct Provider 配置入口） | 部分支持（Cloud 模型管理入口） | Direct 密钥存储策略不同；Cloud Provider 由 Server 持有 | 部分支持 | 表单、SDK 和 Runtime 已接线；真实 Provider 凭据轮换仍需联调 |
| 模型管理与角色 | 完整支持 | 部分支持（BYOK、回答角色） | 部分支持（本地 Provider/模型配置和多模型选择） | 部分支持（Cloud 模型 CRUD、回答模型角色） | 部分支持（本地 Provider/模型配置和多模型选择） | 部分支持（Cloud 模型 CRUD、回答模型角色） | Direct 配置保存在本机；Cloud 模型由账户服务管理 | P1 | Web Direct 多模型并行 Runtime 测试通过；真实账户和 Provider 未联调 |
| 基础聊天 | 完整支持 | 完整支持 | 部分支持 | 部分支持 | 部分支持 | 部分支持 | Direct/Cloud 共享领域状态，但平台端仍需真实 Provider 联调 | P1 | Android 全量单测、Web/Desktop typecheck/test/build 通过；真实模型未验证 |
| 流式文本 | 完整支持 | 完整支持（SSE + cursor） | 部分支持（Provider SSE） | 部分支持 | 部分支持（Provider SSE，受 CORS 影响） | 部分支持 | 真实 Provider、真实账号和浏览器 CORS 仍未联调 | P0 | SDK/Runtime SSE 测试和构建通过；真实服务未验证 |
| 思考块 | 完整支持 | 完整支持 | 部分支持（Direct SSE reasoning delta 已持久化） | 部分支持 | 部分支持（Direct SSE reasoning delta 已持久化） | 部分支持 | 不同 Provider 的 reasoning/thinking 字段格式仍需真实联调；UI 跨端恢复仍缺 | P1 | Runtime reasoning 回归通过；真实 Provider 和跨端恢复未验收 |
| 工具调用 | 完整支持 | 部分支持 | 部分支持（浏览器安全本地工具循环、审批和持久化事件） | 部分支持（Cloud 事件/审批） | 部分支持（浏览器安全本地工具循环、审批和持久化事件） | 部分支持（Cloud 事件/审批） | 文件系统和设备工具仍需受控适配器；MCP 已有 Streamable HTTP Direct 适配器；Gemini Direct functionCall/functionResponse 已接入；不同供应商的真实工具调用仍需联调 | P1 | Direct 本地/MCP 工具循环测试通过；真实 Provider 工具调用、MCP 网络和副作用恢复未验收 |
| MCP | 完整支持 | 部分支持（托管 MCP） | 部分支持（本地 Streamable HTTP MCP、目录刷新、工具选择、审批和执行） | 部分支持（Cloud capability panel 管理 Server、刷新、启停、删除和选择工具） | 部分支持（本地 Streamable HTTP MCP、目录刷新、工具选择、审批和执行） | 部分支持（Cloud 管理、选择和审批入口） | Direct 使用本地受控适配器；Cloud 通过 Server 托管执行 | P1 | disposable PG/HTTPS 集成经过 Server scheduler、account tool loop、MCP 选择/审批和 HTTP fixture call；生产入口固定 DNS/Agent/fetch 策略，官方 Streamable HTTP SDK 已在 loopback TLS 集成中 9/9 通过；公网 DNS/生产 CA/egress 与真实远端恢复未验收 |
| 技能 | 完整支持 | 部分支持（账户技能） | 部分支持（技能注入、MCP、受审批安全脚本 DSL；device 依赖未接入） | 部分支持（账户技能管理、会话绑定；Cloud 定时任务 MCP-only 绑定已由 Server 接受） | 部分支持（技能注入、MCP、受审批安全脚本 DSL；device 依赖未接入） | 部分支持（账户技能管理、会话绑定；Cloud 定时任务 MCP-only 绑定已由 Server 接受） | Cloud Run 从 thread skill session 解析；scheduled task 可持久化 binding 并传入 Run；Cloud script/device 依赖缺少执行 adapter | P1 | account-skills HTTP 测试及新的 disposable scheduled HTTP/PG fixture 通过；真实 Provider、生产 MCP remote transport、跨设备技能恢复和 script/device Cloud adapter 未验收 |
| 图片与附件 | 完整支持 | 部分支持（分块上传/同步引用） | 部分支持（Direct 图片/文本附件进入 Provider 请求） | 部分支持（Server 分块上传/下载、Run 绑定和 Provider context 装配） | 部分支持（Direct 图片/文本附件进入 Provider 请求） | 部分支持（Server 分块上传/下载、Run 绑定和 Provider context 装配） | Server owner-scoped chunk/file/link 持久化；同步回灌 metadata/Run links，二进制按需下载；MCP 凭据不随附件同步 | P1 | CloudAttachments HTTPS 1/1 验证 upload→Run→loopback Provider 请求、重启、回放和分支；account-session 双设备 sync/下载/tombstone 集成 1/1，sync PG tests 通过；canonical 相同 create replay 作为真实 change log revision ack；真实公网 Provider 未验收 |
| 消息编辑与重试 | 部分支持（保留原历史并创建分支） | 部分支持（Server 版本和分支语义） | 部分支持（编辑、重试、分支入口） | 部分支持（Cloud Run 编辑和重试） | 部分支持（编辑、重试、分支入口） | 部分支持（Cloud Run 编辑和重试） | Direct 与 Cloud 使用不同存储和执行接口，消息语义已按分支/版本对齐 | P0 | Runtime、store、renderer 定向测试通过；真实跨设备分支恢复仍未验收 |
| 消息分支与版本切换 | 部分支持 | 部分支持 | 部分支持（Direct 分支创建和切换） | 部分支持（Cloud 版本切换） | 部分支持（Direct 分支创建和切换） | 部分支持（Cloud 版本切换） | Android 与 TS 使用本地/云端各自的持久化模型 | P1 | Direct Runtime 分支恢复及 Web/Desktop 消息入口已测；Android/Cloud 跨设备恢复仍需完整回归 |
| 会话列表与搜索 | 完整支持 | 部分支持（标题过滤） | 部分支持（Direct/Cloud 列表、搜索和筛选） | 部分支持 | 部分支持（Direct/Cloud 列表、搜索和筛选） | 部分支持 | Android 与 Web/Desktop 已有真实列表入口；跨设备和真实账号验收仍缺 | P1 | Web/Desktop typecheck、测试和构建通过；Android Cloud 抽屉已接入，真实账号仍未验收 |
| 会话批量操作 | 完整支持 | 部分支持（Cloud 多选、归档、恢复、删除） | 部分支持（Runtime 内部归档、恢复、删除） | 部分支持 | 部分支持（Runtime 内部归档、恢复、删除） | 部分支持 | Android/Web/Desktop 已接入多选和真实 mutation；Android 文件导入导出与真实账号回归仍待完成 | P1 | Android 定向 11 项通过；Web 20 项、Desktop 定向 11 项、Runtime 53 项通过 |
| 上下文范围与压缩 | 部分支持（范围选择和本地压缩） | 部分支持（Cloud 手动压缩） | 部分支持（Direct 预算裁剪及自动/手动语义摘要 checkpoint） | 部分支持（Cloud 预算设置和 Server 压缩） | 部分支持（Direct 预算裁剪及自动/手动语义摘要 checkpoint） | 部分支持（Cloud 预算设置和 Server 压缩） | Direct 自动策略超预算时生成本地分支摘要 checkpoint，手动入口可提前压缩；原消息不删除，摘要后仍超预算时会裁剪历史 | P1 | Runtime 35 项测试覆盖压缩、保留最近回合和重启恢复；真实 Provider 摘要质量、长会话和跨设备仍未验收 |
| 长期记忆 | 部分支持（生产 MemoryRepository 已恢复） | 部分支持（Mastra/账户记忆） | 部分支持（本地 CRUD、候选提炼、确认/拒绝、启停、删除/恢复、受控注入） | 部分支持（账户记忆 API/UI） | 部分支持（本地 CRUD、候选提炼、确认/拒绝、启停、删除/恢复、受控注入） | 部分支持（账户记忆 API/UI） | Direct 候选和来源追踪已落地；跨标签并发、真实召回质量、跨设备同步和 Cloud 召回效果仍未验收 | P0 | Runtime 55 项、Web 20 项、Desktop 6 项通过；Android 生产链路通过定向测试；真实模型质量仍缺 |
| 定时任务 | 完整支持（Room + WorkManager + outbox） | 部分支持（CRUD、编辑、运行历史） | 部分支持（本地任务 CRUD/历史；进程内调度） | 部分支持（Cloud CRUD、编辑、MCP/技能绑定、执行历史） | 部分支持（本地任务 CRUD/历史；页面运行时调度） | 部分支持（Cloud CRUD、编辑、MCP/技能绑定、执行历史） | Android WorkManager、Server scheduler、Desktop Electron Main scheduler、Web 页面运行时调度；Web 关闭页面后停止，Desktop 显式退出应用后停止 | P1 | 定向客户端/Server task 测试通过；真实账号调度、renderer 关闭和系统睡眠仍未验收 |
| 导入导出 | 完整支持 | 部分支持（Cloud archive API 与 Android 文件选择器入口） | 部分支持（正式 Direct archive v1，校验和导入导出已接入） | 部分支持（Cloud archive） | 部分支持（正式 Direct archive v1，校验和导入导出已接入） | 部分支持（Cloud archive） | Cloud archive 是文本会话迁移；Direct archive 保留运行状态但不迁移凭据，附件/Provider/MCP 依赖需单独恢复 | P1 | Web/Desktop 构建与包测试通过；Android API/校验测试通过，文件选择器入口仍在实施 |
| 跨设备同步 | 本地 outbox/cursor/materializer 已接入，依赖云端账号 | 部分支持（Room outbox、pull/push、冲突 API、thread/message/task 物化） | 不适用 | 部分支持（浏览器持久 outbox/cursor、远端 thread/Run 回灌） | 不适用 | 部分支持（浏览器持久 outbox/cursor、远端 thread/Run 回灌） | 附件/MCP 凭据不能静默迁移；真实双设备在线验收未完成 | P1 | 服务端同步集成、Android Room 仪器测试、Web/Desktop 定向测试通过 |

## 2026-12-22 持续实施记录

- Server 固定工作副本新增选择性 archive 导出、线程归档/恢复/删除，并严格校验选择参数；账户 archive preview/import 已解除错误的 404 限制。一次性 PostgreSQL archive 集成测试 4 项通过。
- Web/Desktop 已接入 Cloud archive、Direct 正式 archive v1、会话多选、搜索筛选、批量 mutation、Direct 记忆候选人工确认和 Cloud 账户记忆控制。Direct 批量 mutation 统一经过 Runtime，拒绝活动回合并清理关联状态。
- Android Cloud 已接入多选、批量归档/恢复/删除和 archive checksum/API；文件导入导出入口仍在补齐。
- 当前所有测试均使用各自隔离的测试环境；Server 组合测试不能共用一个 disposable PostgreSQL 进程，必须按测试文件分别启动。

## 当前优先级

1. 继续补齐 Android/TS Runtime 的附件、工具、MCP 和任务结果同步。
2. 对同步冲突、附件引用、设备委派做真实账号跨设备验收。
3. 抽取统一的消息块和 Run 事件协议，避免 Android、服务端和 TS 各自缩减字段。
4. 为会话、设置、模型、工具、技能和任务建立同一套双 Runtime 回归场景。
5. 在固定服务端工作副本上完成真实登录、模型调用、SSE 恢复和附件验证。

矩阵必须随代码变化更新。只完成接口、静态页面、Mock 或编译不能把状态改为“完整支持”。

## 2026-12-21 后续实施记录

本轮已经落地以下代码，矩阵状态仍按真实验收证据区分：

- Android 本地记忆已重新绑定 `MemoryRepositoryImpl`，记忆开关写入 `SettingDataSource`，模型依赖维护通知器恢复为真实调度实现。默认值仍为关闭，WorkManager、向量索引和真实模型整理尚未完成真机验收。
- Android 直连上下文范围已经由 Room 保存，范围变化会清理旧 checkpoint/native compaction 状态；`ChatRepositoryImpl` 已读取 managed context，并接入真实压缩服务和 fallback。目标范围已影响请求链，但真实长对话压缩尚未在设备上验收。
- 服务端账号范围定时任务协议、SQL 表、revision、lease、恢复扫描、Run worker 和 execution history API 已接入；Android 云端任务页面已有 CRUD 与历史摘要，Web/Desktop 也有任务入口但尚无完整历史面板。
- Desktop/Web SDK 已接入消息版本、分支、附件、技能、审批、设备委派、账号记忆、上下文压缩和定时任务入口；同步层已持久化并回灌 thread/message_version；附件、MCP、技能和任务的成功操作已写入 operationLog，仍需真实跨设备重放验收。
- 服务端测试使用 Docker 隔离 PostgreSQL：`cwc-test-pg-20261221`，监听 `127.0.0.1:55432`，未连接生产数据库。


## 2026-12-21 并行实施更新

| 功能 | 新增实现 | 验证 | 当前状态 | 剩余验收 |
|---|---|---|---|---|
| 本地消息分支 | Room `activeBranchHeadId`、`linkedMessageId` 关系、分支路径重建、分支切换入口；编辑分支保留旧记录 | Android `:app:compileDebugKotlin` 和全量 `./gradlew test` 通过；独立审查发现 `ChatTurnCoordinator.persistTurn()` 重载时未带活动 head，已派发修复 | 部分支持 | 修复持久化后回灌完整历史；真实 Room 重启/切换验收 |
| 云端定时任务 | Android、Web、Desktop 已接入任务 CRUD；Android 创建/编辑会加载客户端当前启用的 MCP 工具及所选会话账户技能、恢复已有绑定并持久化选择；创建能力列表失败时显示重试并禁用创建，编辑失败保留既有绑定；Server 持久化 occurrence、独立 Run 和 execution history | Server disposable scheduled PG/HTTP、account-mcp-scheduled 和 `hosted-mcp/remote.integration.test.mjs` 9/9 通过；Android Client/技能筛选/创建状态定向单测及 compileDebugKotlin 通过 | 部分支持：Server scheduled occurrence/Run/retry 在独立 PG fixtures 验证；SDK 实际 MCP HTTPS transport 用受控 loopback TLS fixture 9/9 | 真实账号/Provider、公网 MCP DNS/证书 egress、进程 kill/restart、多设备结果恢复；Cloud script/device 技能依赖仍不支持；新 Android UI 尚未做 Compose/服务端联动测试 |
| 云端多模型 Run | 服务端 `modelConfigIds`、turn group、独立 worker/SSE/取消/失败/恢复/指定 Run 续聊 | 隔离 Docker PostgreSQL `multi-run.integration.test.ts`、`main.integration.test.ts` 通过 | 服务端完成；客户端接入中 | Android/Web 协议和消息 UI 需要完成端到端接线 |
| Web 云端能力 | 附件、MCP、技能、审批、设备委派、版本/分支、任务 UI 接入现有页面 | Web/SDK/Runtime 定向测试、typecheck/build、实页截图通过 | Cloud 部分支持 | 真实账号/Provider 和跨设备文件恢复仍需线上级联调；Direct 设备委派明确不支持，request、approval、persistence、restore relay 路径均缺失，无 claim/result 协议；Direct MCP 公网 CORS/远端仍未验收 |
| Desktop Direct Runtime | Electron 独立 IPC、OS 加密 SecretStore、Provider 直连 SSE 与状态持久化；多模型并行、分支、MCP、技能、记忆和任务接入共享 Runtime | Direct action 8 项、workspace 测试/typecheck/build、Windows unpacked package 实跑截图通过 | Runtime/host 与主要聊天交互已接线 | 真实 Provider 联调、窗口关闭后台长时任务；Direct 设备委派缺少协议，明确不支持 |
| 服务端通用同步 | `sync.sql` 持久化 outbox、opId、游标、墓碑、冲突与快照；`/v1/sync/pull`、`/v1/sync/push` 对账 canonical Store | disposable PG/HTTP + Better Auth 双设备 session 测试：两个 cookie 同一 accountScope，附件 metadata pull、binary/text 下载、revision conflict 和 delete tombstone 全链路 1/1 通过 | Android/Web/Desktop 已有 outbox 与客户端物化路径；附件 metadata 和二进制下载闭环有隔离双会话 HTTP 证据 | 不同物理设备/真实账号云部署仍需验收；MCP 凭据不跨设备物化；真实冲突 UI 需人工界面测试 |

Android 全量本地单元测试本轮执行结果：`./gradlew test` 成功。测试不覆盖真实模型、Room 设备进程重启、服务端真实账号和跨设备同步。


## 2026-12-21 集成复验与补充

| 范围 | 当前实际调用链 | 最新验证 | 尚未完成的验收 |
|---|---|---|---|
| Android 本地分支 | Room 保存 `activeBranchHeadId`；消息以 `linkedMessageId` 重建路径；`ChatTurnCoordinator` 回合写回及 `ScheduledChatRunner` 都按活动 head 恢复，历史 sibling 记录继续保留 | `:app:compileDebugKotlin` 和分支/协调器/重试测试通过 | Room 33 迁移需在已有旧库设备上升级验证；Activity 进程杀死/重启后的分支切换与发送需 instrumentation/device 证明 |
| Android 云端多模型 | `CloudChatDraft.modelConfigIds` 发送至服务端；服务端返回 `runs`/`turnGroupId`；Android 按每个 Run 独立恢复 SSE，允许指定成功结果继续生成 | CloudChatClient、MainCloudConversation 和消息分支相关定向测试通过；服务端 multi-run PostgreSQL 集成通过 | 真实账号、多个真实模型的并行推理/重启恢复仍未联调；需确认不同模型各自工具策略及结果切换 UI |
| Android 云端定时任务 | 原任务页含云端任务加载、选择会话/模型、新建、编辑、启停、立即运行、删除和执行摘要；创建/编辑可选客户端当前启用的 MCP 工具及所选会话兼容账户技能，恢复已保存绑定 | `:app:compileDebugKotlin`；CloudChatClientTest 9/9、MainCloudSnapshotTest 5/5、CloudScheduledTaskStatusTest 4/4；Server scheduled HTTP/PG fixture 通过 | 部分支持 | 真实账号通知、Run 结果和跨设备恢复；新 picker 尚无 Compose→Server fixture 用户流验证 |
| Web Direct | Web 可切换 Direct/Cloud；Provider 元数据和 Direct message/run 状态写入 BrowserLocalStore；Provider key 只放在页面内存，刷新后需重新输入；Direct fetch 禁带云端 cookie | Web TypeScript、store tests 和 Vite production build 通过；Direct 流测试通过 | 浏览器对各 Provider/MCP Server 的真实 CORS 头尚未验证；Direct 设备委派不支持，Runtime capability 清楚报告缺少 request/approval/persistence/restore relay 协议；附件和本地工具/MCP 有实际链路 |
| Desktop Direct | 独立 renderer 有 Direct/Cloud 选择、Provider CRUD、加密凭据、Provider SSE、运行历史本地保存；Direct 使用 Electron 私有 IPC；多选 Provider 会调用 `sendParallel`，独立 Run 保留各自模型 ID | Desktop TypeScript、Direct action Vitest 8/8、electron-vite build、最新 `dist-delivery-current` unpacked package smoke/截图通过；同步物化测试通过 | Desktop runtime/host 已实现，产品端到端未闭环 | Electron 最新打包实页截图通过（含 Direct 委派缺口说明）；无真实 Provider 联调；窗口关闭后台任务长时运行未实测；Direct device delegation request/approval/persistence/restore protocol is missing |
| 服务端同步 | `/v1/sync/pull`、`/v1/sync/push`、游标/操作回执/墓碑/快照及 canonical reconcile 已加载 | 一次性 Docker PostgreSQL 上主 HTTP、multi-run、sync PG/HTTP 集成均通过 | Android/Web/Desktop 已有客户端调用和持久化 outbox | 仍需真实账号跨设备联调；客户端附件和 MCP 凭据只记录不可物化问题，不宣称完整支持 |

本轮 Web/Direct 的本地验证是模拟 SSE，不证明浏览器可以连接任意 Provider。Electron build 不执行主进程初始化，当前又没有下载的 Electron runtime，因此不宣称 Desktop 端到端启动通过。

## 2026-12-21 持续实施更新（覆盖上方同名条目的当前状态）

| 项目 | 当前实现 | 验证 | 仍未完成 |
|---|---|---|---|
| Android 本地记忆 | `RetiredLocalMemoryRepository` 已改为委托 `MemoryRepositoryImpl`；DI 通过 Room/File/Memory 服务，完成回合会写入 checkpoint 和 pending memory batch，长期 Markdown 和本地上下文可读取 | `RetiredLocalMemoryRepositoryTest` 定向单测通过；`compileDebugKotlin` 通过 | 真实模型驱动的记忆蒸馏、跨进程恢复和召回质量仍需设备/真实配置验证 |
| Android 同步冲突 | `ACCEPT_REMOTE + current=null` 会删除指定资源的实体、remote 缓存、绑定、materialization issue 和同资源 outbox；支持 thread、message_version、scheduled_task 等资源 | `AccountSyncEngineInstrumentedTest` 已加入 thread/message_version 删除与非冲突资源保留；定向 `connectedDebugAndroidTest` 2 项通过 | scheduled_task/attachment/tool 的设备级删除还需补更多场景 |
| Server 定时任务生命周期 | occurrence 持久化；同一 `scheduled_<taskId>_<occurrence>` 在 thread revision 变化后复用原 Run；失败重试复用 execution；普通 clientTurnId 仍严格 revision 冲突；重启中断无 Run 的 queued execution | disposable PostgreSQL scheduled PG/HTTP tests；account-mcp-scheduled fixture 另验证 main scheduler 创建 Run、MCP 工具失败记录和显式重试创建新 Run 后恢复成功 | 真实部署进程 kill/重启和通知链路仍需环境验收；fixture 使用合成 Provider 与注入式 HTTP transport，不覆盖生产 remoteMcp SDK/egress |
| Desktop/Web Direct 审批 | pending 审批进入 waiting，持久化待审批调用；支持 approve、deny、cancel、expire；批准后恢复工具循环 | assistant-runtime 20 项测试通过；Web 15 项、Desktop 7 项通过 | 浏览器/桌面真实 Provider 和系统工具适配器仍需验收 |
| Web 上下文和模型 | Web 接入 Direct/Cloud 策略和预算；Direct 使用本地 Provider 生成持久化摘要，Cloud 调 Server `compactThread`；模型 CRUD/轮换/默认回答模型走实际 store/API | Web store 与 Runtime 定向测试、typecheck 和 Vite build 通过 | 真实模型摘要质量和账号服务联调 |
| Desktop 上下文和模型 | Desktop Direct/Cloud 均提供策略/预算和压缩入口；Direct 摘要保存在本地 Runtime，Cloud 调 Server 压缩；Cloud 模型 CRUD/轮换/默认回答模型已接入 | Runtime 和 renderer 定向测试、typecheck、Web/Desktop 构建通过 | 真实 Provider 摘要质量、真实账号和窗口内完整流程仍需验收 |
| Web/Desktop Direct 连续聊天 | 发送时读取 Runtime thread revision，不再用消息数量伪造 expectedRevision | Desktop 连续两轮测试通过，Direct Runtime 测试通过 | 进程重启后连续聊天需额外端到端证据 |
| Web/Desktop Direct 定时任务 | 共享 Runtime 持久化任务定义，提供创建、编辑、启停、立即运行、删除；同一 occurrence 使用稳定 clientTurnId | Runtime 定向测试 29 项通过；重启恢复任务、中断运行保护和多 Runtime 协调测试通过 | Web Locks 多标签页机制尚未做真实浏览器双标签验收；系统休眠后到期策略及跨设备任务同步未验收；中断时结果不确定会停止自动重放并标记失败，需用户手动处理 |

本更新不改变历史复验记录。未经过真实 Provider、真实账号、跨设备、Electron 窗口或通知链路验证的功能，仍不标记为“完整通过”。

## 2026-12-22 持续实施更新

| 项目 | 当前实际状态 | 最新证据 | 仍未完成 |
|---|---|---|---|
| Direct Runtime 消息分支 | 已实现 active branch、编辑分支、retry sibling、分支切换和持久化恢复；发送请求按当前分支可见历史生成，不删除原后续历史 | Web/Desktop Direct 消息操作入口已接入；domain/assistant-runtime typecheck，相关 Runtime、store 和 renderer 测试通过 | 真实重启窗口和跨平台分支同步仍需验收 |
| Web/Desktop 附件恢复 | 上传 session、chunk offset、失败记录、续传和下载缓存校验已进入共享 API/storage；Web/desktop 页面使用恢复路径，上传失败不再静默 discard | Web/API/Desktop 相关 45 项 Vitest 通过；Web Vite build 和 Desktop electron-vite build 通过 | 真实跨设备附件下载、浏览器 IndexedDB 清理策略和 Electron 真实窗口未验收 |
| Web MCP 目录 | Web store 会拉取每个 MCP server 的工具目录，按 `serverId:revision:catalogIndex` 保留选择，删除 server 时清理选择 | Web 23 项 store 测试、typecheck/build 通过 | 尚缺专门的 MCP catalog 断言和真实远端 MCP Server 联调 |
| Server MCP | 参数在远端调用前统一校验；catalog、owner 隔离、审批、错误恢复和重启内存审批清理已有契约测试 | 一次性 PostgreSQL/HTTP MCP 测试 1 项通过；工具协议局部测试 34 通过、2 跳过 | 真实 MCP Server 网络、长连接断线和跨端审批 SSE 未验收 |
| Direct MCP adapter | Web/Desktop 本地保存 Server 元数据和 Token，Streamable HTTP 分页 catalog，按 server revision 选择工具；执行默认进入 Direct approval broker 并持久化 tool event | Direct MCP client/repository/Runtime 工具循环测试通过；Web/Desktop typecheck/build 通过 | 真实远端网络、复杂 schema、断线重连和跨端同步未验收 |
| Android 全量回归 | `testDebugUnitTest` 通过 2245 项；Debug APK assemble 通过 | `./gradlew test`、`:app:assembleDebug` 通过 | connected instrumentation 全量仍有旧迁移表集合断言和主动 kill 进程测试阻塞；本轮新增 AccountSyncEngine 2 项通过 |

### 当前明确的测试环境阻塞

- Windows disposable 环境没有 symlink 权限，owner recovery symlink 用例明确跳过；其余 4 项通过。
- Android `ChatDatabaseV2MigrationInstrumentedTest` 仍按旧表集合断言，实际 schema 已包含 account sync 和 scheduled task 表；这是测试断言需要更新，不是数据库功能结论。
- `ChatHistoryProcessDeathInstrumentedTest` 的 phase1 会主动杀死 instrumentation 进程，不能把该测试的 Gradle crash 作为业务失败，也不能把 phase2 记为通过。

## 2026-12-22 Direct 分支入口与迁移测试更新

- Web Direct 现有消息操作区已接入重试、编辑、从此处分支和分支切换；Web store 17 项测试、typecheck、Vite build 通过。
- Desktop Direct 现有消息区已接入编辑并重试、重试、从此处分支和分支切换；Desktop renderer 10 项测试、typecheck、electron-vite build 通过。
- Android migration instrumentation 的旧 `SCHEMA_27_TABLES` 精确断言已改为保留核心表集合校验，并补充当前 schema 35 的表集合；migration 类 14 项 connected tests 通过。

## 2026-12-22 Direct 技能更新

- Direct Runtime 已支持本地技能包/纯文本技能保存、会话绑定、启停、更新和状态恢复。
- 启用技能会进入 OpenAI-compatible、Anthropic、Gemini 的 system/messages 请求，技能文本计入上下文预算。
- `mcp`、`script`、`device` 依赖在 Direct 中明确报 unsupported，不会伪装成可执行。
- domain/assistant-runtime typecheck 通过，27 项测试通过。

## 2026-12-22 Direct 技能 UI 更新

- Web Direct Provider 配置面板已加入本地技能保存、技能列表和当前会话启用/禁用入口，实际调用 `CwcDirectRuntime` 的技能 API。
- Web typecheck、17 项 store 测试和 Vite build 通过。
- Desktop Direct 技能已有 sidebar 设置入口；外部依赖技能仍只做依赖检查，不执行脚本、设备或外部 MCP 副作用。

- Desktop Direct Provider sidebar now includes local skill save, list and current-thread enable/disable controls; it calls the Runtime skill persistence/binding API. Desktop typecheck, 10 renderer tests and electron-vite build pass.

## 2026-12-22 Direct 本地定时任务

- Direct Runtime 支持持久化本地任务定义、编辑、启停、立即执行、删除和运行结果状态。
- 支持 `@every <number><s|m|h|d>` 与 ISO 时间的一次性计划。
- Runtime 启动恢复任务，应用运行期间每秒检查到期任务；同一 occurrence 使用稳定 clientTurnId，进程中断后不会重复创建模型 Run。若已有 Run 状态不确定或失败，任务会显示失败并等待用户手动运行，不会盲目重发模型请求。
- Web Direct Provider 设置面板和 Desktop Direct 侧栏已加入本地任务创建、编辑、启停、立即运行、删除入口。
- 明确说明任务只在应用运行期间检查；浏览器/桌面应用关闭后不保证后台执行。Cloud/Android 调度继续由服务端/WorkManager 提供后台保障。
- Runtime/domain/storage/Web/Desktop typecheck 通过；11 个 Vitest 文件 87 项通过；Web Vite、Desktop electron-vite build 通过；Electron smoke 输出 `CWC_DESKTOP_SMOKE_PASS`。

- Direct Web/Desktop 定时任务已由共享 Runtime 实际执行：任务创建/编辑/启停/立即运行/删除、运行期间 timer、state store 恢复、同 occurrence 稳定 clientTurnId 均已接入。Web Provider 面板和 Desktop sidebar 均有入口。支持 `@every` 秒/分钟/小时/天和 ISO 单次时间。UI 明确提示应用关闭后不保证后台运行。恢复时若持久化状态仍为 `running`，标记为失败并禁止自动重放，避免无法判断 Provider 是否已收到请求时重复发送。
- Runtime/domain/storage/Web/Desktop typecheck 全通过；Direct/API/storage/Web/Desktop 定向测试合计 87 项通过；Vite、electron-vite 构建通过；Electron 45.8.2 smoke 输出 `CWC_DESKTOP_SMOKE_PASS`。


## 2026-12-22 后续修复记录

- **Direct 记忆并发写入**：已补齐 Web Locks/进程内 fallback 的独占写入，覆盖记忆和候选的所有 mutation；定向测试 56 项通过。
- **Android 定时任务通知**：失败、重启中断和无可用模型状态会触发通知；已补错误截断和空错误测试。
- **Server 定时任务绑定**：绑定函数现在真实返回是否成功，终态 execution 不能重新绑定其他 Run；PG 定向测试 5 项通过。
- **Web 附件同步 metadata**：恢复记录按账户隔离；canonical record 使用 `fileId`、实际 UTF-8 `textBytes` 和多 Run `links`，不再写入未被协议允许的 `id/state`。Web 23 项、API client 27 项、Desktop 6 项测试通过。

- **Android 本地任务执行历史**：已新增 Room `chat_scheduled_task_runs`、任务详情历史列表、失败错误和结果摘要；schema 36 生成，Kotlin 编译通过。测试运行受本机 `classes.jar` 文件锁影响，尚未宣称单测通过。
- **Server 任务执行历史 HTTP**：已返回 execution 错误、结果、Run 状态与事件游标，并对不存在任务返回 404；独立 disposable PostgreSQL HTTP 集成 1 项通过。

- **Desktop 启动路径**：修复构建产物从 `out/main` 启动时错误拼接 `out/main/out/renderer` 的问题；Electron smoke 已重新通过 `CWC_DESKTOP_SMOKE_PASS`。

- **Android 云端任务执行历史摘要**：任务详情保留状态、计划/开始/结束时间、Run ID 及错误或结果摘要；失败信息优先显示。`CloudScheduledTaskStatusTest` 通过。
- **Desktop Cloud 同步刷新**：同步成功后通过单调 revision 通知当前 Cloud Runtime 重新加载会话、MCP、技能、任务和设备，避免同步完成后页面继续显示旧状态；定向 sync-view 测试 2 项通过。

- Sync materialization now maps canonical attachment resources and their `links` back onto restored Cloud Runs, preserving file metadata across account/device state recovery; storage typecheck and 10 tests pass. Binary download still occurs on demand through the existing attachment client/cache.

- Cloud scheduled tasks now persist selected `mcpTools` in PostgreSQL, expose them through POST/PATCH and the SDK, and pass them into the scheduled Run draft; Web/Desktop creation uses the currently selected tool set. Server scheduled PG/HTTP tests pass.

- Direct Skill dependency handling now permits `mcp` skills only when a Direct MCP adapter exists and the run selects at least one MCP tool; selected descriptors are still validated for current server revision before execution. `script` and `device` dependencies remain rejected until their adapters exist. assistant-runtime 56 tests pass.

- Android real AVD evidence: fixed the disposable Windows QA harness to generate its TLS certificate through the installed Python `cryptography` package (Windows has no OpenSSL binary) and adjusted disposable Windows BYOK vault opening flags. With `adb reverse tcp:28787 tcp:28787`, owner registration and `tools` phase both passed on `ChatWithChat_API35_16K_X86_64`; the synthetic in-process provider exercised Android device-tool approval flow.

- **真实 Android 设备证据**：在 `ChatWithChat_API35_16K_X86_64` AVD 上，通过 disposable account fixture、TLS pin、`adb reverse` 完成 owner 注册和 tools 阶段；合成 Provider 实际触发 Android 设备工具审批链。该证据覆盖 synthetic fixture，不代表真实外部 Provider 或真实设备硬件服务。

- Android synthetic fixture composer phase now passes on `ChatWithChat_API35_16K_X86_64` after forcing a clean cloud selection (`restore=false`) before sign-in; it covered ordinary sends, reasoning, edit/branch, version restore, and manual answer/thought version edits.

- Android synthetic AVD peer phase also passed after owner setup: account device listing, model/thread recovery, Run SSE replay, final result/reasoning verification, and peer-device revocation were exercised on `ChatWithChat_API35_16K_X86_64`.

- Desktop Direct Runtime service wiring已收敛为单实例：Provider、调度器、工具注册表和 Runtime 共享同一 service，避免双实例持久化/调度状态分裂；`assistant-runtime` 57 项测试和 Desktop typecheck 通过。

- Cloud scheduled task skill binding is now wired through user-selected thread skills, PostgreSQL persistence, scheduler Run creation, and initial Run event recording; account-skills (4), scheduled PG (4), and scheduled HTTP (1) disposable tests pass.
- Direct scheduled task history is persisted per occurrence and exposed in Web/Desktop Direct task panels; restart and failure states are represented independently from the task's latest status.
- Server provider failures now use `failed`, while lifecycle aborts remain `interrupted`; scheduled HTTP integration verifies the distinction.
- Android local-memory production DI now points directly to `MemoryRepositoryImpl`; the old class remains only as a compatibility wrapper.

- **Cloud 技能定时任务独立验证**：真实 disposable PostgreSQL/HTTP 集成覆盖任务的 `skillBindings` 保存、调度创建 Run、首个 status 事件和相同 `clientTurnId` 重放。修复 JSONB 对象键顺序造成的 skill binding 幂等误冲突。
- **Cloud Run 状态语义**：普通 Provider 异常测试结果为 `failed`；服务生命周期中止测试结果为 `interrupted`。`account-skills` 4 项、scheduled PG 6 项、scheduled HTTP 2 项、主 HTTP/SSE 1 项通过。未据此扩大到真实外部 Provider 验收。

- Android scheduled-task failure visibility now has a durable in-app fallback when system notifications are disabled; unread task attention survives process restart and is cleared on task review.
- Web/Desktop Cloud capability loading reports per-capability errors and preserves already loaded data instead of presenting server failures as empty capability lists.

- Direct recurring task failures advance to the next scheduled occurrence while preserving the failed execution record; uncertain in-progress executions after restart remain non-replayed and require explicit manual retry.

- Cloud skill dependencies: MCP-only variants can be bound and require selected MCP tools at Run/task creation; script/device dependencies remain unsupported with explicit validation because their Cloud execution adapters are not yet present.

- **矩阵纠正（当前状态）**：Cloud 普通 Run 会从持久化 thread skill session 自动解析绑定；Cloud scheduled task 现在也持久化并派发 `skillBindings`。Cloud/定时任务允许 MCP-only 依赖并要求选中 MCP 工具，script/device 仍拒绝。Direct `mcp` 和受控 `script` 工具已接入；Direct/device 仍未接入。前面较早的历史段落保留当时快照，不作为当前状态。

## 2026-12-22 同步删除与交付构建更新

- Android `AccountSyncEngine` 已覆盖远端 `scheduled_task` tombstone 的真实本地清理链路：本地任务、WorkManager、远端缓存、普通/资源绑定、相关 outbox/conflict 和 materialization issue 一起清理；无关资源保持不变。AVD `connectedDebugAndroidTest` 3 项通过。
- Android 失败任务的应用内未读 fallback 已从异步 `apply()` 改为同步 `commit()`，并串行化更新。这样在失败回调后进程迅速终止时，恢复标记不会仅停留在内存中；磁盘写失败会记录警告。
- Server 固定基线已构建为 `cwc-server:delivery-20261222`，一次性 PostgreSQL 容器启动 smoke 通过 `/health/ready`，测试容器和网络已删除。


## 2026-12-22 Desktop 主进程调度更新

Desktop Direct 定时任务不再由 Renderer 创建调度器。Electron Main 进程创建唯一的 active Runtime，Renderer 使用 passive Runtime 处理界面和交互；两者通过 Main 持久化文件和状态变更通知共享数据。启用任务时关闭窗口会隐藏窗口，主进程继续调度；用户显式退出应用时停止调度，这是桌面应用的运行条件，不再把“窗口关闭”误报为任务停止。

验证：assistant-runtime 54 项、Desktop direct-actions 6 项、两个 typecheck、electron-vite build、Windows unpacked package 和 packaged smoke 通过。真实窗口关闭后等待任务到期的长时端到端测试仍未做。


- Desktop 主进程调度依赖已纳入 Electron 主包，不再依赖安装环境中的 workspace TypeScript 源文件。Windows unpacked package 当前可直接启动，`--smoke` 输出 `CWC_DESKTOP_SMOKE_PASS`。


## 2026-12-22 UI/Run 语义增量状态

- 四个非 Android 模式（Web/Desktop × Direct/Cloud）的聊天页面共用 `E:\code\ChatWithChatDesktop\packages\chat-ui\src\CwcChatThread.tsx`；assistant-ui 的消息、分支 picker、Composer、空状态和 thread-list 来自官方 base-nova registry thread/thread-list 组件。平台只提供 CWC Runtime port、附件/窗口、会话列表操作和独立设置回调。
- Cloud 聊天首页管理入口正在从 header 移至 settings view；管理面板已有实现暂时保留。模型选择、发送/停止、消息编辑/重试、附件、MCP 审批、版本和分支通过共享消息 UI/port 或其业务设置视图执行。
- Web Direct continuation 的 `sourceRunId` 已进入 Runtime request，且不会再被通用 guard 误判成“不支持”。Web test 验证 send continuation 会写入 sourceRun lineage。Cloud 与 Desktop 的 assistant-ui `AppendMessage.sourceId` 编辑/重新生成映射仍待独立审查和回归。
- Web UI 截图只证明本地真实运行的空会话/Composer/侧栏视觉，不证明 Cloud/Direct 真实模型链路；登录页截图也只证明视觉呈现，不代替 Better Auth 联调。截图路径见 `E:\code\ChatWithChatDesktop\artifacts\login-page.png` 和 `chat-page.png`。

## 2026-12-22 Server Cloud attachments、skills、scheduled task 复核

| 范围 | 源码调用链 | 本轮测试证据 | 尚未验收 |
|---|---|---|---|
| Cloud attachments | `main.ts` 暴露 owner-authenticated 分块上传/下载/丢弃；`Store` 将文件 chunk 与 Run link 持久化，Run `turn_detail` 读取内容并组装 Provider 输入 | `CloudAttachments.test.ts` 与 `CloudAttachments.http.integration.test.mjs` 覆盖 owner isolation、冲突 chunk、Run link、Provider 请求正文、重启恢复、事件续读、幂等重放、分支继承及附件隔离；Android 有 payload/transfer 定向测试 | HTTPS 集成使用 loopback 合成 Provider；真实第三方 Provider 与 Android `documents`、`restore-version` 场景尚未验收 |
| Cloud skills | Server `/v1/skills` HTTP 路由持久化 package/session binding；`createRun` 解析 binding、MCP dependency 和文本提示；生产 MCP `remoteMcp` 使用官方 SDK Streamable HTTP transport、无重定向和 DNS pin transport | `account-skills.test.mjs` 4 项含 HTTPS 路由/普通 Run；scheduler fixture 经过 `createRun`、account tool loop、MCP approval 和调用；`hosted-mcp/remote.integration.test.mjs` 的本机 TLS listener 真实走官方 SDK，验证 initialize/list pagination/callTool/session DELETE、redirect/encoding 拒绝、plain HTTP 拒绝及 timeout/abort，9/9 | MCP 专用网络测试以注入 DNS/Agent 做 loopback-only TLS fixture；公网 DNS、生产证书链和真实第三方 MCP 端点未验收；Run fixture 用合成 Provider，真实 Provider/跨设备恢复未验收 |
| Cloud scheduled tasks | Server API 存 task `mcpTools`/`skillBindings`；worker `dispatchScheduledTask` 把它们写进 Run draft；首个 Run event 保存选项；终态 execution 链到 Run | 新增 `account-mcp-scheduled.pg.http.test.mjs` 1 项：disposable PG + `listen()` scheduler，失败 MCP call/Run 持久化后重试创建新 Run，fixture 恢复后成功；`hosted-mcp/remote.integration.test.mjs` 9/9 覆盖实际 MCP SDK + HTTPS transport adapter；Android UI bindings 已实现 | Android 创建/编辑支持技能/MCP 选择和恢复；真实公网 DNS/证书 egress、真实第三方 MCP、Provider、进程 kill/restart 和跨设备恢复未验收 |

account MCP scheduler fixture 注入 `openHostedMcp` 的 remote transport，并通过 loopback HTTP JSON fixture 返回目录/调用结果；单独的 `hosted-mcp/remote.integration.test.mjs` 则走生产官方 MCP SDK 和 HTTPS Streamable HTTP transport。后者只注入 DNS/Agent 依赖以把 socket 约束到本机 CA fixture；这验证 transport 请求行为与受控 pinning 逻辑，不代表公网 DNS、CA 链、TLS egress 或真实 MCP 服务已验收。测试数据库仅使用一次性 Docker PostgreSQL，绑定 `127.0.0.1` 的 `cwc_test`，各测试文件串行运行并在结束后删除容器。


## 2026-12-22 Android Cloud 定时任务能力选择补充

Android `CloudChatClient` 的 `CloudScheduledTask` 已反序列化 `mcpTools` 和 `skillBindings`；创建发送字段，编辑 PATCH 全量保存选项。`MainCloudConversation.scheduledTaskCapabilities(threadId)` 从客户端当前启用 MCP tool selection/catalog 和所选会话 account skill session 组装用户可读名称，排除设备工具/设备技能与非 MCP 的技能依赖。ScheduledTasksScreen 的创建默认勾选客户端当前已启用 MCP 工具与所选会话兼容技能；编辑恢复现有绑定，已失效项仍显示为不可用并允许移除。请求编码 roundtrip/技能依赖筛选/失败状态定向单测通过。CloudChatClientTest 9/9、MainCloudSnapshotTest 5/5、CloudScheduledTaskStatusTest 4/4，`:app:compileDebugKotlin` 均成功。当前未覆盖新 picker 的 Compose 点击到 Server fixture 的自动化端到端链路。

## 2026-12-22 Cloud MCP transport integration

`remote.integration.test.mjs` 以临时 loopback HTTPS MCP Server 运行官方 Streamable HTTP SDK 的 initialize、list pagination、tool call 与 session termination，并覆盖 Bearer header、redirect/encoding rejection、timeout/abort 和 unsafe DNS answer rejection，9/9 通过。DNS/Agent 通过测试注入限制为 loopback 自签 QA CA，不能证明公网 DNS、生产 CA 链或第三方 MCP endpoint。


## 2026-12-22 双设备账户附件恢复实测

新增 `server/attachment-sync.account.http.integration.test.mjs`，在 `scripts/test-db.mjs` 临时 embedded PostgreSQL harness 中通过真实 HTTPS `listen()` + Better Auth 登录两次创建两个不同 session cookie，确认二者 accountScope 相同。设备 A 创建上传 session 并传二进制/文本 projection，创建真实 thread/run attachment link，push metadata；设备 B 通过 `/v1/sync/pull` 读到 metadata，并以自身 session 下载原始 bytes 和 UTF-8 text。用例继续验证canonical 同值 upsert 回执及真实 revision/seq、删除 tombstone 和 stale resurrection 拒绝，删除后设备 B 下载返回 404。`node scripts/test-db.mjs node --test --test-force-exit --test-reporter=spec attachment-sync.account.http.integration.test.mjs` 1/1 通过；embedded PostgreSQL/子数据库/Better Auth session 和 TLS fixture 均在退出后清理。该证据是两个真实独立 Better Auth session 的隔离服务 HTTP 联调，不是两台物理设备或生产部署验收。

## 2026-12-22 Direct 设备委派能力缺口

Web/Desktop Direct Runtime 暴露显式 capability status：本地工具审批支持且状态持久化/恢复；设备委派为 unsupported，因为 Direct 不存在独立设备上的 task claim、审批 relay、执行回执和恢复协议。Web 发送时和 Desktop Direct 状态区对该缺口给出用户可读说明，不把 Cloud `deviceInference` 当作 Direct 支持。assistant-runtime、Web store、Desktop Direct UI、Electron Direct bridge 有定向测试；Desktop/Web 不伪造设备委派执行。该差异仍是未完成功能，不是最终验收通过。

## 当前状态补充（2026-12-22）

- Android 设备推理长响应已修复：`CloudChatClient.deviceFrame()` 使用 180 秒独立读取超时；本机 Qwen3-0.6B + 隔离 HTTPS fixture 的 `documents` 阶段已通过，之前的 `Cloud stream interrupted` 不再复现。
- Android synthetic fixture 的 `owner`、`peer`、`composer`、`tools`、`real`、`documents`、`check-sync`、`restore-version` 已有实际 AVD 通过证据；`owner-cold` 在独立干净 run 通过。Compose 定时任务 picker 测试已编译，但编辑器重挂载场景仍失败，状态为未验证。
- Android 当前图标资源改为用户提供的双表情图标等价 VectorDrawable，覆盖启动图标和主页/首次账户页。
