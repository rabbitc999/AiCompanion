package com.rabbitc.aicompanion.core.memory

import com.rabbitc.aicompanion.core.data.db.MemoryEntity
import com.rabbitc.aicompanion.core.data.db.SoulInsightEntity
import com.rabbitc.aicompanion.core.summary.TokenEstimator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ContextSelectorTest {

    private val now = 1_800_000_000_000L
    private val day = 24L * 3600 * 1000

    private fun mem(
        id: Long,
        content: String,
        category: String = "偏好",
        confidence: Double = 0.95,
        createdAt: Long = now - day,
    ) = MemoryEntity(
        id = id, companionId = 1, content = content, category = category,
        confidence = confidence, confirmed = true, enabled = true, createdAt = createdAt,
    )

    private fun insight(
        id: Long,
        dimension: String = "沟通方式",
        confidence: Double = 0.92,
        updatedAt: Long = now - day,
    ) = SoulInsightEntity(
        id = id, companionId = 1, dimension = dimension, description = "倾向于短句",
        confidence = confidence, enabled = true, updatedAt = updatedAt,
    )

    @Test
    fun `core facts are always kept`() {
        val core = mem(1, "她住在宝安", category = "基本信息")
        val irrelevant = mem(2, "她喜欢喝美式")
        val result = ContextSelector.select(listOf(core, irrelevant), emptyList(), "今天天气怎么样", now = now)
        assertTrue(result.memories.any { it.id == 1L })
    }

    @Test
    fun `expired event memories are not injected`() {
        val old = mem(1, "准备去光明区", category = "事件", createdAt = now - 31 * day)
        val fresh = mem(2, "准备去增城", category = "事件", createdAt = now - day)
        val result = ContextSelector.select(listOf(old, fresh), emptyList(), now = now)
        assertFalse(result.memories.any { it.id == 1L })
        assertTrue(result.memories.any { it.id == 2L })
    }

    @Test
    fun `only confident and fresh insights are injected`() {
        val low = insight(1, confidence = 0.84)
        val stale = insight(2, dimension = "近期状态", updatedAt = now - 25 * 3600 * 1000)
        val good = insight(3, dimension = "情绪表达")
        val result = ContextSelector.select(emptyList(), listOf(low, stale, good), now = now)
        assertEquals(1, result.insights.size)
        assertEquals(3L, result.insights.first().id)
    }

    @Test
    fun `related memories rank ahead of unrelated ones`() {
        val related = mem(1, "用户喜欢带伞")
        val unrelated = mem(2, "用户会写程序")
        val result = ContextSelector.select(
            listOf(unrelated, related), emptyList(),
            currentText = "今天出门要带伞吗", now = now,
        )
        assertEquals(1L, result.memories.first().id)
    }

    @Test
    fun `total tokens stay within budget`() {
        val many = (1..40).map { mem(it.toLong(), "偏好$it：${"很长的描述内容".repeat(8)}") }
        val result = ContextSelector.select(many, emptyList(), now = now, maxTokens = 200)
        val used = result.memories.sumOf { TokenEstimator.count(it.content) + 8 }
        assertTrue("实际用量 $used 应不超过 200", used <= 200)
        assertTrue(result.memories.isNotEmpty())
    }
}
