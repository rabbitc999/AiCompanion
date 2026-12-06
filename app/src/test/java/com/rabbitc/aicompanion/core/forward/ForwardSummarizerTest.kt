package com.rabbitc.aicompanion.core.forward

import com.rabbitc.aicompanion.core.ai.AiEndpointConfig
import com.rabbitc.aicompanion.core.ai.ChatMessage
import com.rabbitc.aicompanion.core.data.db.MessageEntity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 文档 §3 的「摘要引入」：验证的是**抗污染**，不是「能不能把话转过去」。
 *
 * 三条不变量：
 * 1. 摘要 prompt 必须强制第三人称、禁止复述原话；
 * 2. 解析失败时 fail-closed（丢掉原文，不让 B 的措辞漏进 A）；
 * 3. 注入文本必须明确「你不在场，这不是你的经历」。
 */
class ForwardSummarizerTest {

    private fun msg(id: Long, role: String, content: String, sender: String = "") = MessageEntity(
        id = id,
        conversationId = 1,
        role = role,
        content = content,
        senderName = sender,
    )

    @Test
    fun `转写剥掉关系哨兵并带上说话人`() {
        val t = ForwardSummarizer.transcript(
            listOf(
                msg(1, "user", "我今天很累"),
                msg(2, "assistant", "<<REL:kind=FRIEND,delta=1,reason=心疼>>早点睡吧"),
                msg(3, "user", "好", sender = "小雪"),
            ),
            isGroup = false,
        )
        assertTrue(t.contains("用户：我今天很累"))
        assertTrue(t.contains("对方：早点睡吧"))
        assertFalse(t.contains("REL"))
        assertFalse(t.contains("<<"))
    }

    @Test
    fun `群聊转写用真实发送者名字`() {
        val t = ForwardSummarizer.transcript(
            listOf(msg(1, "user", "我来了", sender = "小雪"), msg(2, "assistant", "欢迎")),
            isGroup = true,
        )
        assertTrue(t.contains("小雪：我来了"))
    }

    @Test
    fun `转写有总长度上限`() {
        val many = (1..100).map { msg(it.toLong(), "user", "内容".repeat(100)) }
        val t = ForwardSummarizer.transcript(many, false)
        assertTrue(t.length <= 8000)
    }

    @Test
    fun `摘要 prompt 带齐硬规则`() {
        val p = ForwardSummarizer.prompt("用户：我今天很累", isGroup = true, focus = "她为什么累")
        assertTrue(p.startsWith(ForwardSummarizer.TASK_MARKER))
        assertTrue(p.contains("第三人称"))
        assertTrue(p.contains("禁止复述原话"))
        assertTrue(p.contains("群体背景"))
        assertTrue(p.contains("她为什么累"))
    }

    @Test
    fun `解析能容忍代码块前后缀`() {
        val raw = "好的，摘要如下：\n```json\n" +
            "{\"people\":\"甲乙\",\"relationship\":\"朋友\",\"events\":\"他们聊了旅行\"}\n```"
        val digest = ForwardSummarizer.parse(raw)
        assertNotNull(digest)
        assertEquals("甲乙", digest!!.people)
        assertEquals("他们聊了旅行", digest.events)
    }

    @Test
    fun `解析失败时返回 null（调用方会 fail-closed）`() {
        assertNull(ForwardSummarizer.parse("抱歉，我无法处理这段内容"))
        assertNull(ForwardSummarizer.parse("{\"people\":\"\",\"events\":\"\"}"))
    }

    @Test
    fun `解析失败不把原文带进注入块`() = runBlocking {
        val original = "甲：你上次说的那句话真过分"
        val summarizer = ForwardSummarizer { _, _ -> "这不是 JSON" }
        val digest = summarizer.summarize(
            endpoint = AiEndpointConfig(baseUrl = "http://x", model = "m", temperature = 0.5,
                maxOutputTokens = 100, streaming = false, apiKey = ""),
            sourceLabel = "和甲的会话",
            messages = listOf(msg(1, "user", original)),
            isGroup = false,
        )
        assertFalse(digest.render("和甲的会话").contains(original))
        assertTrue(digest.events.contains("摘要没能完成"))
    }

    @Test
    fun `注入块明确你不在场与不模仿`() {
        val digest = ForwardSummarizer.Digest("用户和甲", "朋友", "聊了旅行", "群里有三个人")
        val text = digest.render("和甲的会话")
        assertTrue(text.contains("你不在场"))
        assertTrue(text.contains("只作背景"))
        assertTrue(text.contains("不要模仿"))
        assertTrue(text.contains("这不是你的经历"))
        assertTrue(text.contains("群体背景"))
    }

    @Test
    fun `摘要调用走廉价配置`() = runBlocking {
        var seen: AiEndpointConfig? = null
        var seenMessages: List<ChatMessage>? = null
        val summarizer = ForwardSummarizer { config, messages ->
            seen = config
            seenMessages = messages
            "{\"people\":\"用户和甲\",\"events\":\"聊了周末\"}"
        }
        summarizer.summarize(
            endpoint = AiEndpointConfig(baseUrl = "http://x", model = "m", temperature = 0.9,
                maxOutputTokens = 8000, streaming = true, apiKey = "", thinkingMode = 2),
            sourceLabel = "和甲的会话",
            messages = listOf(msg(1, "user", "周末去哪")),
            isGroup = false,
        )
        assertNotNull(seen)
        assertFalse(seen!!.streaming)
        assertEquals(ForwardSummarizer.MAX_OUTPUT_TOKENS, seen!!.maxOutputTokens)
        assertEquals(1, seen!!.thinkingMode)
        assertEquals(1, seenMessages!!.size)
    }
}
