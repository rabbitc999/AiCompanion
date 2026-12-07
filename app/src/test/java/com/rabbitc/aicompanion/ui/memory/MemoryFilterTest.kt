package com.rabbitc.aicompanion.ui.memory

import com.rabbitc.aicompanion.core.data.db.MemoryEntity
import org.junit.Assert.assertEquals
import org.junit.Test

/** 记忆页筛选：分页 + 内容 + 可信度三者叠加。 */
class MemoryFilterTest {

    private fun memory(
        id: Long,
        content: String,
        confidence: Double,
        confirmed: Boolean = true,
        enabled: Boolean = true,
    ) = MemoryEntity(
        id = id,
        companionId = 1,
        content = content,
        category = "偏好",
        confidence = confidence,
        confirmed = confirmed,
        enabled = enabled,
    )

    private val all = listOf(
        memory(1, "喜欢喝美式咖啡", 0.95),
        memory(2, "不喜欢太甜的饮料", 0.70),
        memory(3, "周末常去爬山", 0.90, confirmed = false, enabled = false),
        memory(4, "咖啡因不耐受", 0.60, enabled = false),
        memory(5, "可能喜欢下雨天", 0.50, confirmed = false, enabled = false),
    )

    @Test
    fun `query filters content case insensitively`() {
        val shown = MemoryViewModel.filter(all, MemoryViewModel.TAB_ENABLED, query = "咖啡")
        assertEquals(listOf(1L), shown.map { it.id })
    }

    @Test
    fun `confidence filter splits at the reliable threshold`() {
        val high = MemoryViewModel.filter(
            all, MemoryViewModel.TAB_ENABLED, query = "", confidence = MemoryViewModel.CONFIDENCE_HIGH,
        )
        assertEquals(listOf(1L), high.map { it.id })
        val low = MemoryViewModel.filter(
            all, MemoryViewModel.TAB_DISABLED, query = "", confidence = MemoryViewModel.CONFIDENCE_LOW,
        )
        assertEquals(listOf(4L), low.map { it.id })
    }

    @Test
    fun `tab query and confidence combine`() {
        val shown = MemoryViewModel.filter(
            all,
            MemoryViewModel.TAB_DISABLED,
            query = "咖啡",
            confidence = MemoryViewModel.CONFIDENCE_HIGH,
        )
        assertEquals(emptyList<Long>(), shown.map { it.id })
    }

    @Test
    fun `confidence filter uses the ninety percent boundary`() {
        val boundary = listOf(
            memory(10, "刚好九成", 0.90),
            memory(11, "差一点", 0.899),
        )
        val high = MemoryViewModel.filter(
            boundary, MemoryViewModel.TAB_ENABLED, confidence = MemoryViewModel.CONFIDENCE_HIGH,
        )
        assertEquals(listOf(10L), high.map { it.id })
        val low = MemoryViewModel.filter(
            boundary, MemoryViewModel.TAB_ENABLED, confidence = MemoryViewModel.CONFIDENCE_LOW,
        )
        assertEquals(listOf(11L), low.map { it.id })
    }

    @Test
    fun `pending tab still hides unreliable candidates`() {
        val pending = MemoryViewModel.filter(all, MemoryViewModel.TAB_PENDING)
        assertEquals(listOf(3L), pending.map { it.id })
    }
}
