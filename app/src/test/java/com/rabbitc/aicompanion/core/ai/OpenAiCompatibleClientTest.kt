package com.rabbitc.aicompanion.core.ai

import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/** AI 网络层离线单元测试：URL 归一化、消息序列化、错误分类、SSE 解析、重试与错误处理。 */
class OpenAiCompatibleClientTest {

    private lateinit var server: MockWebServer
    private lateinit var client: OpenAiCompatibleClient

    private fun config(streaming: Boolean = true, apiKey: String = "sk-test") = AiEndpointConfig(
        baseUrl = server.url("/v1").toString(),
        model = "deepseek-chat",
        temperature = 0.7,
        maxOutputTokens = 128,
        streaming = streaming,
        apiKey = apiKey,
    )

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        client = OpenAiCompatibleClient()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    // ---------- normalizeUrl ----------

    @Test
    fun `normalizeUrl appends chat completions for bare host`() {
        assertEquals(
            "https://api.deepseek.com/v1/chat/completions",
            OpenAiCompatibleClient.normalizeUrl("https://api.deepseek.com/v1"),
        )
    }

    @Test
    fun `normalizeUrl trims trailing slash`() {
        assertEquals(
            "https://api.example.com/v1/chat/completions",
            OpenAiCompatibleClient.normalizeUrl("https://api.example.com/v1/"),
        )
    }

    @Test
    fun `normalizeUrl keeps full endpoint untouched`() {
        assertEquals(
            "https://api.example.com/v1/chat/completions",
            OpenAiCompatibleClient.normalizeUrl("https://api.example.com/v1/chat/completions"),
        )
    }

    // ---------- ChatMessage 序列化 ----------

    @Test
    fun `text message serializes to string content`() {
        val json = ChatMessage("user", "你好").toJsonObject()
        assertEquals("user", json["role"]?.toString()?.trim('"'))
        assertEquals("你好", json["content"]?.toString()?.trim('"'))
    }

    @Test
    fun `image message serializes to segmented content`() {
        val json = ChatMessage("user", "看这张图", images = listOf("data:image/png;base64,AAAA")).toJsonObject()
        val content = json["content"] as? kotlinx.serialization.json.JsonArray
        assertNotNull(content)
        assertEquals(2, content!!.size)
        assertEquals("text", (content[0] as kotlinx.serialization.json.JsonObject)["type"]?.toString()?.trim('"'))
        assertEquals("image_url", (content[1] as kotlinx.serialization.json.JsonObject)["type"]?.toString()?.trim('"'))
    }

    @Test
    fun `file message serializes to file block`() {
        val json = ChatMessage("user", "总结这份文档", fileIds = listOf("file-api-1")).toJsonObject()
        val content = json["content"] as? kotlinx.serialization.json.JsonArray
        assertNotNull(content)
        assertEquals(2, content!!.size)
        val file = content[1] as kotlinx.serialization.json.JsonObject
        assertEquals("file", file["type"]?.toString()?.trim('"'))
        assertEquals("file-api-1", file["file_id"]?.toString()?.trim('"'))
    }

