package com.rabbitc.aicompanion.core.files

import com.rabbitc.aicompanion.core.ai.ChatMessage
import com.rabbitc.aicompanion.core.context.DshContext
import com.rabbitc.aicompanion.core.data.db.CompanionEntity
import com.rabbitc.aicompanion.core.data.db.MessageEntity
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.TimeUnit

/**
 * 端到端：文件 → 抽取 → 组装 → 真的 POST 到 `tools/mock_ai_server.py`，看它有没有认出来。
 *
 * 默认**跳过**（没起服务器时跑这个毫无意义，而且会让 CI 依赖本地端口）。
 * 手动跑：
 * ```bash
 * python tools/mock_ai_server.py --port 8123 &
 * MOCK_AI_PORT=8123 ./gradlew :app:testDebugUnitTest --tests "*MockServerFileTest*"
 * ```
 * 这条测试的价值在「协议」本身：它验证的是我们组出来的 JSON 里，文件正文真的落在
 * 一条 user 消息里、并且能被服务端按块头 `【文件: ...】` 识别出来——不是只验证字符串拼接。
 */
class MockServerFileTest {

    @Test
    fun `文件正文能经真实 HTTP 打到 mock 服务器并被它认出`() {
        val port = System.getenv("MOCK_AI_PORT") ?: run {
            println("MockServerFileTest 跳过：没有设置 MOCK_AI_PORT")
            return
        }
        val md = "# 本周周报\n\n- 修好了文件系统\n- 顺手补了三个单测\n".toByteArray()
        val doc = FileTextExtractor.extract("周报.md", md)

        val plan = DshContext.assemble(
            companion = CompanionEntity(name = "小雪", personalityJson = "{}", relationshipStage = "亲密"),
            memories = emptyList(),
            insights = emptyList(),
            relationLocked = false,
            history = emptyList(),
            // #file 是 mock 服务器的触发词：让它把「收到几份文件、各多少字」报回来
            current = MessageEntity(
                id = 1,
                conversationId = 1,
                role = "user",
                content = "#file 帮我看看这周都干了啥",
            ),
            currentFiles = listOf(doc),
        )

        val body = buildJsonObject {
            put("model", "mock-chat")
            put("stream", false)
            put("messages", buildJsonArray {
                plan.messages.forEach { m: ChatMessage -> add(m.toJsonObject()) }
            })
        }

        val client = OkHttpClient.Builder()
            .connectTimeout(3, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .build()
        val request = Request.Builder()
            .url("http://127.0.0.1:$port/v1/chat/completions")
            .header("Authorization", "Bearer sk-mock-test")
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()

        client.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            assertTrue("HTTP ${response.code}：$text", response.isSuccessful)
            assertTrue("服务端没认出文件块：$text", text.contains("收到 1 个文件"))
            assertTrue("文件名字丢了：$text", text.contains("周报.md"))
        }
    }
}
