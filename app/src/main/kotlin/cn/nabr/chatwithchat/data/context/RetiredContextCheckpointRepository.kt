package cn.nabr.chatwithchat.data.context

/** No reads or writes of old automatic context state, including stale Edit/Retry callers. */
internal object RetiredContextCheckpointRepository : ContextCheckpointRepository {
    override suspend fun loadChain(chatRoomId: Int, platformUid: String) = CheckpointChainView()
    override suspend fun loadAllSegments(chatRoomId: Int, platformUid: String) =
        emptyList<ConversationCheckpoint>()
    override suspend fun appendSegment(segment: ConversationCheckpoint) = Unit
    override suspend fun invalidateFrom(chatRoomId: Int, platformUid: String, userMessageId: Int): Int? = null
    override suspend fun replaceChainFrom(
        chatRoomId: Int,
        platformUid: String,
        fromSegmentIndex: Int,
        rebuilt: List<ConversationCheckpoint>
    ) = Unit
    override suspend fun clearChain(chatRoomId: Int, platformUid: String) = Unit
    override suspend fun loadRange(chatRoomId: Int, platformUid: String) =
        ContextRange.fullHistory(chatRoomId, platformUid)
    override suspend fun saveRange(range: ContextRange) = Unit
    override suspend fun clearRange(chatRoomId: Int, platformUid: String) = Unit
    override suspend fun loadNativeState(chatRoomId: Int, platformUid: String): OpenAINativeCompactionState? = null
    override suspend fun saveNativeState(state: OpenAINativeCompactionState) = Unit
    override suspend fun clearNativeState(chatRoomId: Int, platformUid: String) = Unit
    override suspend fun markNativeUnsupported(chatRoomId: Int, platformUid: String) = Unit
}
