package com.rabbitc.aicompanion.core.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 朗读前洗文本：画图的 svg / html 源码不能被念出来。 */
class SpeechTextTest {

    @Test
    fun `fenced svg is stripped and text kept`() {
        val raw = "给你画了张图，看看。\n\n```svg\n<svg viewBox=\"0 0 10 10\"><path d=\"M0,0 L10,10\"/></svg>\n```"
        val plain = SpeechText.clean(raw)
        assertEquals("给你画了张图，看看。", plain)
        assertFalse(plain.contains("svg"))
        assertFalse(plain.contains("path"))
    }

    @Test
    fun `inline svg without fence is stripped`() {
        val raw = "这是示意<svg xmlns=\"http://www.w3.org/2000/svg\"><rect width=\"10\" height=\"10\"/></svg>就这样"
        val plain = SpeechText.clean(raw)
        assertFalse(plain.contains("<"))
        assertTrue(plain.contains("这是示意"))
    }

    @Test
    fun `html block is stripped`() {
        val raw = "看这个\n```html\n<html><body><div>卡片</div></body></html>\n```\n好"
        val plain = SpeechText.clean(raw)
        assertEquals("看这个\n好", plain)
    }

    @Test
    fun `image only reply has nothing to read`() {
        val raw = "```svg\n<svg><circle r=\"5\"/></svg>\n```"
        assertTrue(SpeechText.clean(raw).isBlank())
    }

    @Test
    fun `empty or whitespace message has nothing to read`() {
        assertTrue(SpeechText.clean("").isBlank())
        assertTrue(SpeechText.clean("   \n\t ").isBlank())
        // 只有围栏、没有正文，也不能念
        assertTrue(SpeechText.clean("```\n```").isBlank())
    }

    @Test
    fun `bare image json is not read and previews as image`() {
        val raw = """{"type":"html","content":"<div>卡片</div>"}"""
        assertTrue(SpeechText.clean(raw).isBlank())
        assertEquals("[图片]", SpeechText.preview(raw))
    }

    @Test
    fun `legacy bare file json reads its content not field names`() {
        val raw = """{"name":"笔记.md","content":"记得买牛奶"}"""
        assertEquals("记得买牛奶", SpeechText.clean(raw))
        assertEquals("记得买牛奶", SpeechText.preview(raw))
    }

    @Test
    fun `image plus text only reads the text part`() {
        val raw = "```svg\n<svg><rect/></svg>\n```\n\n顺手说一句，早点睡。"
        assertEquals("顺手说一句，早点睡。", SpeechText.clean(raw))
    }

    @Test
    fun `legacy sentinels are stripped`() {
        val raw = "好呀<<REL:{\"kind\":\"朋友\",\"delta\":1}>> <<MOOD:{\"v\":0.2}>> 走吧"
        val plain = SpeechText.clean(raw)
        assertFalse(plain.contains("REL"))
        assertFalse(plain.contains("MOOD"))
        assertTrue(plain.contains("好呀"))
        assertTrue(plain.contains("走吧"))
    }

    @Test
    fun `plain text is untouched`() {
        val raw = "今天有点累，想早点睡。\n明天再聊。"
        assertEquals(raw, SpeechText.clean(raw))
    }

    @Test
    fun `blank input stays blank`() {
        assertTrue(SpeechText.clean("   ").isBlank())
    }

    @Test
    fun `preview replaces image source with placeholder`() {
        val raw = "```svg\n<svg><path d=\"M0,0 L10,10\"/></svg>\n```"
        assertEquals("[图片]", SpeechText.preview(raw))
    }

    @Test
    fun `preview keeps text and marks image`() {
        val raw = "给你画了张图\n\n```svg\n<svg><circle r=\"5\"/></svg>\n```"
        assertEquals("给你画了张图 [图片]", SpeechText.preview(raw))
    }

    @Test
    fun `preview collapses newlines and truncates`() {
        val raw = "第一行\n\n第二行"
        assertEquals("第一行 第二行", SpeechText.preview(raw))
        val long = "啊".repeat(100)
        val cut = SpeechText.preview(long, 20)
        assertEquals(21, cut.length) // 20 个字 + 省略号
        assertTrue(cut.endsWith("…"))
    }

    @Test
    fun `preview of plain text is unchanged`() {
        assertEquals("在呢", SpeechText.preview("在呢"))
    }

    // ---------------------------------------------------------------- 沉默占位

    @Test
    fun `silence marker is never shown in preview`() {
        // 截图里那轮模型吐出的原文案：标记 + 说明，说明要留、标记要剥
        assertEquals("她现在不想说话", SpeechText.preview("[[SILENCE]]她现在不想说话"))
        // 客户端标准格式（带竖线）
        assertEquals("她现在不想说话", SpeechText.preview("[[SILENCE]]|她现在不想说话"))
        assertFalse(SpeechText.preview("[[SILENCE]]|她现在不想说话").contains("SILENCE"))
    }

    @Test
    fun `bare silence marker falls back to default note`() {
        assertEquals("她现在不想说话", SpeechText.preview("[[SILENCE]]"))
    }

    @Test
    fun `silence note keeps its own pronoun`() {
        assertEquals("他现在不想说话", SpeechText.preview("[[SILENCE]]|他现在不想说话"))
        assertEquals("Ta现在不想说话", SpeechText.preview("[[SILENCE]]Ta现在不想说话"))
    }

    @Test
    fun `silence marker is stripped from clean text too`() {
        assertEquals("她现在不想说话", SpeechText.clean("[[SILENCE]]|她现在不想说话"))
    }
}
