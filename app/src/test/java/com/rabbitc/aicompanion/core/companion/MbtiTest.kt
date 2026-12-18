package com.rabbitc.aicompanion.core.companion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** MBTI 存储值换算：默认「无」、16 型、自定义（含 3w5 这类进阶写法）。 */
class MbtiTest {

    @Test
    fun `默认是空串算作无，不注入 prompt`() {
        assertTrue(Mbti.isNone(Mbti.NONE))
        assertTrue(Mbti.isNone(null))
        assertTrue(Mbti.isNone("   "))
        assertEquals("", Mbti.promptValue(Mbti.NONE))
        assertEquals("无", Mbti.labelOf(Mbti.NONE))
        assertEquals(Mbti.Kind.NONE, Mbti.fromKey(Mbti.NONE))
    }

    @Test
    fun `16 型大小写归一并原样显示`() {
        assertEquals("INTJ", Mbti.encode("intj"))
        assertEquals("ENFP", Mbti.encode("  enfp  "))
        assertTrue(Mbti.TYPES.contains("INTP"))
        assertEquals("INTP", Mbti.labelOf("INTP"))
        assertEquals("INTP", Mbti.promptValue("INTP"))
        assertEquals(Mbti.Kind.STANDARD, Mbti.fromKey("INTP"))
    }

    @Test
    fun `自定义支持 3w5 这类进阶写法并截断超长输入`() {
        assertEquals("CUSTOM:3w5", Mbti.encode("3w5"))
        assertEquals("CUSTOM:INTP 5w4", Mbti.encode("INTP 5w4"))
        assertEquals("3w5", Mbti.customText("CUSTOM:3w5"))
        assertEquals("3w5", Mbti.labelOf("CUSTOM:3w5"))
        assertEquals("3w5", Mbti.promptValue("CUSTOM:3w5"))
        assertTrue(Mbti.isCustom("CUSTOM:3w5"))
        assertEquals(Mbti.Kind.CUSTOM, Mbti.fromKey("CUSTOM:3w5"))

        val long = "A".repeat(Mbti.CUSTOM_MAX + 10)
        assertEquals(Mbti.CUSTOM_PREFIX + "A".repeat(Mbti.CUSTOM_MAX), Mbti.encode(long))
    }

    @Test
    fun `写无直接清空，普通字符串当自定义不吞数据`() {
        assertEquals(Mbti.NONE, Mbti.encode("无"))
        assertEquals(Mbti.NONE, Mbti.encode("  "))
        assertEquals("CUSTOM:混沌中立", Mbti.encode("混沌中立"))
        assertFalse(Mbti.isNone("CUSTOM:混沌中立"))
    }
}
