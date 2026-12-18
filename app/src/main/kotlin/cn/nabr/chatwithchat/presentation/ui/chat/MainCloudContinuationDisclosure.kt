package cn.nabr.chatwithchat.presentation.ui.chat

import cn.nabr.chatwithchat.data.cloud.CloudChatSourceRef

internal fun cloudContinuationConsentNotice(source: String, destination: String): String =
    "只授权「$destination」从这个账号的「$source」续聊。仅当你在续聊面板明确提交问题时，" +
        "问题、来源会话开启记忆后符合范围的部分原文，以及由这些原文产生的观察，可能发送给服务配置的回答模型。" +
        "普通聊天不会自动使用这项授权，续聊问答不会写入普通聊天。你可以随时撤销。"

internal fun cloudContinuationCitationNotice(source: CloudChatSourceRef?): String =
    if (source == null) {
        "未返回可核对的原文出处。答复是模型生成的，不是原话。"
    } else {
        "服务器核对的原文出处 · 用户 · 会话 ${source.threadId} · 回合 ${source.runId} · 版本 ${source.revision}。出处不代表答复已被证实。"
    }
