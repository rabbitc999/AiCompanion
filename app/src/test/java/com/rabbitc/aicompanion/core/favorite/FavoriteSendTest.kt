package com.rabbitc.aicompanion.core.favorite

import com.rabbitc.aicompanion.core.data.db.FavoriteEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「发送收藏」的文案处理：正文裁剪 + 引用块快照。
 *
 * 关键约束：
 * - 空白收藏不能发出去（会变成一条只有引用块的空消息）；
 * - 超长收藏必须裁掉（否则一条收藏能把 prompt 撑爆）；
 * - 引用块的 messageId 必须是 0：收藏是快照，不能跳原消息。
 */
class FavoriteSendTest {

    private fun favorite(
        content: String,
        sender: String = "小圆",
        savedAt: Long = 1_700_000_000_000L,
    ) = FavoriteEntity(
        id = 1L,
        messageId = 10L,
        conversationId = 5L,
        role = "user",
        senderName = sender,
        content = content,
        createdAt = savedAt,
        savedAt = savedAt,
    )

    @Test
    fun `正文去掉首尾空白`() {
        assertEquals("你好", FavoriteSend.body("  你好 \n"))
    }

    @Test
    fun `空白收藏返回空串`() {
        assertEquals("", FavoriteSend.body(""))
        assertEquals("", FavoriteSend.body("   \n  "))
    }

    @Test
    fun `超长正文被截断并补省略号`() {
        val long = "字".repeat(FavoriteSend.MAX_LENGTH + 100)
        val out = FavoriteSend.body(long)
        assertTrue(out.length <= FavoriteSend.MAX_LENGTH + 1)
        assertTrue(out.endsWith("…"))
    }

    @Test
    fun `没超长时原样保留`() {
        val text = "字".repeat(100)
        assertEquals(text, FavoriteSend.body(text))
    }

    @Test
    fun `引用块抬头是发送者块内写引用收藏`() {
        val quote = FavoriteSend.quote(favorite("今天好累"))
        assertEquals("小圆", quote.sender)
        assertEquals("引用收藏", quote.content)
    }

    @Test
    fun `发送者为空时引用块抬头退回收藏二字`() {
        val quote = FavoriteSend.quote(favorite("今天好累", sender = "  "))
        assertEquals("收藏", quote.sender)
    }

    @Test
    fun `引用块带收藏时间但不指向原消息`() {
        val quote = FavoriteSend.quote(favorite("今天好累", savedAt = 1_700_000_000_000L))
        assertEquals(1_700_000_000_000L, quote.time)
        assertEquals(0L, quote.messageId)
    }
}