    @Test
    fun `web search tools are declared only when enabled`() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"choices":[{"message":{"content":"ok"}}]}"""))
        client.completeChat(
            config().copy(supportsWebSearch = true, model = "deepseek-flash"),
            listOf(ChatMessage("user", "帮我搜索一下")),
            allowTools = true,
            webSearch = true,
        )
        val body = server.takeRequest().body.readUtf8()
        assertTrue(body.contains("deepseek_web_search"))
        assertTrue(body.contains("deepseek_read_url"))
        assertFalse("联网工具与 response_format 互斥", body.contains("response_format"))

        server.enqueue(MockResponse().setBody("""{"choices":[{"message":{"content":"ok"}}]}"""))
        client.completeChat(config(), listOf(ChatMessage("user", "搜一下")), allowTools = true)
        val plain = server.takeRequest().body.readUtf8()
        assertFalse(plain.contains("\"tools\""))
        assertTrue(plain.contains("response_format"))

        // 能力开了，但用户没说「帮我搜索」：不声明工具，继续走 JSON Output
        server.enqueue(MockResponse().setBody("""{"choices":[{"message":{"content":"ok"}}]}"""))
        client.completeChat(
            config().copy(supportsWebSearch = true),
            listOf(ChatMessage("user", "今天天气怎么样")),
            allowTools = true,
        )
        val notTriggered = server.takeRequest().body.readUtf8()
        assertFalse(notTriggered.contains("\"tools\""))
        assertTrue(notTriggered.contains("response_format"))

        // 后台任务（记忆 / 画像）即使配置开了搜索，也不能带 tools
        server.enqueue(MockResponse().setBody("""{"choices":[{"message":{"content":"ok"}}]}"""))
        client.completeChat(
            config().copy(supportsWebSearch = true),
            listOf(ChatMessage("user", "抽取记忆")),
        )
        val background = server.takeRequest().body.readUtf8()
        assertFalse(background.contains("\"tools\""))
        assertFalse(background.contains("response_format"))
    }

    // ---------- classifyHttpError ----------

    @Test
    fun `http errors classify correctly`() {
        assertTrue(classifyHttpError(400, "") is AiException.BadRequest)
        assertTrue(classifyHttpError(401, "") is AiException.Auth)
        assertTrue(classifyHttpError(402, "") is AiException.Balance)
        assertTrue(classifyHttpError(403, "") is AiException.Auth)
        assertTrue(classifyHttpError(408, "") is AiException.Network)
        assertTrue(classifyHttpError(413, "") is AiException.BadRequest)
        assertTrue(classifyHttpError(422, "") is AiException.BadRequest)
        assertTrue(classifyHttpError(429, "") is AiException.RateLimit)
        assertTrue(classifyHttpError(500, "") is AiException.Server)
        assertTrue(classifyHttpError(503, "") is AiException.Server)
        assertTrue(classifyHttpError(504, "") is AiException.Server)
        assertTrue(classifyHttpError(404, "") is AiException.BadRequest)
    }

    @Test
    fun `error messages follow the deepseek error table`() {
        assertTrue(classifyHttpError(402, "").message.orEmpty().contains("余额不足"))
        assertTrue(classifyHttpError(408, "").message.orEmpty().contains("请求超时"))
        assertTrue(classifyHttpError(413, "").message.orEmpty().contains("文件过大"))
        assertTrue(classifyHttpError(422, "").message.orEmpty().contains("参数错误"))
        assertTrue(classifyHttpError(429, "").message.orEmpty().contains("请求速率达到上限"))
        assertTrue(classifyHttpError(500, "").message.orEmpty().contains("服务器故障"))
        assertTrue(classifyHttpError(503, "").message.orEmpty().contains("服务器繁忙"))
        assertTrue(classifyHttpError(504, "").message.orEmpty().contains("网关超时"))
        assertTrue(
            classifyHttpError(400, """{"error":{"message":"model not found"}}""")
                .message.orEmpty().contains("model not found"),
        )
    }

    // ---------- 非流式 ----------

    @Test
    fun `completeChat parses content`() = runBlocking {
        server.enqueue(
            MockResponse().setBody(
                """{"id":"1","choices":[{"index":0,"message":{"role":"assistant","content":"你好呀"},"finish_reason":"stop"}]}""",
            ),
        )
        val text = client.completeChat(config(streaming = false), listOf(ChatMessage("user", "hi")))
        assertEquals("你好呀", text)

        val recorded = server.takeRequest()
        assertEquals("/v1/chat/completions", recorded.path)
        assertEquals("Bearer sk-test", recorded.getHeader("Authorization"))
        val body = recorded.body.readUtf8()
        assertTrue(body.contains("\"stream\":false"))
        assertTrue(body.contains("\"model\":\"deepseek-chat\""))
        assertTrue(body.contains("\"temperature\":0.7"))
    }

    @Test
    fun `completeChat throws Auth on 401`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"error":{"message":"bad key"}}"""))
        try {
            client.completeChat(config(streaming = false), listOf(ChatMessage("user", "hi")))
            fail("应当抛出 AiException.Auth")
        } catch (e: AiException.Auth) {
            assertTrue(e.message!!.contains("401"))
        }
    }

    // ---------- 流式 ----------

    private fun sseBody() = """
        data: {"id":"1","choices":[{"index":0,"delta":{"role":"assistant","content":"你"},"finish_reason":null}]}

        data: {"id":"1","choices":[{"index":0,"delta":{"content":"好"},"finish_reason":null}]}

        data: {"id":"1","choices":[{"index":0,"delta":{"content":"呀"},"finish_reason":"stop"}]}

        data: [DONE]

    """.trimIndent()

    @Test
    fun `streamChat emits deltas and completed`() = runBlocking {
        server.enqueue(MockResponse().setBody(sseBody()))
        val events = client.streamChat(config(), listOf(ChatMessage("user", "hi"))).toList()

        val deltas = events.filterIsInstance<OpenAiCompatibleClient.StreamEvent.Delta>()
        val completed = events.filterIsInstance<OpenAiCompatibleClient.StreamEvent.Completed>().single()
        assertEquals(listOf("你", "好", "呀"), deltas.map { it.text })
        assertEquals("你好呀", completed.fullText)
        assertEquals("stop", completed.finishReason)
    }

    @Test
    fun `streamChat emits reasoning deltas separately`() = runBlocking {
        server.enqueue(
            MockResponse().setBody(
                """
                data: {"id":"1","choices":[{"index":0,"delta":{"role":"assistant","reasoning_content":"让我想想"},"finish_reason":null}]}

                data: {"id":"1","choices":[{"index":0,"delta":{"content":"答案"},"finish_reason":null}]}

                data: [DONE]

                """.trimIndent(),
            ),
        )
        val events = client.streamChat(config(), listOf(ChatMessage("user", "hi"))).toList()

        assertEquals(
            listOf("让我想想"),
            events.filterIsInstance<OpenAiCompatibleClient.StreamEvent.ReasoningDelta>().map { it.text },
        )
        assertEquals(
            listOf("答案"),
            events.filterIsInstance<OpenAiCompatibleClient.StreamEvent.Delta>().map { it.text },
        )
        assertEquals("答案", events.filterIsInstance<OpenAiCompatibleClient.StreamEvent.Completed>().single().fullText)
    }

    @Test
    fun `streamChat retries retryable http error and succeeds`() = runBlocking {
        // 先返回 500，再返回正常 SSE：验证流式请求确实执行了重试并拿到完整内容。
        server.enqueue(MockResponse().setResponseCode(500).setBody("boom"))
        server.enqueue(MockResponse().setBody(sseBody()))

        val events = client.streamChat(config(), listOf(ChatMessage("user", "hi")), maxRetries = 1).toList()

        assertEquals(2, server.requestCount)
        assertEquals("你好呀", events.filterIsInstance<OpenAiCompatibleClient.StreamEvent.Completed>().single().fullText)
    }

    @Test
    fun `streamChat retries after connection drop`() = runBlocking {
        // 第一次连接直接断开（IOException 路径），第二次返回正常 SSE。
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START))
        server.enqueue(MockResponse().setBody(sseBody()))

        val events = client.streamChat(config(), listOf(ChatMessage("user", "hi")), maxRetries = 1).toList()

        assertEquals(2, server.requestCount)
        assertEquals("你好呀", events.filterIsInstance<OpenAiCompatibleClient.StreamEvent.Completed>().single().fullText)
    }

    @Test
    fun `streamChat throws RateLimit when retries exhausted`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(429).setBody("slow down"))
        try {
            client.streamChat(config(), listOf(ChatMessage("user", "hi")), maxRetries = 0).toList()
            fail("应当抛出 AiException.RateLimit")
        } catch (e: AiException.RateLimit) {
            assertTrue(e.message!!.contains("429"))
        }
    }

    @Test
    fun `streamChat throws BadRequest on 400 without retry`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(400).setBody("""{"error":{"message":"invalid"}}"""))
        try {
            client.streamChat(config(), listOf(ChatMessage("user", "hi")), maxRetries = 3).toList()
            fail("应当抛出 AiException.BadRequest")
        } catch (e: AiException.BadRequest) {
            // 400 不应重试
            assertEquals(1, server.requestCount)
        }
    }
}
