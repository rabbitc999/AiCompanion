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
    fun `sanitize flattens output and caps at 1000 chars`() {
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

    fun `summary cap is one thousand and compression starts at eight hundred`() {
        assertEquals(1000, SingleChatSummarizer.SUMMARY_LIMIT)
        assertEquals(800, SingleChatSummarizer.COMPRESS_TRIGGER)
        assertEquals(600, SingleChatSummarizer.compressTarget(1000))
        assertEquals(480, SingleChatSummarizer.compressTarget(800))
    }

    @Test
    fun `manual compression target is sixty percent of the source`() {
        assertEquals(600, SingleChatSummarizer.manualTarget(1000))
        assertEquals(480, SingleChatSummarizer.manualTarget(800))
        assertEquals(180, SingleChatSummarizer.manualTarget(300))
        val messages = SingleChatSummarizer.buildCompressMessages("旧摘要".repeat(200), 600)
        assertTrue(messages.first().content.contains("600 字"))
        assertTrue(messages.first().content.contains("60%"))
        assertTrue(messages.last().content.contains("60%"))
    }

    @Test
    fun `manual rewrite target is shorter and capped`() {
        assertEquals(500, SingleChatSummarizer.rewriteTarget(1000))
        assertEquals(480, SingleChatSummarizer.rewriteTarget(800))
        assertEquals(180, SingleChatSummarizer.rewriteTarget(300))
        val messages = SingleChatSummarizer.buildRewriteMessages("旧摘要".repeat(200), 500)
        assertTrue(messages.first().content.contains("改写"))
        assertTrue(messages.first().content.contains("500 字"))
        assertTrue(messages.first().content.contains("不要引入"))
        assertTrue(messages.first().content.contains("删除没有必要"))
        assertTrue(messages.last().content.contains("改写得更短"))
    }

    @Test
    fun `summary at eight hundred asks the model to compress`() {
        val justUnder = "字".repeat(SingleChatSummarizer.COMPRESS_TRIGGER - 1)
        val atTrigger = "字".repeat(SingleChatSummarizer.COMPRESS_TRIGGER)
        assertFalse(SingleChatSummarizer.needsCompression(justUnder))
        assertTrue(SingleChatSummarizer.needsCompression(atTrigger))

        val normal = SingleChatSummarizer.buildMessages(justUnder, "用户：你好")
        assertFalse(normal.first().content.contains("必须压缩"))

        val compressed = SingleChatSummarizer.buildMessages(atTrigger, "用户：你好")
        assertTrue(compressed.first().content.contains("必须压缩"))
        assertTrue(compressed.first().content.contains("480 字"))
        assertTrue(compressed.first().content.contains("60%"))
        assertTrue(compressed.last().content.contains("压缩合并"))
        assertTrue(compressed.last().content.contains("480 字"))
    }

    @Test
    fun `summary prompt limits length and forbids lists`() {
        val messages = SingleChatSummarizer.buildMessages("旧摘要", "用户：你好")
        val system = messages.first().content
        assertTrue(system.contains("${SingleChatSummarizer.SUMMARY_LIMIT} 字"))
        assertTrue(system.contains("不要评价"))
        assertTrue("摘要要带情感起伏的叙述 + 核心信息点", system.contains(SingleChatSummarizer.CORE_LABEL))
        assertTrue(system.contains("不要换行"))
        val user = messages.last().content
        assertTrue(user.contains("旧摘要"))
        assertTrue(user.contains("用户：你好"))
    }

    @Test
    fun `recent transcript keeps only the last twenty complete turns`() {
        val messages = (1..25).flatMap { i ->
            listOf(
                msg(2L * i - 1, "user", "第${i}轮"),
                msg(2L * i, "assistant", "回${i}"),
            )
        }
        val text = SingleChatSummarizer.recentTranscript(messages)
        assertTrue(text.startsWith("用户：第6轮"))
        assertTrue(text.contains("用户：第25轮"))
        assertFalse("更早的轮次不该进近期判据", text.contains("用户：第5轮"))
    }

    @Test
    fun `compress and rewrite prompts carry recent transcript and abstraction rule`() {
        val recent = "用户：最近在忙搬家\n你：需要帮忙吗"
        val compress = SingleChatSummarizer.buildCompressMessages("旧摘要".repeat(200), 600, recent)
        assertTrue(compress.first().content.contains("最近 20 轮原文"))
        assertTrue(compress.first().content.contains("多处相关信息"))
        assertTrue(compress.first().content.contains("零星"))
        assertTrue(compress.first().content.contains("抽象画像"))
        assertTrue(compress.last().content.contains(recent))

        val rewrite = SingleChatSummarizer.buildRewriteMessages("旧摘要", 500, recent)
        assertTrue(rewrite.first().content.contains("人物性格"))
        assertTrue(rewrite.last().content.contains(recent))

        val roll = SingleChatSummarizer.buildMessages("旧摘要", "用户：你好", recent)
        assertTrue(roll.first().content.contains("抽象画像"))
        assertTrue(roll.last().content.contains(recent))
    }
}
