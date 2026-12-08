package com.rabbitc.aicompanion.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 消息正文的图文切分：裸图片 JSON 也要当图渲染，而不是摊源码。 */
class RichContentTest {

    @Test
    fun `bare image json becomes a renderable block`() {
        val parsed = RichContent.parse(
            """{"type":"svg","content":"<svg viewBox=\"0 0 10 10\"><circle r=\"5\"/></svg>"}""",
        )
        assertEquals("", parsed.text)
        assertEquals(1, parsed.blocks.size)
        assertEquals("svg", parsed.blocks[0].lang)
        assertTrue(parsed.blocks[0].code.contains("<svg"))
    }

    @Test
    fun `bare html image json keeps html type`() {
        val parsed = RichContent.parse(
            """{"type":"html","content":"<div>卡片</div>"}""",
        )
        assertEquals(1, parsed.blocks.size)
        assertEquals("html", parsed.blocks[0].lang)
    }

    @Test
    fun `normal fenced svg still parses`() {
        val parsed = RichContent.parse("给你画了张图\n```svg\n<svg></svg>\n```")
        assertEquals("给你画了张图", parsed.text)
        assertEquals(1, parsed.blocks.size)
    }

    @Test
    fun `legacy bare file json shows original content instead of field names`() {
        // 历史消息在修复前已把整段 JSON 存进 content，装新包不会重刷数据库
        val raw = """{"name":"积分推导.md","content":"# 计算\n\n\int_0^1 \ln x\,dx"}"""
        val parsed = RichContent.parse(raw)

        assertTrue(parsed.blocks.isEmpty())
        assertFalse(parsed.text.contains("\"name\""))
        assertTrue(parsed.text.startsWith("# 计算"))
        assertTrue(parsed.text.contains("""\int_0^1"""))
    }
}
