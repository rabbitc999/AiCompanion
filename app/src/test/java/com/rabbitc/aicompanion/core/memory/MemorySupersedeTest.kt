package com.rabbitc.aicompanion.core.memory

import com.rabbitc.aicompanion.core.data.db.MemoryEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 记忆取代判定：改口时旧条目要失效，避免新旧相反说法同时进 prompt。 */
class MemorySupersedeTest {

    private fun mem(id: Long, content: String, supersededBy: Long = 0) = MemoryEntity(
        id = id, companionId = 1, content = content, confirmed = true, enabled = true,
        supersededBy = supersededBy,
    )

    @Test
    fun `rename supersedes the old form`() {
        val old = listOf(
            mem(3, "她喜欢被叫妹妹"),
            mem(7, "她住在宝安应人石站附近"),
        )
        val id = MemorySupersede.resolve("她改叫糖果，不要再叫妹妹了", old)
        assertEquals(3L, id)
    }

    @Test
    fun `line correction supersedes the wrong line`() {
        val old = listOf(
            mem(5, "去增城广场要坐13号线"),
            mem(9, "她常熬夜写代码"),
        )
        val id = MemorySupersede.resolve("刚才说错，其实是6号线换乘到增城广场", old)
        assertEquals(5L, id)
    }

    @Test
    fun `no revision marker means no supersede`() {
        val old = listOf(mem(3, "她喜欢被叫妹妹"))
        // 没有改口信号，即使主题重合也不取代——宁可漏判不误判
        assertEquals(0L, MemorySupersede.resolve("她喜欢被叫妹妹", old))
        assertEquals(0L, MemorySupersede.resolve("她今天心情不错", old))
    }

    @Test
    fun `already superseded entries are ignored`() {
        val old = listOf(mem(3, "她喜欢被叫妹妹", supersededBy = 11))
        assertEquals(0L, MemorySupersede.resolve("她改叫糖果，不要再叫妹妹了", old))
    }

    @Test
    fun `conflicts helper matches same topic with revision`() {
        assertTrue(MemorySupersede.conflicts("别叫妹妹了，改叫糖果", "她喜欢被叫妹妹"))
        assertFalse(MemorySupersede.conflicts("她喜欢被叫妹妹", "她喜欢被叫妹妹"))
        assertFalse(MemorySupersede.conflicts("她改叫糖果", "她常熬夜写代码"))
    }

    @Test
    fun `arbitrary new nickname supersedes without a hardcoded word list`() {
        val old = listOf(mem(3, "她喜欢被叫小雪"))
        assertEquals(3L, MemorySupersede.resolve("改叫阿棠，别再叫小雪了", old))
        assertEquals(0L, MemorySupersede.resolve("改叫小满，以后别叫糖糖了", old))
    }

    @Test
    fun `extract prompt carries existing memory ids for supersede`() {
        val prompt = MemoryExtractor.buildPrompt(
            recentMessages = listOf(
                com.rabbitc.aicompanion.core.data.db.MessageEntity(
                    id = 1, conversationId = 1, role = "user", content = "别叫妹妹了，改叫糖果",
                ),
            ),
            existingMemories = listOf(mem(3, "她喜欢被叫妹妹")),
        )
        assertTrue(prompt.first().content.contains("supersedesId"))
        assertTrue(prompt.first().content.contains("改口"))
        assertTrue(prompt.last().content.contains("记忆id=3"))
    }
}
