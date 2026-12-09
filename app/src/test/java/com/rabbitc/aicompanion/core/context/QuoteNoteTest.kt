package com.rabbitc.aicompanion.core.context

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

/** 引用块进 prompt 的纯文本形态：内容 / 发送者 / 时间 / 图片占位都要带上。 */
class QuoteNoteTest {

    @Test
    fun `renders sender time and content`() {
        val text = QuoteNote.render(
            sender = "糖糖",
            time = 1_700_000_000_000L,
            content = "我感觉你声音好好听",
            zoneId = ZoneId.of("Asia/Shanghai"),
        )
        assertTrue(text.startsWith("【引用消息 糖糖 2023-11-15 06:13】"))
        assertTrue(text.contains("我感觉你声音好好听"))
        assertTrue(text.endsWith("【引用结束】"))
    }

    @Test
    fun `keeps image marker`() {
        val text = QuoteNote.render("糖糖", 0L, "看看这个 [图片]", ZoneId.of("Asia/Shanghai"))
        assertTrue("图片占位要原样带进 prompt", text.contains("[图片]"))
        assertTrue("没有时间时只显示发送者", text.startsWith("【引用消息 糖糖】"))
    }

    @Test
    fun `empty quote content renders nothing`() {
        assertEquals("", QuoteNote.render("糖糖", 1L, "   "))
    }

    @Test
    fun `favorite quote is expanded into an explicit instruction for the model`() {
        val text = QuoteNote.render("小圆", 0L, "引用收藏")
        assertTrue("气泡上的短标签会让模型以为看不见收藏，必须展开",
            text.contains("下面紧跟着的正文就是这条收藏的具体内容"))
        assertTrue(text.contains("不要说看不到收藏"))
        assertTrue(text.startsWith("【引用消息 小圆】"))
        assertTrue(text.endsWith("【引用结束】"))
    }
}
