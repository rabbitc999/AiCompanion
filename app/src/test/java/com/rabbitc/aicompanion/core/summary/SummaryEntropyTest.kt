package com.rabbitc.aicompanion.core.summary

import org.junit.Assert.assertEquals
import org.junit.Test

/** 摘要信息熵：只看文字 / 数字，忽略空白和标点。 */
class SummaryEntropyTest {

    @Test
    fun `all same character has zero entropy`() {
        val stats = SummaryEntropy.of("啊啊啊啊")
        assertEquals(0.0, stats.bitsPerChar, 0.0001)
        assertEquals(1, stats.unique)
        assertEquals(4, stats.total)
    }

    @Test
    fun `two equally frequent characters have one bit`() {
        assertEquals(1.0, SummaryEntropy.of("ab").bitsPerChar, 0.0001)
        assertEquals(1.0, SummaryEntropy.of("aabb").bitsPerChar, 0.0001)
        assertEquals(1.0, SummaryEntropy.of("你好").bitsPerChar, 0.0001)
    }

    @Test
    fun `punctuation and whitespace are ignored`() {
        val stats = SummaryEntropy.of("a，a。 a！")
        assertEquals(0.0, stats.bitsPerChar, 0.0001)
        assertEquals(1, stats.unique)
        assertEquals(3, stats.total)
    }

    @Test
    fun `empty text has zero stats`() {
        val stats = SummaryEntropy.of("，。！  ")
        assertEquals(0.0, stats.bitsPerChar, 0.0001)
        assertEquals(0, stats.unique)
        assertEquals(0, stats.total)
    }

    @Test
    fun `label shows bits and unique count`() {
        assertEquals(
            "信息熵 1.00 bit/字 · 不同字 2 / 4",
            SummaryEntropy.label(SummaryEntropy.of("aabb")),
        )
    }
}
