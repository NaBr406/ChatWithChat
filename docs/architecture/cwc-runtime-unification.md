# CWC 双 Runtime 统一架构

## 当前调用链

Android 目前共用聊天页面和部分消息组件，但生成链仍分为两条：

```text
ChatComposer
  ├─ Direct: ChatViewModel → ChatTurnCoordinator → ChatRepositoryImpl → Provider / ToolLoop → Room
  └─ Cloud:  ChatViewModel → prepareCloudTurn → MainCloudConversation → CloudChatClient → Server Runtime → SSE
```

这两个入口暂时不能通过修改 UI 条件判断来合并。它们使用不同的存储、凭据和传输方式，应该共享领域操作和状态模型，再由 Runtime 适配器完成执行。

## 目标分层

### 领域层

领域层只处理用户可见的业务语义：

- 会话、消息、内容块和版本。
- Run 的排队、生成、成功、取消、失败和恢复。
- 模型、Provider、技能、工具、附件和记忆的引用。
- 编辑、重试、分支、上下文范围和压缩。
- 能力判断和错误码。

领域层不能依赖 Compose、Room Entity、React store、Electron IPC 或服务端数据库对象。

### Runtime 接口

建议逐步收敛到以下接口，现有代码可以通过适配器接入：

```kotlin
interface ChatRuntime {
    suspend fun loadThread(threadId: String): ChatThreadSnapshot
    suspend fun startRun(request: StartRunRequest): Flow<ChatRunEvent>
    suspend fun cancelRun(runId: String)
    suspend fun applyMessageOperation(operation: MessageOperation): ChatThreadSnapshot
    suspend fun capabilities(): ChatCapabilities
}
```

- `DirectChatRuntime` 使用当前 Room、Provider、工具执行器和本地调度器。
- `CloudChatRuntime` 使用 `CloudChatClient`、服务端持久化、SSE 和云端任务/工具适配器。
- 两个 Runtime 返回同一套内容块和运行状态。差异只保留在存储、网络、凭据保管、后台执行和设备权限。

Android 现有的 `ChatViewModel`、`MainCloudConversation` 和 `ChatRepositoryImpl` 应逐步拆成这个边界，不能把所有模式分支继续堆在 ViewModel 中。

## 公共协议

服务端维护 HTTP/SSE 协议的权威定义。当前已存在的协议要继续使用：

- `/auth-mode` 能力协商。
- `/v1/threads`、`/v1/runs` 和 Run 级 SSE 游标。
- `expectedRevision`、`clientTurnId` 和事件 `seq` 的幂等/恢复约束。
- `chatTurnContext`、`turnVersions`、`contextCheckpoints`、`accountSkills`、`attachmentUploads` 等能力字段。

需要补充的长期协议资产：

1. 版本化的 JSON Schema 或 OpenAPI。
2. Run 事件和内容块的公共示例载荷。
3. 错误码、字段默认值、事件顺序和向后兼容规则。
4. Kotlin、TypeScript 和服务端共用的契约测试夹具。
5. 会话级同步游标、删除墓碑、离线操作和冲突合并协议。

当前 Desktop SDK 已经把 `/auth-mode` 映射为 `CwcAuthMode`，并在 API 边界注入账号作用域、规范化可选 Run 字段。这个做法应继续扩展到附件、技能、工具审批和消息版本接口。

## 能力判断

通用 UI 不应散落 `isCloud`、`cloudMode`、`isDesktop` 判断。页面应读取 `ChatCapabilities`，例如：

- `messageVersions`
- `attachments`
- `toolApproval`
- `accountSkills`
- `contextCompaction`
- `scheduledTasks`
- `memory`

能力值必须来自实际 Runtime 和服务端协商结果。接口未实现、客户端未接入或 UI 没有入口不能伪装成能力关闭。

## 数据迁移

本地与云端迁移必须使用独立的交换格式，不直接上传 Room Entity 或服务端表行。格式至少保留：

- 会话和消息 ID。
- 内容块顺序和类型。
- Run、思考、工具调用、附件引用和版本关系。
- 会话配置、技能引用和模型引用。
- 导入来源、目标账号和冲突处理结果。

凭据只迁移引用和授权状态，绝不迁移明文密钥。缺少模型、工具、技能或附件时要返回明确的映射结果，不能静默替换或丢弃。

## 已完成的协议适配批次

当前 TypeScript SDK 已覆盖服务端已有的以下调用：

- 线程重命名、版本状态、版本切换和分支创建。
- 附件创建、分块上传、丢弃、下载和 Run 附件列表。
- 账户技能列表、技能详情、上传、撤销、线程技能状态和绑定更新。
- 账户记忆开关和线程上下文压缩。
- 定时任务创建、查询、修改、删除、暂停、启用和立即执行。

这些接口还没有全部接入 Web/Desktop UI，因此矩阵不能把对应功能标为完整支持。

## 2026-12-21 实施复验

- Android 已恢复本地记忆生产绑定，直连上下文范围和真实压缩已接入 Room/请求链；直连消息分支使用活动 head，不再因编辑而把后续历史直接丢弃。
- Android 云端多 Run 使用独立 Run、SSE 游标和持久状态；Room 同步现在有 outbox、cursor、冲突处理、WorkManager 重试，以及 thread、message_version、scheduled_task 的回灌。附件和 MCP 凭据只记录不可物化问题，避免静默复制密钥。
- Web/Desktop 共享 TypeScript domain、API client、storage 和 Direct provider runtime。Cloud 页面已接入附件、多模型、版本/分支、MCP、技能、审批、设备委派和定时任务；Direct Provider 现在可以把图片和文本附件转换为 Provider 的多模态请求。同步 pull/reset 会更新当前 thread/run，缓存按服务端地址和账号隔离。
- 真实 Provider、真实账号跨设备、附件文件跨端恢复、MCP 凭据迁移和 Electron 窗口启动仍需要真实环境验收。构建、模拟 SSE 和 disposable PostgreSQL 测试不能替代这些证据。

## Direct 上下文摘要 checkpoint

Web/Desktop Direct 使用 `CwcDirectRuntime.compactThread` 按策略生成语义摘要。压缩以活动分支为范围，按约 8,000 token 分块交给用户选择的本地 Provider 总结，默认保留最近两个 Run；摘要与覆盖 Run ID、分支和 Provider ID 一起写入本机 Runtime state。后续请求通过系统消息带入摘要，并跳过被覆盖的原始回合。原始 Run/message 数据保留，分支回退到 checkpoint 之前不会误用该摘要。AUTO_COMPACT 策略会在历史预算超限时自动生成摘要 checkpoint；RAW_PREFERRED 优先保留原文，超预算时仍可能裁剪。自动压缩后若摘要加近期回合仍超预算，Runtime 继续裁剪旧消息。
## Direct MCP adapter

Web/Desktop Direct 将 MCP 配置、Token、catalog 和工具选择保存在本机 Runtime 配置中。`CwcDirectMcpClient` 使用 MCP Streamable HTTP transport，并限制 HTTPS（本机开发只允许 loopback HTTP）、禁止跨目标重定向、禁止凭据进入同步；Repository 以 server revision 绑定工具选择，刷新或 endpoint 变化后旧选择失效。Runtime 将选中的 MCP 工具转换为模型函数定义，外部调用默认进入本地 approval broker，结果写入统一 tool event。