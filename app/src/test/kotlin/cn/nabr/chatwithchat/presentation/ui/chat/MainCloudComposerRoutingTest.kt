package cn.nabr.chatwithchat.presentation.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Test

class MainCloudComposerRoutingTest {
    @Test fun unsupportedCloudDraftDoesNotCallCloudOrDirectExecutor() {
        for ((text, attachment, skill) in listOf(
            Triple("文字加一个本机附件", true, false),
            Triple("本机 Skill 不得上传", false, true),
            Triple("甲".repeat(4001), false, false),
            Triple("断开的高代理项\uD800", false, false)
        )) {
            val actions = mutableListOf<String>()
            routeMainComposer(true, text, attachment, skill, { actions += "direct" },
                { actions += "cloud:$it" }, { actions += "blocked" })
            assertEquals(listOf("blocked"), actions)
        }
    }

    @Test fun oneDirectOrCloudDispatchPreservesExplicitChoice() {
        val actions = mutableListOf<String>()
        routeMainComposer(false, "本机带附件和技能", true, true, { actions += "direct" },
            { actions += "cloud:$it" }, { actions += "blocked" })
        routeMainComposer(true, "仅此轮纯文字", false, false, { actions += "direct" },
            { actions += "cloud:$it" }, { actions += "blocked" })
        assertEquals(listOf("direct", "cloud:仅此轮纯文字"), actions)
    }
}
