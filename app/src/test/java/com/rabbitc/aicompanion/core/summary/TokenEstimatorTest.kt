package com.rabbitc.aicompanion.core.summary

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Token 估算器：按 DeepSeek 官方口径（中文 0.6 / 英文 0.3 token 每字符）计数与截断。
 */
class TokenEstimatorTest {

    @Test
    fun `empty is zero and nonempty is at least one`() {
        assertEquals(0, TokenEstimator.count(""))
        assertEquals(1, TokenEstimator.count("a"))
    }

    @Test
    fun `cjk costs more per char than ascii`() {
        // 10 汉字 = 6 token；20 英文字符 = 6 token
        assertEquals(6, TokenEstimator.count("一二三四五六七八九十"))
        assertEquals(6, TokenEstimator.count("a".repeat(20)))
        // 同样 10 个字符，中文明显比英文占更多 token
        assertTrue(TokenEstimator.count("一二三四五六七八九十") > TokenEstimator.count("a".repeat(10)))
    }

    @Test
    fun `mixed text is weighted sum rounded up`() {
        // 5 汉字(3.0) + 10 英文(3.0) = 6.0 -> 6
        assertEquals(6, TokenEstimator.count("一二三四五" + "a".repeat(10)))
        // 5 汉字(3.0) + 1 英文(0.3) = 3.3 -> 4
        assertEquals(4, TokenEstimator.count("一二三四五a"))
    }

    @Test
    fun `truncate respects token budget`() {
        val text = "一二三四五六七八九十" // 每字 0.6，预算 3.0 恰好放 5 个字
        assertEquals("一二三四五", TokenEstimator.truncate(text, 3))
        assertTrue(TokenEstimator.count(TokenEstimator.truncate(text, 3)) <= 3)

        val mixed = "Ta" + "改叫糖果" // Ta=0.6, 4 汉字=2.4, 合计 3.0
        assertEquals(3, TokenEstimator.count(mixed))
        assertEquals(mixed, TokenEstimator.truncate(mixed, 3))
    }

    @Test
    fun `truncate edge cases`() {
        assertEquals("", TokenEstimator.truncate("abc", 0))
        assertEquals("", TokenEstimator.truncate("abc", -1))
        assertEquals("abc", TokenEstimator.truncate("abc", 100))
    }

    @Test
    fun `count tracks truncate budget consistently`() {
        val long = "她改叫糖果，不再叫妹妹，常去应人石站，熬夜写代码。".repeat(20)
        for (budget in listOf(1, 10, 100, 960, 1200)) {
            val cut = TokenEstimator.truncate(long, budget)
            assertTrue("budget=$budget got=${TokenEstimator.count(cut)}", TokenEstimator.count(cut) <= budget)
        }
    }
}
