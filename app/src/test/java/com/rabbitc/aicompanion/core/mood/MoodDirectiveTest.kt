package com.rabbitc.aicompanion.core.mood

import com.rabbitc.aicompanion.core.relation.RelationDirective
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MoodDirectiveTest {

    @Test
    fun `解析情绪哨兵并从正文剥离`() {
        val raw = "我知道了。\n<<MOOD:v=-0.6,a=0.7,cause=对方,why=我觉得她根本不在乎我>>"
        val (body, directive) = MoodDirective.parseAndStrip(raw)
        assertEquals("我知道了。", body.trim())
        assertEquals(-0.6, directive!!.v, 0.0001)
        assertEquals(0.7, directive.a, 0.0001)
        assertEquals("对方", directive.cause)
        assertEquals("我觉得她根本不在乎我", directive.why)
    }

    @Test
    fun `坏哨兵照样剥掉不留事故`() {
        val raw = "正文<<MOOD:坏掉了>>后面"
        val (body, directive) = MoodDirective.parseAndStrip(raw)
        assertNull(directive)
        assertFalse(body.contains("MOOD"))
    }

    @Test
    fun `关系解析顺手剥掉情绪与连发协议`() {
        val raw = "你好<<MOOD:v=0.3,a=0.4,why=挺开心>>\n<<SPLIT>>\n补一句<<REL:delta=2>>"
        val (body, rel) = RelationDirective.parseAndStrip(raw)
        assertEquals(2, rel?.delta)
        assertFalse(body.contains("MOOD"))
        assertFalse(body.contains("SPLIT"))
        assertFalse(body.contains("REL"))
    }

    @Test
    fun `连发最多两条且第二条不超过四十字`() {
        val raw = "第一条<<SPLIT>>" + "很长".repeat(50)
        val parts = MoodDirective.splitReply(raw, splitEnabled = true, secondLimit = 40)
        assertEquals(2, parts.size)
        assertEquals(40, parts[1].length)
        assertEquals(1, MoodDirective.splitReply(raw, splitEnabled = false).size)
    }

    @Test
    fun `沉默消息有占位不为空`() {
        val note = MoodDirective.silenceNote(MoodDirective.silence("她还没缓过来"))
        assertEquals("她还没缓过来", note)
        assertEquals("她现在不想说话", MoodDirective.silenceNote(MoodDirective.silence()))
        assertNull(MoodDirective.silenceNote("普通回复"))
        assertTrue(MoodDirective.stripAll(MoodDirective.silence()).isBlank())
    }
}
