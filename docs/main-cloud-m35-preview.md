# M35 原聊天入口：合成云端预览

在原 ChatWithChat 主页面打开聊天，原聊天输入区选择「改用私有云端」。
选择「云端连接」，导入经可信渠道取得的预览服务叶证书，核对 SHA-256 指纹，
用合成账号登录固定回环 HTTPS。配套服务及私有转发必须另行可用，应用不安装
转发、不退回明文，未登录也不会自动使用原模型。

选择「新建独立云会话」后，原来的文字输入栏只提交用户明确输入的当前文本。
服务支持时可明确开启/关闭此云会话的记忆，默认不替用户打开。已存在本机聊天
留作只读浏览和搜索，不参与云请求；不会上传附件、工具、技能、既有消息、
本机系统提示词或本机模型设置。选择「改用直连」后才走原提供商及原附件/工具
路径（整合后的候选已停用旧本机 AI 记忆）。

云端视图和云会话关联仅在当前聊天界面账号/TLS 会话存活期间保留，与本机
Room 分离。断流后核对同一 ID；只有明确点「核对并重试同一次」、且服务端
版本仍一致、未找到已接收回合，才使用原 idempotency key 再发。账户变化时
清除云端视图；不上传既有历史、不覆盖普通本机聊天，也不自动重发。当前不
支持进程重启后重新挂接旧云会话、通用服务域名、或真正模型供应商。

Same-source isolated proof: `-PcwcMainValidation=true` produces
`cn.nabr.chatwithchat.mainproof` (debug, original MainActivity). Only an explicit
proof build allows `-PcwcMainValidationVersion=101` or `102`. It cannot select
release. Do not install the unsuffixed debug APK over anyone's existing CWC.
The old model-verification task remains callable explicitly but is no longer
required for ordinary build/release. This does not delete existing model files
from a user's device, or make the isolated test app a production update.

## M36：同账号云会话与显式跨会话续聊

「查看或刷新云会话列表」只列当前合成账号的服务器会话。明确打开其中一条，
再点「刷新当前云会话」核对另一同账号客户端发来的新消息。没有自动轮询，
不上传本机历史。失败会把上一结果标为未经最新核对，并禁止发送、授权及删除。
「删除云会话」需明确确认，随后由独立 GET 核对；网络失败不视为删除。

分别打开两个云会话的记忆，来源会话先发 `合成用户确认：灯塔颜色为橘色。`，
在目标的续聊面板查找并核对该原话，明确授权来源会话。以后不需再选每条原话，
在专用面板问 `灯塔的最终颜色是什么？`；若来源有后来确认的
`合成用户确认：灯塔颜色为蓝色。`，合成后端应返回蓝色及其出处。
可撤销授权；普通聊天不会自动使用此授权。续聊问答不存入服务器聊天或 Room。
仅供合成预览，不是通用模型服务。

## M37：自选 HTTPS 云端地址

先在原聊天页选择「改用私有云端」→「云端连接」→「更改地址或信任」。
仅填服务器的 HTTPS 地址，例如 `https://chat.example.net:9443`，不要带路径、
查询参数或账号。默认系统证书信任。若合成预览明确需要自签叶证书，选择
「显式核对叶证书」，只导入公开证书，并另行确认该服务的 SHA-256 指纹。
先应用连接设置，再在显示的地址下手动登录。不回退到 HTTP、不跳过校验，
也不重试上一台服务器。修改地址或信任会丢弃本机临时账号、目录、快照、
未确认发送、授权视图和答复。不会对旧地址发送退出请求；如果需要主动注销，
应先在旧地址使用「退出当前云账号」。设置和登录目前都只在这一会话保存。

若当前服务器明确称 AI 记忆不可用，客户端只提供文字聊天，不提供记忆设置
或跨会话续聊，也不会改用旧本地 AI 记忆。

## 当前公开分支：原应用 Android 源码预览

本分支退役单独的 `.cloudlab` 调试启动器和旧导出播种入口。云端入口位于原
`MainActivity` 的聊天页；本地原有模型、附件、工具与 Room 历史走原直连路径，
该路径不运行旧本机 AI 记忆。这不是旧聊天迁移：本机历史不会自行上传。
需要并装验证时使用与生产包名分离的 ARM64 Debug：

```sh
./gradlew -PcwcMainValidation=true -PcwcMainValidationVersion=110 -PchatWithChatApkAbi=arm64-v8a :app:assembleDebug
```

仅发布 Android 客户端源码预览。没有随客户端提供兼容服务、登录账号、证书或
云端密钥；回环默认值不是公共服务地址。续聊只在手动授权且服务端声明支持时可用，
不会自动把来源送入普通聊天。原应用并装构建和合成服务验收不代表真机安装、
同签名正式升级或真实供应商已开通。不要用 Debug APK 覆盖正式版。
