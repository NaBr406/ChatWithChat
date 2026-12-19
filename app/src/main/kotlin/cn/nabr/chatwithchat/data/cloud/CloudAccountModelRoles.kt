package cn.nabr.chatwithchat.data.cloud

import kotlinx.serialization.Serializable

@Serializable
internal data class CloudAnswerRole(val modelConfigId: String?, val revision: Int)

@Serializable
internal data class CloudAnswerRoleUpdate(val expectedRevision: Int, val modelConfigId: String?)

@Serializable
internal data class CloudNativeMemory(
    val enabled: Boolean,
    val revision: Int,
    val observerModelConfigId: String?,
    val reflectorModelConfigId: String?,
    val paused: Boolean = false,
    val sourceRecall: Boolean = false
)

@Serializable
internal data class CloudNativeMemoryReceipt(val enabled: Boolean, val revision: Int)

@Serializable
internal data class CloudNativeMemoryUpdate(
    val expectedRevision: Int,
    val enabled: Boolean,
    val observerModelConfigId: String? = null,
    val reflectorModelConfigId: String? = null,
    val sourceRecall: Boolean = false
)
