package com.rabbitc.aicompanion.ui.memory

import com.rabbitc.aicompanion.core.data.db.MemoryEntity
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 长期记忆页三个分页的过滤口径。
 *
 * 待确认里不能再出现低可信度候选——即使数据库里还有历史遗留，UI 也要先挡住。
 */
class MemoryFilterTest {

    private fun memory(
        content: String,
        confidence: Double,
        confirmed: Boolean = false,
        enabled: Boolean = false,
    ) = MemoryEntity(
        companionId = 1,
        content = content,
        confidence = confidence,
        confirmed = confirmed,
        enabled = enabled,
    )

    @Test
    fun `pending hides low confidence candidates`() {
        val all = listOf(
            memory("高可信", 0.9),
            memory("刚好达标", 0.85),
            memory("低可信", 0.84),
            memory("已确认", 0.95, confirmed = true, enabled = true),
        )

        val pending = MemoryViewModel.filter(all, MemoryViewModel.TAB_PENDING)

        assertEquals(2, pending.size)
        assertEquals(listOf("高可信", "刚好达标"), pending.map { it.content })
    }

    @Test
    fun `confirmed low confidence stays visible in its own tab`() {
        val all = listOf(
            memory("我确认过", 0.6, confirmed = true, enabled = true),
            memory("我停用了", 0.7, confirmed = true, enabled = false),
            memory("待确认", 0.95),
        )

        assertEquals(1, MemoryViewModel.filter(all, MemoryViewModel.TAB_ENABLED).size)
        assertEquals(1, MemoryViewModel.filter(all, MemoryViewModel.TAB_DISABLED).size)
    }
}
