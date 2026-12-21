package cn.nabr.chatwithchat.data.cloud

import cn.nabr.chatwithchat.data.database.entity.PlatformV2
import cn.nabr.chatwithchat.data.model.ClientType
import cn.nabr.chatwithchat.data.token.TokenCacheStatus
import cn.nabr.chatwithchat.presentation.ui.chat.asTokenRecord
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudDeviceInferenceTest {
    @Test
    fun onlyExplicitLanDestinationsAndLocalModelBindingAreEligible() {
        assertEquals("http://127.0.0.1:11434/v1/chat/completions", ollamaEndpoint("http://localhost:11434"))
        assertEquals("https://192.168.1.8:8080/v1/chat/completions", ollamaEndpoint("https://192.168.1.8:8080/v1"))
        listOf("http://10.1.2.3:8081/admin", "http://example.com:8080", "http://192.168.1.4:80",
            "http://169.254.169.254:8080", "http://user@10.0.0.1:11434", "http://10.0.0.1:11434/?x=1",
            "http://10.0.0.256:8080", "http://127.1:9000").forEach { assertNull(it, ollamaEndpoint(it)) }
        val platform = PlatformV2(name = "LAN", compatibleType = ClientType.OLLAMA,
            apiUrl = "http://10.0.0.1:11434", model = "sample", enabled = true)
        assertNotEquals(platform.deviceBinding(), platform.copy(apiUrl = "http://10.0.0.2:11434").deviceBinding())
        assertNull(platform.copy(customHeaders = "X-Origin: sample").deviceBinding())
        assertNull(platform.copy(token = "not-a-credential").deviceBinding())
        assertNull(canonicalCloudModelBase(DEVICE_BASE))
    }

    @Test
    fun relayDoesNotUseServerSuppliedUrlsHeadersOrAlternativeModels() {
        fun body(message: String) = Json.parseToJsonElement("""{"model":"sample","stream":true,"endpoint":"ignore","headers":{},"messages":[{"role":"user","content":$message}]}""").jsonObject
        val request = Json.parseToJsonElement(deviceRequest(body("\"hello\""), "sample")).jsonObject
        assertEquals(setOf("model", "stream", "messages"), request.keys)
        assertEquals("""[{"type":"text","text":"hello"}]""", request.getValue("messages").jsonArray.first().jsonObject["content"].toString())
        assertTrue(runCatching { deviceRequest(body("\"hello\""), "other") }.isFailure)
        val image = """[{"type":"image_url","image_url":{"url":"https://example.com/file"}}]"""
        assertTrue(runCatching { deviceRequest(body(image), "sample") }.isFailure)
    }

    @Test
    fun missingProviderCountersStayUnknownAndReasoningIsNotDoubleCounted() {
        assertNull(CloudActualUsage(input = 16).asTokenRecord())
        val usage = checkNotNull(CloudActualUsage(12, 8, 5, 3).asTokenRecord())
        assertEquals(20, usage.totalTokens)
        assertEquals(7, usage.cacheMissTokens)
        assertEquals(false, usage.isEstimated)
        assertEquals(TokenCacheStatus.UNAVAILABLE, CloudActualUsage(10, 2).asTokenRecord()?.cacheStatus)
    }
}
