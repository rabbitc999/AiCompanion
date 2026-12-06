package com.rabbitc.aicompanion.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 气泡文本的空行口径。
 *
 * AI 回复里夹着关系哨兵和 SVG 围栏，剥离后常留下 3 个以上换行；显示时必须压成一个空行，
 * 否则气泡中间会出现一大块空白（截图中出现过）。
 */
class RichContentTest {

    @Test
    fun `normalize collapses repeated blank lines into one`() {
        val raw = "第一段\n\n\n\n第二段\n   \n\n第三段\n\n"
        assertEquals("第一段\n\n第二段\n\n第三段", RichContent.normalize(raw))
    }

    @Test
    fun `normalize keeps a single paragraph gap`() {
        assertEquals("第一段\n\n第二段", RichContent.normalize("第一段\n\n第二段"))
    }

    @Test
    fun `parse removes svg block and collapses the leftover gap`() {
        val raw = "画好了\n\n```svg\n<svg viewBox=\"0 0 10 10\"></svg>\n```\n\n\n就是这样"
        val parsed = RichContent.parse(raw)

        assertEquals("画好了\n\n就是这样", parsed.text)
        assertEquals(1, parsed.blocks.size)
        assertEquals("svg", parsed.blocks.first().lang)
    }
}
