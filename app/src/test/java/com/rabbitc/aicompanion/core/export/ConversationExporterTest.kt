package com.rabbitc.aicompanion.core.export

import com.rabbitc.aicompanion.core.data.db.MessageEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 导出：哨兵必须剥掉、空消息要跳过、文件名要能当文件名。 */
class ConversationExporterTest {

    private fun msg(id: Long, role: String, content: String, at: Long = 1_700_000_000_000 + id * 60_000) =
        MessageEntity(
            id = id,
            conversationId = 1,
            role = role,
            content = content,
            createdAt = at,
        )

    @Test
    fun `关系哨兵不会出现在导出内容里`() {
        val lines = ConversationExporter.lines(
            listOf(
                msg(1, "user", "今天好累"),
                msg(2, "assistant", "<<REL:kind=LOVER,delta=2,reason=有点心疼>>我在呢，早点睡。"),
            ),
            companionName = "小雪",
        )
        assertEquals(2, lines.size)
        assertEquals("我在呢，早点睡。", lines[1].text)
        assertFalse(lines[1].text.contains("REL"))
    }

    @Test
    fun `发言人映射和空消息跳过`() {
        val lines = ConversationExporter.lines(
            listOf(
                msg(1, "user", "在吗"),
                msg(2, "assistant", "   "),
                msg(3, "assistant", "在的"),
            ),
            companionName = "小雪",
            userName = "我",
        )
        assertEquals(2, lines.size)
        assertEquals("我", lines[0].speaker)
        assertEquals("小雪", lines[1].speaker)
    }

    @Test
    fun `txt 每条一行带时间`() {
        val lines = ConversationExporter.lines(listOf(msg(1, "user", "在吗")), "小雪")
        val text = ConversationExporter.toText(lines, title = "和小雪的会话")
        assertTrue(text.startsWith("和小雪的会话"))
        assertTrue(text.contains("我：在吗"))
        // 时间戳是 yyyy-MM-dd HH:mm，至少得形如 2023-11-14 22:13
        assertTrue(text.contains(Regex("\\[\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}\\]")))
    }

    @Test
    fun `markdown 用粗体标发言人`() {
        val lines = ConversationExporter.lines(listOf(msg(1, "assistant", "嗯嗯")), "小雪")
        val md = ConversationExporter.toMarkdown(lines, title = "和小雪的会话")
        assertTrue(md.startsWith("# 和小雪的会话"))
        assertTrue(md.contains("**小雪**"))
        assertTrue(md.contains("嗯嗯"))
    }

    @Test
    fun `文件名去掉非法字符`() {
        val name = ConversationExporter.fileName("小/雪:*?", at = 1_700_000_000_000, ext = "md")
        assertTrue(name.endsWith(".md"))
        assertFalse(name.contains("/"))
        assertFalse(name.contains(":"))
        assertFalse(name.contains("*"))
        // 角色名全被替换时不能产出空名字（时间戳随时区变，只校验形状）
        val fallback = ConversationExporter.fileName("", 1_700_000_000_000, "md")
        assertTrue(fallback, fallback.matches(Regex("会话-\\d{8}-\\d{4}\\.md")))
    }

    @Test
    fun `只有图片没有文字的消息也会留一行`() {
        val m = MessageEntity(
            id = 1,
            conversationId = 1,
            role = "user",
            content = "",
            attachmentIds = "5",
        )
        val lines = ConversationExporter.lines(listOf(m), "小雪")
        assertEquals(1, lines.size)
        assertEquals("[附件]", lines[0].text)
    }

    @Test
    fun `群聊按发言人快照分出多个名字`() {
        val messages = listOf(
            msg(1, "user", "今天谁做饭"),
            MessageEntity(
                id = 2,
                conversationId = 1,
                role = "assistant",
                content = "我来吧",
                senderId = 7,
                senderName = "阿杰",
            ),
            MessageEntity(
                id = 3,
                conversationId = 1,
                role = "assistant",
                content = "<<REL:kind=FRIEND,delta=1,reason=接话>>那我洗碗",
                senderId = 8,
                senderName = "小雨",
            ),
            msg(4, "system", "小雨加入了群聊"),
        )
        val lines = ConversationExporter.lines(messages) { m ->
            when (m.role) {
                "user" -> "我"
                "system" -> "系统"
                else -> m.senderName
            }
        }
        assertEquals(listOf("我", "阿杰", "小雨", "系统"), lines.map { it.speaker })
        // 群聊导出同样要剥掉关系哨兵：那是客户端协议，不是人话
        assertEquals("那我洗碗", lines[2].text)
    }
}
