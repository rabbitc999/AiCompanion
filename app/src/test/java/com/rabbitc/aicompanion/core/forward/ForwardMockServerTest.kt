package com.rabbitc.aicompanion.core.forward

import com.rabbitc.aicompanion.core.ai.AiEndpointConfig
import com.rabbitc.aicompanion.core.ai.ChatMessage
import com.rabbitc.aicompanion.core.data.db.MessageEntity
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.TimeUnit

/**
 * 端到端：真的把摘要 prompt 发给 `tools/mock_ai_server.py`，再把响应按正式解析器解析。
 *
 * 默认跳过；`MOCK_AI_PORT=8123` 时启用。mock 服务器见到【转发摘要任务】会回一份固定的
 * 第三人称 JSON，这条测试因此能验证「prompt → HTTP → JSON → 注入块」全过程。
 */
class ForwardMockServerTest {

    @Test
    fun `摘要调用能打到本地 mock 服务器并解析成注入块`() = runBlocking {
        val port = System.getenv("MOCK_AI_PORT") ?: run {
            println("ForwardMockServerTest 跳过：没有设置 MOCK_AI_PORT")
            return@runBlocking
        }
        val client = OkHttpClient.Builder()
            .connectTimeout(3, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .build()

        val summarizer = ForwardSummarizer { config, messages ->
            val body = buildJsonObject {
                put("model", config.model)
                put("stream", false)
                put("messages", buildJsonArray {
                    messages.forEach { m: ChatMessage -> add(m.toJsonObject()) }
                })
            }
            val request = Request.Builder()
                .url("http://127.0.0.1:$port/v1/chat/completions")
                .post(body.toString().toRequestBody("application/json".toMediaType()))
                .build()
            client.newCall(request).execute().use { response ->
                val text = response.body?.string().orEmpty()
                assertTrue("HTTP ${response.code}: $text", response.isSuccessful)
                // 把 OpenAI 的 choices[0].message.content 抠出来，再走正式解析器
                val obj = Json.parseToJsonElement(text) as JsonObject
                val choices = obj["choices"] as JsonArray
                val first = choices[0] as JsonObject
                val message = first["message"] as JsonObject
                message["content"]!!.jsonPrimitive.content
            }
        }

        val digest = summarizer.summarize(
            endpoint = AiEndpointConfig(
                baseUrl = "http://127.0.0.1:$port/v1",
                model = "mock-chat",
                temperature = 0.8,
                maxOutputTokens = 400,
                streaming = false,
                apiKey = "sk-mock",
            ),
            sourceLabel = "和小林的会话",
            messages = listOf(
                MessageEntity(id = 1, conversationId = 1, role = "user", content = "这周末去爬山吗"),
                MessageEntity(id = 2, conversationId = 1, role = "assistant", content = "好啊，我最近有点累"),
            ),
            isGroup = false,
        )

        val block = digest.render("和小林的会话")
        assertTrue(block.contains("你不在场"))
        assertTrue(block.contains("用户和另一位角色"))
        assertTrue(digest.events.contains("工作很累"))
    }
}
