package cn.nabr.chatwithchat.presentation.ui.chat

import cn.nabr.chatwithchat.data.cloud.CloudChatSourceQuote
import cn.nabr.chatwithchat.data.cloud.CloudChatSourceRef
import cn.nabr.chatwithchat.data.cloud.CloudMemoryQuestionAnswer
import cn.nabr.chatwithchat.data.cloud.CloudMemorySelection

internal fun continuationCitation(
    selected: CloudMemorySelection, answer: CloudMemoryQuestionAnswer
): CloudChatSourceRef? = answer.source?.takeIf {
    answer.grantId == selected.grantId && it.threadId == selected.sourceThreadId && it.role == "user"
}

/** Return transient text only if the exact server-issued ref and grant remain eligible. */
internal suspend fun readContinuationCitation(
    selected: CloudMemorySelection,
    answer: CloudMemoryQuestionAnswer,
    stillCurrent: () -> Boolean,
    loadSelection: suspend () -> CloudMemorySelection?,
    lookup: suspend (CloudChatSourceRef) -> CloudChatSourceQuote
): CloudChatSourceQuote? {
    val ref = continuationCitation(selected, answer) ?: return null
    if (!stillCurrent() || loadSelection() != selected || !stillCurrent()) return null
    val original = lookup(ref)
    if (!stillCurrent() || original.source != ref) return null
    if (loadSelection() != selected || !stillCurrent()) return null
    return original
}
