package cn.nabr.chatwithchat.data.cloud

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AccountSyncProtocolTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun pullReply_decodesIncrementalAndResetShapes() {
        val incremental = json.decodeFromString<AccountSyncPullReply>("""{"changes":[],"cursor":"9","hasMore":false,"resetRequired":false}""")
        assertEquals("9", incremental.cursor)
        assertTrue(!incremental.resetRequired)

        val reset = json.decodeFromString<AccountSyncPullReply>("""{"resetRequired":true,"cursor":"12","snapshot":{"threads":[]}}""")
        assertTrue(reset.resetRequired)
        assertEquals("12", reset.cursor)
        assertTrue(reset.snapshot!!.all().isEmpty())
    }

    @Test
    fun pushOperation_preservesNullBaseRevisionAndJsonValue() {
        val operation = AccountSyncOperation("op", "thread", "resource", "upsert", null,
            buildJsonObject { put("id", "resource"); put("title", "local") })
        val decoded = json.decodeFromString<AccountSyncOperation>(json.encodeToString(AccountSyncOperation.serializer(), operation))
        assertEquals(null, decoded.baseRevision)
        assertEquals("local", decoded.value!!.jsonObject["title"]!!.toString().trim('"'))
    }
}

