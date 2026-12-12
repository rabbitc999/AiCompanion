package com.rabbitc.aicompanion.core.data

import com.rabbitc.aicompanion.core.data.db.MessageEntity
import org.junit.Assert.assertEquals
import org.junit.Test

/** 锁定首屏缓存的裁剪口径：取最近 N 条、翻正序，不依赖 Android。 */
class RecentMessageCacheTest {

    private fun msg(id: Long) = MessageEntity(
        id = id,
        conversationId = 1,
        role = "user",
        content = "m$id",
        createdAt = id,
    )

    @Test
    fun `倒序输入取最近N条并翻正序`() {
        // DAO getLatest 返回最近在前：40,39,38...
        val latest = (40L downTo 1L).map(::msg)
        val kept = RecentMessageCache.keepLatest(latest, limit = 3)
        assertEquals(listOf(38L, 39L, 40L), kept.map { it.id })
    }

    @Test
    fun `不足N条时全部保留并正序`() {
        val latest = listOf(msg(3), msg(2), msg(1))
        assertEquals(listOf(1L, 2L, 3L), RecentMessageCache.keepLatest(latest, limit = 40).map { it.id })
    }

    @Test
    fun `空列表安全`() {
        assertEquals(emptyList<Long>(), RecentMessageCache.keepLatest(emptyList()).map { it.id })
    }
}
