package com.rabbitc.aicompanion.core.voice

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 拍照发送只认明确请求，避免通话里模型一句话就唤起相机。 */
class CameraTriggerTest {

    @Test
    fun `matches explicit look requests`() {
        assertTrue(CameraTrigger.matches("你帮我看看"))
        assertTrue(CameraTrigger.matches("帮我 看看现在桌上是什么"))
        assertTrue(CameraTrigger.matches("拍一张发给你"))
        assertTrue(CameraTrigger.matches("看我这儿"))
    }

    @Test
    fun `does not match ordinary chat`() {
        assertFalse(CameraTrigger.matches("今天天气怎么样"))
        assertFalse(CameraTrigger.matches("让我看看你的想法"))
        assertFalse(CameraTrigger.matches(""))
        assertFalse(CameraTrigger.matches("   "))
    }
}
