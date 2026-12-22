package cn.nabr.chatwithchat.presentation.ui.chat

import cn.nabr.chatwithchat.data.cloud.CloudChatRun
import cn.nabr.chatwithchat.data.cloud.CloudChatSnapshot
import cn.nabr.chatwithchat.data.cloud.CloudChatThread
import cn.nabr.chatwithchat.presentation.ui.chat.AccountSkillBinding
import cn.nabr.chatwithchat.presentation.ui.chat.AccountSkillEntry
import cn.nabr.chatwithchat.presentation.ui.chat.AccountSkillGrant
import cn.nabr.chatwithchat.presentation.ui.chat.AccountSkillLibrary
import cn.nabr.chatwithchat.presentation.ui.chat.AccountSkillSession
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
    @Test fun siblingRunsMayShareClientTurnAndRemainIndependent(){
        val sibling=run.copy(id=other,modelConfigId="00000000-0000-0000-0000-000000000004",text="另一个模型结果")
        val snapshot=checkedMainCloudSnapshot(dest,thread,CloudChatSnapshot(thread,listOf(run,sibling)))
        assertEquals(listOf(run.id,sibling.id),snapshot.runs.map { it.id })
        assertEquals(run.clientTurnId,snapshot.runs[1].clientTurnId)
    }
    @Test fun wrongThreadStaleRevisionDuplicateOrInvalidRunRejected(){
        listOf(CloudChatSnapshot(thread.copy(id=other),emptyList()),CloudChatSnapshot(thread.copy(revision=6),emptyList()),
            CloudChatSnapshot(thread,listOf(run,run)),
            CloudChatSnapshot(thread,listOf(run.copy(status="unknown")))).forEach{snapshot->
            assertThrows(IOException::class.java){checkedMainCloudSnapshot(dest,thread,snapshot)}
        }
    }
    @Test fun scheduledSkillOptionsIncludeAccountAndMcpSkillsButExcludeDeviceAndScriptSkills() {
        val packages = listOf(
            AccountSkillGrant("00000000-0000-0000-0000-000000000011", "a".repeat(64), "Local notes", listOf(AccountSkillEntry("Summarize", 1, emptyList())), 1),
            AccountSkillGrant("00000000-0000-0000-0000-000000000012", "b".repeat(64), "MCP research", listOf(AccountSkillEntry("Search", 1, listOf("mcp"))), 1),
            AccountSkillGrant("00000000-0000-0000-0000-000000000013", "c".repeat(64), "Device action", listOf(AccountSkillEntry("Tap", 1, listOf("device"))), 1),
            AccountSkillGrant("00000000-0000-0000-0000-000000000014", "d".repeat(64), "Script action", listOf(AccountSkillEntry("Run", 1, listOf("script"))), 1)
        )
        val bindings = packages.map { AccountSkillBinding(it.id, it.digest, 0, enabled = true) } +
            AccountSkillBinding("device", "e".repeat(64), 0, enabled = true)
        val options = cloudScheduledSkillOptions(AccountSkillSession(1, bindings, AccountSkillLibrary(1, packages)))
        assertEquals(listOf("Local notes · Summarize", "MCP research · Search"), options.map { it.label })
        assertEquals(packages.take(2).map { it.id }, options.map { it.binding.id })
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
