package com.rabbitc.aicompanion.core.memory

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 长期记忆的可信度门槛。
 *
 * 低于 85% 的候选直接丢掉：待确认列表不能被模型的中等把握猜测刷满。
 */
class MemoryQualityTest {

    @Test
    fun `medium confidence candidates survive parsing for repeat accumulation`() {
        val parsed = MemoryExtractor.parse(
            """[{"content":"她最近常熬夜写代码","category":"偏好","confidence":0.7}]""",
        )
        assertEquals(1, parsed.size)
        assertEquals(0.7, parsed.first().confidence, 0.0)
    }

    @Test
    fun `threshold is inclusive`() {
        assertFalse(MemoryExtractor.isReliable(0.849))
        assertFalse(MemoryExtractor.isReliable(0.0))
        assertTrue(MemoryExtractor.isReliable(0.85))
        assertTrue(MemoryExtractor.isReliable(1.0))
    }
}
