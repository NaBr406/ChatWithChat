package cn.nabr.chatwithchat.presentation.ui.chat

import cn.nabr.chatwithchat.data.cloud.CloudChatRun
import cn.nabr.chatwithchat.data.cloud.CloudChatSnapshot
import cn.nabr.chatwithchat.data.cloud.CloudChatThread
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import org.junit.Assert.*
import org.junit.Test

class MainCloudSnapshotTest {
    private val dest="00000000-0000-0000-0000-000000000001"
    private val other="00000000-0000-0000-0000-000000000002"
    private val thread=CloudChatThread(dest,"合成会话",7)
    private val run=CloudChatRun("00000000-0000-0000-0000-000000000003","turn-A","succeeded","问题","合成答复",4)

    @Test fun authoritativeSnapshotKeepsStableOriginalPair(){
        assertEquals(run,checkedMainCloudSnapshot(dest,thread.copy(revision=6),CloudChatSnapshot(thread,listOf(run))).runs.single())
    }
    @Test fun wrongThreadStaleRevisionDuplicateOrInvalidRunRejected(){
        listOf(CloudChatSnapshot(thread.copy(id=other),emptyList()),CloudChatSnapshot(thread.copy(revision=6),emptyList()),
            CloudChatSnapshot(thread,listOf(run,run)), CloudChatSnapshot(thread,listOf(run,run.copy(id=other))),
            CloudChatSnapshot(thread,listOf(run.copy(status="unknown")))).forEach{snapshot->
            assertThrows(IOException::class.java){checkedMainCloudSnapshot(dest,thread,snapshot)}
        }
    }
    @Test fun unverifiedSessionCannotSendOrProject(){
        val scope=CoroutineScope(Dispatchers.Unconfined)
        try{
            val c=MainCloudConversation(scope)
            assertFalse(c.state.value.selected)
            c.selectCloud();c.refreshThreadList();c.openThread(dest);c.create()
            assertFalse(c.send("合成文本"))
            assertFalse(c.state.value.connected)
            assertFalse(c.state.value.snapshotFresh)
            assertTrue(c.state.value.threads.isEmpty())
            assertTrue(c.state.value.runs.isEmpty())
        } finally {scope.cancel()}
    }
}
