package com.rabbitc.aicompanion.core.data

import com.rabbitc.aicompanion.core.data.db.MessageEntity
import com.rabbitc.aicompanion.core.reply.BubbleSplitter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 历史连发迁移：字段归属、时间递增、群聊不碰、幂等。 */
class AssistantBubbleMigratorTest {

    private fun oldReply(
        content: String,
        role: String = "assistant",
        senderId: Long = 0L,
    ) = MessageEntity(
        id = 42L,
        conversationId = 7L,
        role = role,
        content = content,
        attachmentIds = "11,12",
        createdAt = 1_700_000_000_000L,
        senderId = senderId,
        senderName = "糖糖",
        turnIndex = 3,
        relationDelta = 2,
        moodHint = "开心",
        quoteId = 9L,
        quoteSender = "我",
        quoteTime = 100L,
        quoteContent = "在吗",
    )

    @Test
    fun `three paragraphs become three messages with one stable id`() {
        val planned = AssistantBubbleMigrator.plan(
            oldReply("第一句。\n\n第二句。\n\n第三句。"),
        )
        assertEquals(3, planned.size)
        assertEquals(42L, planned[0].id)
        assertEquals(0L, planned[1].id)
        assertEquals("第一句。", planned[0].content)
        assertEquals("第二句。", planned[1].content)
        assertEquals("第三句。", planned[2].content)
    }

    @Test
    fun `attachments and protocol fields stay only on the first message`() {
        val planned = AssistantBubbleMigrator.plan(oldReply("甲。\n\n乙。"))
        assertEquals("11,12", planned[0].attachmentIds)
        assertEquals(2, planned[0].relationDelta)
        assertEquals("开心", planned[0].moodHint)
        assertEquals(9L, planned[0].quoteId)
        assertEquals("", planned[1].attachmentIds)
        assertEquals(0, planned[1].relationDelta)
        assertEquals("", planned[1].moodHint)
        assertEquals(0L, planned[1].quoteId)
    }

    @Test
    fun `later messages are stamped 900ms apart to look like consecutive sends`() {
        val planned = AssistantBubbleMigrator.plan(oldReply("甲。\n\n乙。\n\n丙。"))
        val base = 1_700_000_000_000L
        assertEquals(base, planned[0].createdAt)
        assertEquals(base + 900L, planned[1].createdAt)
        assertEquals(base + 1800L, planned[2].createdAt)
    }

    @Test
    fun `group messages and plain replies are left alone`() {
        assertTrue(AssistantBubbleMigrator.plan(oldReply("甲。\n\n乙。", senderId = 3)).isEmpty())
        assertTrue(AssistantBubbleMigrator.plan(oldReply("只有一句。")).isEmpty())
        assertTrue(AssistantBubbleMigrator.plan(oldReply("甲。\n\n乙。", role = "user")).isEmpty())
    }

    @Test
    fun `split messages are already clean so migration is idempotent`() {
        val planned = AssistantBubbleMigrator.plan(oldReply("甲。\n\n乙。\n\n丙。"))
        planned.forEach { assertTrue(AssistantBubbleMigrator.plan(it).isEmpty()) }
    }

    @Test
    fun `blank lines inside code fences are not split`() {
        val svg = "```svg\n<svg>\n\n<rect/>\n</svg>\n```"
        val parts = BubbleSplitter.split("看这张图。\n\n$svg\n\n还有一句。")
        assertEquals(3, parts.size)
        assertTrue(parts[1].contains("<svg>\n\n<rect/>"))
    }

    @Test
    fun `triple newlines split into two bubbles with no empty bubble`() {
        // \n\n\n = 两个连续空行：只能切一次，中间不能冒出空段
        val parts = BubbleSplitter.split("甲。\n\n\n乙。")
        assertEquals(2, parts.size)
        assertEquals("甲。", parts[0])
        assertEquals("乙。", parts[1])
        assertTrue(parts.none { it.isBlank() })
    }

    @Test
    fun `many consecutive newlines still produce no empty bubble`() {
        // 五个空行同理，且不超过上限时不产生空气泡
        val parts = BubbleSplitter.split("甲。\n\n\n\n\n\n乙。")
        assertEquals(2, parts.size)
        assertTrue(parts.none { it.isBlank() })
    }

    @Test
    fun `triple newlines migrate into two messages and stay clean`() {
        val planned = AssistantBubbleMigrator.plan(oldReply("甲。\n\n\n乙。"))
        assertEquals(2, planned.size)
        assertEquals("甲。", planned[0].content)
        assertEquals("乙。", planned[1].content)
        // 迁移完成后再跑一次不会二次切分——迁移本身只在 v15→v16 发生，这里是幂等兜底
        planned.forEach { assertTrue(AssistantBubbleMigrator.plan(it).isEmpty()) }
    }
}
