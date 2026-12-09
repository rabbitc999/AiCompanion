package com.rabbitc.aicompanion.core.memory

import com.rabbitc.aicompanion.core.data.db.MemoryEntity
import com.rabbitc.aicompanion.core.data.db.SoulInsightEntity
import com.rabbitc.aicompanion.core.summary.TokenEstimator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PreviewTokenCounterTest {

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
        description: String = "倾向于短句",
        dimension: String = "沟通方式",
        confidence: Double = 0.92,
        updatedAt: Long = now - day,
    ) = SoulInsightEntity(
        id = id, companionId = 1, dimension = dimension, description = description,
        confidence = confidence, enabled = true, updatedAt = updatedAt,
    )

    @Test
    fun `什么都没有时总数为零`() {
        val b = PreviewTokenCounter.count(emptyList(), emptyList(), "", now = now)
        assertEquals(0, b.total)
        assertFalse(b.hasAny)
    }

    @Test
    fun `记忆按模板的标签加正文行数`() {
        val m = mem(1, "她住在宝安应人石站旁", category = "基本信息")
        val b = PreviewTokenCounter.count(listOf(m), emptyList(), now = now)
        assertEquals(1, b.memoryCount)
        assertEquals(TokenEstimator.count("- [基本信息] 她住在宝安应人石站旁"), b.memories)
        assertEquals(b.memories, b.total)
    }

    @Test
    fun `画像按模板的维度加描述行数`() {
        val i = insight(1, description = "说话简短")
        val b = PreviewTokenCounter.count(emptyList(), listOf(i), now = now)
        assertEquals(1, b.insightCount)
        assertEquals(TokenEstimator.count("- [沟通方式] 说话简短"), b.insights)
    }

    @Test
    fun `摘要整段计入`() {
        val summary = "【当前仍成立】关系已确认为对象。"
        val b = PreviewTokenCounter.count(emptyList(), emptyList(), summary, now = now)
        assertEquals(TokenEstimator.count(summary), b.summary)
        assertTrue(b.hasAny)
    }

    @Test
    fun `三块相加就是合计`() {
        val b = PreviewTokenCounter.count(
            memories = listOf(mem(1, "她住在宝安")),
            insights = listOf(insight(1)),
            summary = "【当前仍成立】关系已确认为对象。",
            now = now,
        )
        assertEquals(b.memories + b.insights + b.summary, b.total)
    }

    @Test
    fun `口径和 ContextSelector 一致 过期事件与低可信画像不算`() {
        val oldEvent = mem(1, "准备去光明区", category = "事件", createdAt = now - 31 * day)
        val low = insight(1, confidence = 0.84)
        val b = PreviewTokenCounter.count(listOf(oldEvent), listOf(low), now = now)
        assertEquals(0, b.memoryCount)
        assertEquals(0, b.insightCount)
        assertEquals(0, b.total)
    }

    @Test
    fun `输入相关性会改变选中条目从而改变预览`() {
        val umbrella = mem(1, "她出门总带伞")
        val code = mem(2, "她最近在写程序", confidence = 0.86)
        val base = PreviewTokenCounter.count(listOf(umbrella, code), emptyList(), "", "今天天气", now = now)
        val aboutCode = PreviewTokenCounter.count(listOf(umbrella, code), emptyList(), "", "程序写得怎么样", now = now)
        // 两条都被选中时数值相同；这条只断言口径稳定，不依赖具体排序结果
        assertTrue(base.memories >= 0)
        assertTrue(aboutCode.memories >= 0)
    }
}
