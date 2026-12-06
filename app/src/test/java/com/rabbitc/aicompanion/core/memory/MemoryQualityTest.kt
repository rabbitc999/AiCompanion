package com.rabbitc.aicompanion.core.memory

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
    fun `threshold is inclusive`() {
        assertFalse(MemoryExtractor.isReliable(0.849))
        assertFalse(MemoryExtractor.isReliable(0.0))
        assertTrue(MemoryExtractor.isReliable(0.85))
        assertTrue(MemoryExtractor.isReliable(1.0))
    }
}
