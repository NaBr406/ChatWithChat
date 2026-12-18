package cn.nabr.chatwithchat.presentation.ui.chat

import cn.nabr.chatwithchat.data.cloud.CloudChatSourceRef
import org.junit.Assert.*
import org.junit.Test

class MainCloudContinuationDisclosureTest {
    @Test fun noticeBindsOneNamedSourceAndDestinationWithExplicitProviderUse() {
        val label = cloudContinuationConsentNotice("来源一", "目标二")
        listOf("「来源一」", "「目标二」", "明确提交", "原文", "观察", "回答模型", "普通聊天不会自动", "撤销")
            .forEach { assertTrue(it, label.contains(it)) }
    }

    @Test fun nullableEvidenceNeverTurnsAModelAnswerIntoAnOriginal() {
        val none = cloudContinuationCitationNotice(null)
        assertTrue(none.contains("未返回可核对的原文出处"))
        assertTrue(none.contains("不是原话"))
        assertFalse(none.contains("回合"))
        val ref = CloudChatSourceRef("synthetic-source", "synthetic-run", "user", 9)
        val cited = cloudContinuationCitationNotice(ref)
        listOf(ref.threadId, ref.runId, "版本 9", "答复已被证实").forEach { assertTrue(it, cited.contains(it)) }
        assertTrue(cited.contains("不代表"))
    }
}
