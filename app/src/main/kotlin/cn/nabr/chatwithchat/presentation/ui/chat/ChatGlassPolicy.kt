package cn.nabr.chatwithchat.presentation.ui.chat

import cn.nabr.chatwithchat.data.context.stripInternalStickerMarkers
import cn.nabr.chatwithchat.data.database.entity.MessageV2
import cn.nabr.chatwithchat.data.database.entity.effectiveContent
import cn.nabr.chatwithchat.data.richcontent.openui.OpenUiEnvelope

/**
 * Detects when the live backdrop needs to reuse a composited layer containing the WebViews.
 */
internal class ChatGlassPolicy(
    private val containsOpenUi: (String) -> Boolean = OpenUiEnvelope::containsOpenUi
) {
    private val checkedContentByTurn = mutableMapOf<Int, String>()
    private var needsOffscreenLayer = false

    fun requiresOffscreenCompositing(
        assistantMessages: List<List<MessageV2>>,
        selectedPlatformIndices: List<Int>
    ): Boolean {
        if (needsOffscreenLayer) return true
        assistantMessages.forEachIndexed { turnIndex, messages ->
            val message = messages.getOrNull(selectedPlatformIndices.getOrElse(turnIndex) { 0 })
            val content = message?.effectiveContent().orEmpty()
            if (checkedContentByTurn[turnIndex] != content) {
                if (containsOpenUi(content.stripInternalStickerMarkers())) {
                    // A retiring WebView can still be attached after rollback or a revision switch.
                    needsOffscreenLayer = true
                    checkedContentByTurn.clear()
                    return true
                }
                checkedContentByTurn[turnIndex] = content
            }
        }
        checkedContentByTurn.keys.removeAll { it >= assistantMessages.size }
        return false
    }
}
