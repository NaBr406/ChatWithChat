# CWC 工具能力对照矩阵

审查日期：2026-12-21

| 工具或工具族 | Android 直连 | Android 云端 | Desktop 直连 | Desktop 云端 | Web 直连 | Web 云端 | 执行位置/审批 | 当前缺口与实测 |
|---|---|---|---|---|---|---|---|---|
| `web_search` | 支持 | 账户工具循环支持 | 未接入 | 仅事件展示 | 未接入 | MCP 目录选择和 run 调用可接入 | Android 本地、服务端托管 MCP | Web 云端 UI/API 有定向测试；真实远端模型与搜索未验证 |
| `fetch_url` | 支持 | 账户工具循环支持 | 未接入（普通本地工具） | 仅事件展示 | 未接入（普通本地工具） | 通过 MCP 工具选择调用 | Android 本地或服务端托管 MCP；Direct 可执行选中的 MCP Server 工具 | Direct MCP 适配器已执行远端工具；Android/Cloud 真实网络仍未验收 |
| `current_datetime` | 支持 | 设备委派支持 | 未接入 | 未接入 | 未接入 | 设备工具可选并发 `deviceInference` 请求 | 当前 Android 设备，云端只排队请求/审批 | 未验证在线设备 claim 和设备拒绝恢复 |
| `device_location` | 支持 | 设备委派支持 | 未接入 | 未完整接入 | 未接入 | 设备工具可选并委派 Android | Android 权限内本地执行 | 需要真实定位权限、设备在线及审批联调 |
| `read_device_document` | 支持 | 设备委派支持 | 未接入 | 未完整接入 | 未接入 | 请求委派当前 Android 设备读取 | 获批设备及用户选取文件 | 文件内容不由 Web 浏览器直接读 Android 文件系统；真实设备未验收 |
| `add_schedule` / `set_alarm` | 支持 | 设备工具支持 | 未接入 | 未接入 | 未接入 | 设备工具可委派 Android | Android 原生日历/闹钟权限 | 操作系统权限和真实设备效果尚未联调 |
| `create_scheduled_task` / `list_scheduled_tasks` / `update_scheduled_task` | Room + WorkManager | Android 任务页 CRUD 已接入 | Direct Runtime 本地持久化、应用运行期间调度及 sidebar CRUD | Server scheduler + Cloud UI | Direct Runtime 本地持久化、应用运行期间调度及 Provider 设置面板 CRUD | Web 任务页 CRUD 调用服务端 | Android WorkManager / Server scheduler / Desktop-Web local timer | Direct Runtime restart、manual run、failed state、same occurrence 测试通过；浏览器/桌面关闭应用后不保证后台执行 |
| `ask_user_question` | 支持 | 设备委派支持 | 未接入 | 未接入 | 未接入 | 审批/提问链 SDK 可用，页面覆盖有限 | 当前交互设备/服务端待审批 | Web 端真实用户问答闭环未验证 |
| `search_stickers` / `send_sticker` | 支持 | 服务端设备工具目录有定义 | 未接入 | 未接入 | 未接入 | Web 未暴露对应工具入口 | Android 本地或设备委派 | 云端事件/资源恢复和跨设备媒体没有真实验收 |
| MCP 远程工具 | 本地 MCP Server 管理和执行 | 托管 MCP / 账户工具循环 | Direct 本地 MCP repository、Streamable HTTP catalog/call、审批已接入 | Desktop Direct sidebar 管理 Server、刷新、启停、删除和选择工具；Cloud capability panel 仍保留 | Direct 本地 MCP repository、Streamable HTTP catalog/call、审批已接入 | Server 添加/刷新/启停/删、工具选取和审批操作已接入 | Direct 本地受控 MCP adapter 或 Cloud 托管 MCP | 99 项 CWC 测试、构建和类型检查通过；真实 MCP Server 网络、断线恢复未做 |
| 技能 | 本地技能注入/执行 | 账户技能管理/注入 | MCP 依赖通过 Direct MCP 适配器；script 依赖走受审批的安全 JSON DSL；device 依赖拒绝 | Cloud 技能上传/绑定 UI 已接入 | MCP 依赖通过 Direct MCP 适配器；script 依赖走受审批的安全 JSON DSL；device 依赖拒绝 | 技能上传/撤销/绑定 UI 已接入 | Runtime 按依赖检查适配器、工具选择和版本 | Direct 受控 DSL 与依赖选择已测；Cloud script/device 和 Direct/device 依赖仍未接入；真实 Provider/MCP 网络未验收 |
| 工具审批/回填 | 本地审批 broker | 云端/设备审批 | Direct MCP/本地副作用调用进入本地 approval broker；Web/桌面有允许/拒绝入口 | Cloud 事件/审批 | Direct MCP/本地副作用调用进入本地 approval broker；Web/桌面有允许/拒绝入口 | MCP 审批界面调用 `respondToMcpApproval`；设备请求提示 Android 确认 | 由实际副作用执行端审批 | Direct/Cloud 契约测试通过；真实 Provider、MCP 网络和断线恢复未联调 |
| 工具调用循环及历史 | 支持连续多轮 | 支持连续多轮 | 文本直连，无工具循环 | 显示部分工具事件 | 文本直连，无工具循环 | Run/工具事件展示，MCP 和设备能力已接线 | Runtime 分别编排，Run 事件持久化 | UI/协议定向测试不代表多模型下副作用幂等和断线恢复验收 |

## 工具协议约束

- 工具定义、参数 Schema、审批状态、调用结果和错误必须进入统一内容块模型。
- 可能有外部副作用的调用不能因为多模型并行而重复执行。
- 断线恢复时只能重放持久事件，不能自动再次执行未知结果的工具。
- Web/Desktop 通过设备委派执行本机能力时，必须显示一次性授权并绑定具体设备；浏览器直连不能悄悄改走云端代理。
- 工具缺少客户端入口属于工程缺口，不能标为平台限制。

## 2026-12-22 实施覆盖更新

- Direct 技能：Web/Desktop 共享 Runtime 已支持本地技能包保存、绑定、注入和恢复；依赖 MCP/script/device 的技能明确 unsupported。
- Direct 消息分支：Web/Desktop 当前消息入口已接入 retry、edit、create branch、select branch，Runtime 保留 sibling 和后续历史。
- 附件：Web/Desktop 已接入可恢复上传和下载缓存；失败上传保留 session，后续发送按已完成 chunk 续传。
- MCP：Web store 已接入 catalog 拉取和 revision 选择；Server 已有 owner 隔离、审批和恢复契约测试。真实远端 MCP 网络链路仍未验收。


- **技能矩阵纠正（当前状态）**：Web/Desktop Cloud 已能选择并绑定 MCP-only 变体，但发送/任务创建要求对应 MCP 工具已选；无依赖变体仍可直接使用。Cloud script/device 和 Direct device 仍未开放。
