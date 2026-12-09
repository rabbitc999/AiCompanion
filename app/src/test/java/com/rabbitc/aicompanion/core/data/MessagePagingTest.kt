package com.rabbitc.aicompanion.core.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 消息懒加载口径：首屏 20、每次上滑 +30、到头不再翻。 */
class MessagePagingTest {

    @Test
    fun `first window is twenty and each step adds thirty`() {
        assertEquals(20, MessagePaging.INITIAL_LIMIT)
        assertEquals(30, MessagePaging.PAGE_STEP)
        assertEquals(50, MessagePaging.nextLimit(20))
        assertEquals(80, MessagePaging.nextLimit(50))
        assertEquals(110, MessagePaging.nextLimit(80))
    }

    @Test
    fun `has more only while older messages remain`() {
        assertTrue(MessagePaging.hasMore(total = 100, loaded = 20))
        assertTrue(MessagePaging.hasMore(total = 50, loaded = 20))
        assertFalse(MessagePaging.hasMore(total = 50, loaded = 50))
        assertFalse(MessagePaging.hasMore(total = 20, loaded = 50))
        assertFalse(MessagePaging.hasMore(total = 0, loaded = 20))
    }

    @Test
    fun `three pages cover one hundred messages`() {
        var loaded = MessagePaging.INITIAL_LIMIT
        var steps = 0
        while (MessagePaging.hasMore(100, loaded)) {
            loaded = MessagePaging.nextLimit(loaded)
            steps++
        }
        // 20 → 50 → 80 → 110，第三次覆盖全部
        assertEquals(3, steps)
        assertEquals(110, loaded)
        assertFalse(MessagePaging.hasMore(100, loaded))
    }
}
