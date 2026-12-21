package cn.nabr.chatwithchat.data.cloud

import java.io.IOException
import kotlinx.serialization.Serializable

@Serializable
internal data class CloudCompactRequest(val expectedRevision: Int, val modelConfigId: String, val deviceOperation: String? = null)

@Serializable
internal data class CloudCompactReceipt(
    val threadId: String,
    val revision: Int,
    val modelConfigId: String,
    val covered: Int
) {
    fun checkedCount(thread: CloudChatThread, modelId: String): Int {
        if (threadId != thread.id || revision != thread.revision || modelConfigId != modelId || covered < 0) {
            throw IOException("Context compaction not confirmed")
        }
        return covered
    }
}
