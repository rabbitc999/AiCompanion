package com.rabbitc.aicompanion.core.group

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 交替对检测：治理「两个机器人在打架」的结构信号。 */
class PromptOverlapTest {

    @Test
    fun `detects strict alternation of two speakers`() {
        assertEquals(1L to 2L, alternatingPair(listOf(1, 2, 1, 2, 1, 2, 1, 2), window = 4))
    }

    @Test
    fun `does not fire when a third speaker breaks the pattern`() {
        // 最近的窗口里混进了第三人，不构成纯交替
        assertNull(alternatingPair(listOf(1, 2, 1, 2, 1, 3, 1, 2), window = 4))
    }

    @Test
    fun `does not fire for consecutive same speaker`() {
        assertNull(alternatingPair(listOf(1, 1, 2, 1, 1, 2), window = 4))
    }

    @Test
    fun `does not fire without enough history`() {
        assertNull(alternatingPair(listOf(1, 2, 1), window = 4))
    }
}
