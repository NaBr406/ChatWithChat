package cn.nabr.chatwithchat.data.cloud

import cn.nabr.chatwithchat.data.usage.UsageCategory
import cn.nabr.chatwithchat.presentation.ui.setting.recommendationInitialEndDateText
import cn.nabr.chatwithchat.presentation.ui.setting.recommendationInitialScheduleText
import cn.nabr.chatwithchat.presentation.ui.setting.recommendationVisualForCategory
import java.time.Instant
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudTaskRecommendationTest {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Test
    fun recommendationsResponse_deserializesWireContract() {
        val raw = """
            {
              "enabled": true,
              "refreshing": false,
              "lastGeneratedAt": "2026-12-25T12:00:00.000Z",
              "settings": {
                "enabled": true,
                "modelConfigId": null,
                "effectiveModelConfigId": "11111111-1111-4111-8111-111111111111",
                "hasAvailableModel": true,
                "timezone": "Asia/Shanghai",
                "revision": 2,
                "refreshing": false,
                "lastGeneratedAt": "2026-12-25T12:00:00.000Z",
                "lastError": null
              },
              "recommendations": [
                {
                  "id": "22222222-2222-4222-8222-222222222222",
                  "status": "pending",
                  "title": "每天练习 5 道概率论题",
                  "category": "learning",
                  "reason": "近期正在准备概率论期末考试",
                  "prompt": "每天提供5道概率论巩固题并逐题批改。",
                  "scheduleSpec": { "type": "daily", "time": "20:00", "endDate": "2026-12-30" },
                  "schedule": "0 20 * * *",
                  "timezone": "Asia/Shanghai",
                  "nextRunAt": "2026-12-26T12:00:00.000Z",
                  "endAt": "2026-12-30T15:59:59.000Z",
                  "sourceThreadId": "33333333-3333-4333-8333-333333333333",
                  "sourceThreadTitle": "概率论复习",
                  "sourceRefs": [{ "refId": "r1", "kind": "run", "threadId": "33333333-3333-4333-8333-333333333333" }],
                  "requiredCapabilities": [],
                  "suggestedMcpTools": [],
                  "confidence": 0.92,
                  "priorityScore": 1.15,
                  "expiresAt": "2026-12-30T15:59:59.000Z",
                  "acceptedTaskId": null,
                  "createdAt": "2026-12-25T12:00:00.000Z"
                }
              ]
            }
        """.trimIndent()

        val decoded = json.decodeFromString(CloudTaskRecommendationsResponse.serializer(), raw)
        assertTrue(decoded.enabled)
        assertEquals(2, decoded.settings.revision)
        assertEquals(1, decoded.recommendations.size)
        val item = decoded.recommendations.first()
        assertEquals("每天练习 5 道概率论题", item.title)
        assertEquals("0 20 * * *", recommendationInitialScheduleText(item))
        assertEquals("2026-12-30", recommendationInitialEndDateText(item))
        assertNotNull(recommendationVisualForCategory(item.category))
    }

    @Test
    fun onceRecommendation_formatsEditableLocalOnceSchedule() {
        val rec = CloudTaskRecommendation(
            id = "22222222-2222-4222-8222-222222222222",
            title = "周六验收 CWC 新版本",
            category = "plan",
            reason = "计划周六验收",
            prompt = "按清单验收云端聊天和推荐功能。",
            scheduleSpec = CloudTaskRecommendationScheduleSpec(type = "once", date = "2026-12-26", time = "14:00"),
            schedule = "@once",
            timezone = "Asia/Shanghai",
            nextRunAt = "2026-12-26T06:00:00.000Z"
        )
        assertEquals("once 2026-12-26T14:00", recommendationInitialScheduleText(rec))
        assertEquals("", recommendationInitialEndDateText(rec))
    }

    @Test
    fun bootstrapCache_preservesRecommendationsAndSettingsAcrossSerialization() {
        val rec = CloudTaskRecommendation(
            id = "44444444-4444-4444-8444-444444444444",
            title = "追踪 AI 长期记忆新论文",
            category = "tracking",
            reason = "多次关注长期记忆论文",
            prompt = "每周检索大模型长期记忆领域新论文并整理摘要。",
            schedule = "0 10 * * 1",
            timezone = "Asia/Shanghai"
        )
        val cache = CloudBootstrapCache(
            cachedAtMs = 1_700_000_000_000L,
            capabilities = CloudCapabilitiesCache(
                taskRecommendationsAvailable = true,
                scheduledTaskEndAtAvailable = true
            ),
            taskRecommendationSettings = CloudTaskRecommendationSettings(enabled = true, revision = 1),
            taskRecommendations = listOf(rec)
        )
        assertTrue(cache.valid())
        val roundTrip = json.decodeFromString(
            CloudBootstrapCache.serializer(),
            json.encodeToString(CloudBootstrapCache.serializer(), cache)
        )
        assertTrue(roundTrip.capabilities.taskRecommendationsAvailable)
        assertTrue(roundTrip.capabilities.scheduledTaskEndAtAvailable)
        assertEquals(1, roundTrip.taskRecommendations.size)
        assertEquals(rec.title, roundTrip.taskRecommendations.first().title)
    }

    @Test
    fun usageCategory_parsesRecommendationWireKey() {
        assertEquals(UsageCategory.RECOMMENDATION, UsageCategory.fromWireKey("recommendation"))
    }

    @Test
    fun normalizeCloudScheduleInput_rejectsPastOnce() {
        val now = Instant.parse("2026-12-25T12:00:00Z")
        var failed = false
        try {
            normalizeCloudScheduleInput("once 2026-12-25T11:00", "UTC", now)
        } catch (_: IllegalArgumentException) {
            failed = true
        }
        assertTrue(failed)
        val future = normalizeCloudScheduleInput("once 2026-12-26T14:00", "Asia/Shanghai", now)
        assertEquals("@once", future.schedule)
        assertFalse(future.nextRunAt.isNullOrBlank())
    }
}
