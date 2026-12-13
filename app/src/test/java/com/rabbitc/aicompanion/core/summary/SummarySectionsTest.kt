package com.rabbitc.aicompanion.core.summary

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 三段摘要的拆 / 拼：页面分段显示和分别改写都靠它，落库仍是一行。
 */
class SummarySectionsTest {

    @Test
    fun `parse splits the one-line summary into three sections`() {
        val raw = "当前仍成立：你们是对象、她住在海边。 过往：某晚一起看了日出。 核心信息点：关系稳定、约定看海"
        val parts = SummarySections.parse(raw)
        assertTrue(parts.isSegmented)
        assertEquals("你们是对象、她住在海边。", parts.current)
        assertEquals("某晚一起看了日出。", parts.past)
        assertEquals("关系稳定、约定看海", parts.core)
        assertEquals("", parts.legacy)
    }

    @Test
    fun `parse tolerates missing sections and keeps no empty label`() {
        val parts = SummarySections.parse("过往：某晚催她带伞。")
        assertTrue(parts.isSegmented)
        assertEquals("", parts.current)
        assertEquals("某晚催她带伞。", parts.past)
        assertEquals("", parts.core)
        assertEquals("过往：某晚催她带伞。", SummarySections.compose(parts.current, parts.past, parts.core))
    }

    @Test
    fun `legacy summary stays one block and is never promoted to present facts`() {
        val parts = SummarySections.parse("Ta 最近在准备考试，你们说好考完一起去看海。")
        assertFalse(parts.isSegmented)
        assertEquals("Ta 最近在准备考试，你们说好考完一起去看海。", parts.legacy)
        assertEquals("", parts.current)
    }

    @Test
    fun `compose keeps the model order and flattens manual line breaks`() {
        val composed = SummarySections.compose(
            current = " 你们是对象\n 她住在海边 ",
            past = "",
            core = "关系稳定、\t约定看海",
        )
        assertEquals(
            "当前仍成立：你们是对象 她住在海边 核心信息点：关系稳定、 约定看海",
            composed,
        )
        assertFalse(composed.contains("\n"))
        assertFalse(composed.contains("\t"))
    }

    @Test
    fun `parse then compose round-trips a full segmented summary`() {
        val raw = "当前仍成立：你们是对象。 过往：去年冬天去过北方。 核心信息点：关系稳定、北方旅行"
        val parts = SummarySections.parse(raw)
        assertEquals(raw, SummarySections.compose(parts.current, parts.past, parts.core))
    }

    @Test
    fun `blank summary yields no sections`() {
        val parts = SummarySections.parse("   ")
        assertFalse(parts.isSegmented)
        assertEquals("", SummarySections.compose(parts.current, parts.past, parts.core))
    }
}
