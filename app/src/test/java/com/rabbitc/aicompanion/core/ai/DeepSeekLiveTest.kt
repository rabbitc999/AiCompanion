package com.rabbitc.aicompanion.core.ai

import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * DeepSeek 真实 API 集成测试（JVM 单元测试，无需设备/模拟器）。
 *
 * Key 来源：优先环境变量 DEEPSEEK_API_KEY，缺省使用本地调试 Key。
 * 注意：这些测试会真实调用 DeepSeek 接口并消耗额度。
 */
class DeepSeekLiveTest {

    private val apiKey: String = System.getenv("DEEPSEEK_API_KEY").orEmpty()

    private val client = OpenAiCompatibleClient()

    private fun config(model: String = "deepseek-chat", key: String = apiKey) = AiEndpointConfig(
        baseUrl = "https://api.deepseek.com/v1",
        model = model,
        temperature = 0.7,
        maxOutputTokens = 64,
        streaming = true,
        apiKey = key,
    )

    @Test
    fun `completeChat returns non-empty reply`() = runBlocking {
        assumeTrue(apiKey.isNotBlank())
        val reply = client.completeChat(
            config(),
            listOf(
                ChatMessage("system", "你是测试助手，请用一句短话回答。"),
                ChatMessage("user", "用一句话回复：1+1 等于几？"),
            ),
        )
        println("completeChat 回复：$reply")
        assertTrue("回复不应为空", reply.isNotBlank())
        assertTrue("回复应包含 2", reply.contains("2"))
    }

    @Test
    fun `streamChat receives deltas and completed`() = runBlocking {
        assumeTrue(apiKey.isNotBlank())
        val events = client.streamChat(
            config(),
            listOf(ChatMessage("user", "请只回复两个字：你好")),
        ).toList()

        val deltas = events.filterIsInstance<OpenAiCompatibleClient.StreamEvent.Delta>()
        val completed = events.filterIsInstance<OpenAiCompatibleClient.StreamEvent.Completed>().single()
        println("增量数：${deltas.size}，完整回复：${completed.fullText}")
        assertTrue("流式应产生增量", deltas.isNotEmpty())
        assertEquals("增量拼接应等于完整回复", deltas.joinToString("") { it.text }, completed.fullText)
        assertEquals("你好", completed.fullText.trim())
    }

    @Test
    fun `streamChat with invalid key throws Auth`() = runBlocking {
        assumeTrue(apiKey.isNotBlank())
        try {
            client.streamChat(
                config(key = "sk-invalid-key-for-test"),
                listOf(ChatMessage("user", "hi")),
                maxRetries = 0,
            ).toList()
            fail("无效 Key 应当抛出 AiException.Auth")
        } catch (e: AiException.Auth) {
            println("无效 Key 正确分类为 Auth：${e.message}")
        }
    }

    @Test
    fun `unknown model throws BadRequest`() = runBlocking {
        assumeTrue(apiKey.isNotBlank())
        try {
            client.completeChat(
                config(model = "deepseek-nonexistent-model"),
                listOf(ChatMessage("user", "hi")),
            )
            fail("不存在的模型不应当成功返回")
        } catch (e: AiException.BadRequest) {
            println("未知模型正确分类为 BadRequest：${e.message}")
        } catch (e: AiException.Network) {
            // 服务商对无效模型有时不返回 400 而是挂起直到超时（2026-12 观测到），
            // 只要抛出 AiException 而非成功返回即符合预期。
            println("未知模型触发网络超时（服务商未快速回 400）：${e.message}")
        }
    }

    @Test
    fun `chat with role persona prompt works end to end`() = runBlocking {
        assumeTrue(apiKey.isNotBlank())
        val reply = client.completeChat(
            config(),
            listOf(
                ChatMessage("system", "你是「小雪」，傲娇性格的 AI 伴侣，请始终以角色身份对话，回复不超过两句话。"),
                ChatMessage("user", "今天天气怎么样？"),
            ),
        )
        println("角色扮演回复：$reply")
        assertTrue(reply.isNotBlank())
    }
}
