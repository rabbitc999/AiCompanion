package com.rabbitc.aicompanion.core.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CallCardsTest {

    @Test
    fun `encodes and parses call card`() {
        val card = CallCards.encode(42L, 125, 3)
        assertEquals(42L, CallCards.parse(card))
        assertEquals("2 分 5 秒 · 3 轮对话", CallCards.label(card))
    }

    @Test
    fun `ordinary message is not a call card`() {
        assertNull(CallCards.parse("今天聊得不错"))
        assertNull(CallCards.parse("[[CALL:oops]]坏数据"))
    }
}
