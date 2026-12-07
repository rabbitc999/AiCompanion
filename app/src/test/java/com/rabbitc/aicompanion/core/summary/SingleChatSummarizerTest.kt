package com.rabbitc.aicompanion.core.summary

import com.rabbitc.aicompanion.core.data.db.MessageEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 单聊滚动摘要：窗口/游标、清洗、整轮切片与 prompt 口吻。 */
class SingleChatSummarizerTest {

    private fun msg(id: Long, role: String, content: String = "内容$id") =
        MessageEntity(id = id, conversationId = 1L, role = role, content = content)

    @Test
    fun `rolls after the recommended overflow step`() {
        // 窗口 20 轮：27 轮时只溢出 7 轮，不滚
        assertFalse(SingleChatSummarizer.shouldRoll(userCount = 27, cursor = 0))
        // 溢出 8 轮时滚（推荐步长）
        assertTrue(SingleChatSummarizer.shouldRoll(userCount = 28, cursor = 0))
        // 已经滚到 8，35 轮时新溢出 7 轮，不滚
        assertFalse(SingleChatSummarizer.shouldRoll(userCount = 35, cursor = 8))
        assertTrue(SingleChatSummarizer.shouldRoll(userCount = 36, cursor = 8))
    }

    @Test
    fun `sanitize flattens output and caps at 800 chars`() {
        val raw = "摘要：用户今天很累。\n\n- 你们聊了工作\n- 说好周末去散步"
        assertEquals("用户今天很累。 你们聊了工作 说好周末去散步", SingleChatSummarizer.sanitize(raw))
        val long = "字".repeat(1000)
        assertEquals(SingleChatSummarizer.SUMMARY_LIMIT, SingleChatSummarizer.sanitize(long).length)
    }

    @Test
    fun `slice keeps whole turns inside the cursor window`() {
        val messages = listOf(
            msg(1, "user", "第一轮"),
            msg(2, "assistant", "回一"),
            msg(3, "user", "第二轮"),
            msg(4, "assistant", "回二"),
            msg(5, "user", "第三轮"),
            msg(6, "assistant", "回三"),
            msg(7, "user", "第四轮"),
            msg(8, "assistant", "回四"),
        )
        val sliced = SingleChatSummarizer.slice(messages, cursor = 1, cutoff = 3)
        assertEquals(listOf(3L, 4L, 5L, 6L), sliced.map { it.id })
    }

    @Test
    fun `transcript labels speakers and strips drawing source`() {
        val messages = listOf(
            msg(1, "user", "帮我画只猫"),
            msg(2, "assistant", "给你画了 ```svg <path d=\"M0 0\"/>``` 还有正文"),
        )
        val text = SingleChatSummarizer.transcript(messages)
        assertTrue(text.startsWith("用户：帮我画只猫"))
        assertTrue(text.contains("你："))
        assertFalse("画图源码不该进摘要", text.contains("<path"))
    }

    @Test
    fun `summary prompt limits length and forbids lists`() {
        val messages = SingleChatSummarizer.buildMessages("旧摘要", "用户：你好")
        val system = messages.first().content
        assertTrue(system.contains("800 字"))
        assertTrue(system.contains("不要评价"))
        assertTrue(system.contains("不要分段"))
        val user = messages.last().content
        assertTrue(user.contains("旧摘要"))
        assertTrue(user.contains("用户：你好"))
    }
}
