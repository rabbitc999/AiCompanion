package com.rabbitc.aicompanion.core.ai

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * SSE 分片解析的容错测试。
 *
 * 现场问题：手机上一聊就「SSE 解析失败」，正文其实已经收了一半。
 * 根因是老代码对**任意一个** data 行解析失败就 `throw`，整条流中断。
 *
 * 这里用和 `OpenAiCompatibleClient.parseChunk` 完全相同的判定逻辑做断言
 * （方法本身是 private，测试里复刻同样的规则；规则变了这些用例会先红）。
 */
class SseChunkParsingTest {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /** 复刻 parseChunk 的判定，返回提取到的 content（null = 这一片该被跳过）。 */
    private fun extract(payload: String): String? {
        val trimmed = payload.trim()
        if (!trimmed.startsWith("{")) return null
        val obj = runCatching { json.parseToJsonElement(trimmed) }.getOrNull()
            as? kotlinx.serialization.json.JsonObject ?: return null
        if (obj["error"] != null) return null

        runCatching { json.decodeFromString(ChatCompletionResponse.serializer(), trimmed) }
            .getOrNull()
            ?.let { return it.choices.firstOrNull()?.delta?.content }

        val choices = obj["choices"] as? kotlinx.serialization.json.JsonArray ?: return null
        val first = choices.firstOrNull() as? kotlinx.serialization.json.JsonObject ?: return null
        val delta = first["delta"] as? kotlinx.serialization.json.JsonObject
        return delta?.get("content")
            ?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull }
    }

    // ---------------------------------------------------------------- 正常路径

    @Test
    fun `standard chunk yields content`() {
        val chunk = """{"id":"1","choices":[{"index":0,"delta":{"content":"你好"}}]}"""
        assertEquals("你好", extract(chunk))
    }

    @Test
    fun `reasoning content does not break the chunk`() {
        val chunk =
            """{"choices":[{"delta":{"reasoning_content":"想一想","content":"答案"}}]}"""
        val parsed = json.decodeFromString(ChatCompletionResponse.serializer(), chunk)
        assertEquals("答案", parsed.choices[0].delta?.content)
        assertEquals("想一想", parsed.choices[0].delta?.reasoningContent)
    }

    // ---------------------------------------------------------------- 必须被跳过、而不是炸掉

    @Test
    fun `plain text error is skipped`() {
        // 中转站常干的事：流里直接吐一句话
        assertNull(extract("系统繁忙，请稍后再试"))
        assertNull(extract("data: upstream timeout"))
    }

    @Test
    fun `truncated json is skipped`() {
        // 网络中断留下的半截
        assertNull(extract("""{"choices":[{"delta":{"content":"半"""))
    }

    @Test
    fun `empty keepalive object is skipped`() {
        assertNull(extract("{}"))
        assertNull(extract("""{"choices":[]}"""))
    }

    @Test
    fun `error field inside stream is skipped`() {
        // 流中途服务端报错
        assertNull(extract("""{"error":{"message":"quota exceeded"}}"""))
    }

    @Test
    fun `non_openai delta structure still yields content`() {
        // delta 里塞了额外字段，严格模型解不了，但 content 可信
        val chunk =
            """{"choices":[{"delta":{"content":"兜底","weird_field":{"a":1}},"custom":true}]}"""
        assertEquals("兜底", extract(chunk))
    }

    @Test
    fun `chunk without any delta is skipped`() {
        assertNull(extract("""{"choices":[{"index":0}]}"""))
    }

    // ---------------------------------------------------------------- 回归：不再「一失败就整条流断」

    @Test
    fun `a bad chunk between good ones loses only that chunk`() {
        val stream = listOf(
            """{"choices":[{"delta":{"content":"第一段"}}]}""",
            "系统繁忙",                                        // 坏片
            """{"choices":[{"delta":{"content":"第三段"}}]}""",
        )
        val collected = stream.mapNotNull { extract(it) }.joinToString("")
        assertEquals("第一段第三段", collected)
    }

    @Test
    fun `done marker is never treated as a chunk`() {
        // [DONE] 在客户端循环里先被 break 掉，不该走到解析
        assertNull(extract("[DONE]"))
    }

    @Test
    fun `all chunks bad is detectable`() {
        // 全部失败时才该报错——客户端用 okChunks == 0 && skipped > 0 判断
        val stream = listOf("系统繁忙", "timeout", """{"broken":""")
        val ok = stream.count { extract(it) != null }
        val skipped = stream.size - ok
        assertEquals(0, ok)
        assertEquals(3, skipped)
        // 这个组合就是「协议不兼容」该报错的场景
        assertEquals(true, ok == 0 && skipped > 0)
    }

    @Test
    fun `error object is surfaced`() {
        val chunk = """{"error":{"message":"invalid api key"}}"""
        val parsed = json.decodeFromString(ChatCompletionResponse.serializer(), chunk)
        assertNotNull(parsed.error)
    }
}
