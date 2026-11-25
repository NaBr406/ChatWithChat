package cn.nabr.chatwithchat.data.tool

import cn.nabr.chatwithchat.data.memory.MarkdownLexicalRetriever
import cn.nabr.chatwithchat.data.memory.MarkdownMemoryCodec
import cn.nabr.chatwithchat.data.memory.MarkdownMemoryEntry
import cn.nabr.chatwithchat.data.memory.MemoryChunker
import cn.nabr.chatwithchat.data.memory.MemoryCorpusSnapshotter
import cn.nabr.chatwithchat.data.memory.MemoryFilePaths
import cn.nabr.chatwithchat.data.memory.MemoryFileStore
import cn.nabr.chatwithchat.data.memory.MemoryRecallState
import cn.nabr.chatwithchat.data.memory.MemorySensitivity
import cn.nabr.chatwithchat.data.memory.MemorySource
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SearchMemoryToolProviderTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun `search returns matching core and query entries only from long term memory`() = runBlocking {
        val paths = MemoryFilePaths(temporaryFolder.newFolder())
        val entry = MarkdownMemoryEntry(
            id = "mem_core",
            text = "用户用琥珀蓝标记重点。",
            type = "stable_profile",
            sensitivity = MemorySensitivity.NORMAL,
            source = MemorySource.USER_CONFIRMED,
            canonicalKey = "profile.marker_color",
            recallState = MemoryRecallState.CORE
        )
        val codec = MarkdownMemoryCodec()
        paths.longTermMemoryFile.writeText(
            codec.renderLongTerm(
                listOf(
                    entry,
                    entry.copy(id = "mem_query", text = "示例主题叫琥珀蓝。", canonicalKey = null, recallState = MemoryRecallState.QUERY),
                    entry.copy(id = "mem_unrelated", text = "用户偏好 Kotlin。", canonicalKey = "profile.language")
                )
            )
        )
        paths.memorySummaryFile.writeText("- 琥珀蓝概要")
        paths.dailyMemoryDirectory.mkdirs()
        paths.dailyMemoryDirectory.resolve("2026-11-24.md").writeText("- 琥珀蓝日记")
        val provider = provider(paths)
        val executor = ToolExecutor(ToolRegistry(listOf(provider)))
        val search = call("""{"query":"琥珀蓝"}""")

        val result = executor.execute(search, activeToolNames = setOf(search.name))

        assertFalse(result.isError)
        val matches = result.matches()
        assertEquals(setOf("mem_core", "mem_query"), matches.map { it.jsonObject["entry_id"]!!.jsonPrimitive.content }.toSet())
        assertTrue(matches.all { it.jsonObject["source_path"]!!.jsonPrimitive.content == "MEMORY.md" })
        val limited = provider.execute(
            call("""{"query":"琥珀蓝","limit":1}"""),
            ToolLoopConfig.Default
        )
        assertEquals(1, limited.matches().size)
    }

    @Test
    fun `tool follows memory switch and missing store stays missing`() = runBlocking {
        val paths = MemoryFilePaths(temporaryFolder.root.resolve("missing"))
        var isEnabled = false
        val provider = provider(paths) { isEnabled }
        val entry = requireNotNull(ToolRegistry(listOf(provider)).catalogEntryFor(provider.definition.name))
        val resolver = ToolEnablementResolver()
        val call = call("""{"query":"琥珀蓝"}""")

        assertFalse(resolver.isEnabled(entry, ToolEnablementOverrides(enabledToolNames = setOf(call.name))))
        assertTrue(resolver.isEnabled(entry, ToolEnablementOverrides(disabledToolNames = setOf(call.name)), memoryEnabled = true))
        assertFalse(entry.settings.userVisible)
        assertFalse(entry.settings.userOverrideAllowed)
        assertTrue(ToolScopePlanner().createScope(listOf(entry), "还记得琥珀蓝吗").contains(call.name))
        assertTrue(provider.execute(call, ToolLoopConfig.Default).isError)

        isEnabled = true
        val result = provider.execute(call, ToolLoopConfig.Default)
        assertFalse(result.isError)
        assertTrue(result.matches().isEmpty())
        assertFalse(paths.rootDirectory.exists())
    }

    private fun provider(
        paths: MemoryFilePaths,
        isMemoryEnabled: suspend () -> Boolean = { true }
    ): SearchMemoryToolProvider {
        val snapshotter = MemoryCorpusSnapshotter(MemoryFileStore(paths), MemoryChunker())
        return SearchMemoryToolProvider(snapshotter, MarkdownLexicalRetriever(snapshotter), isMemoryEnabled)
    }

    private fun call(arguments: String) = ToolCall("search-memory", ToolDefinition.SearchMemory.name, arguments)

    private fun ToolResult.matches() = requireNotNull(structuredContent?.jsonObject?.get("results")).jsonArray
}
