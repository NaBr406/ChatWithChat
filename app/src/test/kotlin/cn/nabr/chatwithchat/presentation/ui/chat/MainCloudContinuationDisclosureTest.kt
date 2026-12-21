package cn.nabr.chatwithchat.presentation.ui.chat

import cn.nabr.chatwithchat.R
import cn.nabr.chatwithchat.data.cloud.CloudChatSourceRef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class MainCloudContinuationDisclosureTest {
    @Test
    fun noticeBindsNamedChatsAndDisclosesScopeInBothLanguages() {
        val zh = strings("values")
        val en = strings("values-en")
        val chinese = zh.getValue("cloud_grant_notice").format("来源一", "目标二")
        val english = en.getValue("cloud_grant_notice").format("Source", "Target")
        listOf("「目标二」引用「来源一」", zh.getValue("cloud_continue_send"), "原文", "生成的记忆", "回答模型", "普通发送不使用", "不写入聊天记录", "撤销")
            .forEach { assertTrue(it, chinese.contains(it)) }
        listOf("“Target” can refer to “Source”", en.getValue("cloud_continue_send"), "excerpts", "memories", "answering model", "Regular sends do not", "not saved", "Revoke")
            .forEach { assertTrue(it, english.contains(it)) }
    }

    @Test
    fun citationsDoNotExposeIdentifiersOrPresentAnswersAsQuotes() {
        val ref = CloudChatSourceRef("synthetic-source", "synthetic-run", "user", 9)
        assertEquals(R.string.cloud_no_citation, cloudContinuationCitationNotice(null))
        assertEquals(R.string.cloud_citation, cloudContinuationCitationNotice(ref))
        val zh = strings("values")
        val en = strings("values-en")
        assertTrue(zh.getValue("cloud_no_citation").contains("并非原话"))
        assertTrue(zh.getValue("cloud_citation").contains("不代表回答正确"))
        assertTrue(en.getValue("cloud_no_citation").contains("not a quote"))
        assertTrue(en.getValue("cloud_citation").contains("does not verify"))
        for (copy in listOf(zh, en)) {
            for (key in listOf("cloud_no_citation", "cloud_citation")) {
                val label = copy.getValue(key)
                listOf("%", "版本", "回合", "revision", "runId", "threadId").forEach { assertFalse(label.contains(it)) }
            }
        }
    }

    private fun strings(folder: String): Map<String, String> {
        val file = listOf("src/main/res", "app/src/main/res").map { File(it, "$folder/strings.xml") }.first { it.isFile }
        val nodes = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).getElementsByTagName("string")
        return (0 until nodes.length).associate { index ->
            val node = nodes.item(index)
            node.attributes.getNamedItem("name").nodeValue to node.textContent
        }
    }
}
