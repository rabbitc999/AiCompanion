package com.rabbitc.aicompanion.core.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TextBigramsTest {

    @Test
    fun `similar texts score higher than unrelated ones`() {
        val similar = TextBigrams.jaccard("她住在宝安应人石站附近", "她住在宝安应人石站旁")
        val unrelated = TextBigrams.jaccard("她住在宝安应人石站附近", "她今天写代码到很晚")
        assertTrue("相似文本应明显高于无关文本：similar=$similar unrelated=$unrelated", similar > unrelated)
    }

    @Test
    fun `filler characters do not create fake overlap`() {
        assertTrue(TextBigrams.of("她的").isEmpty())
        assertTrue(TextBigrams.of("我的").isEmpty())
        assertEquals(0.0, TextBigrams.jaccard("她的", "我的"), 0.0)
    }

    @Test
    fun `ascii tokens survive next to cjk`() {
        val tokens = TextBigrams.of("6号线换乘")
        assertTrue(tokens.contains("号线"))
        assertTrue(tokens.contains("换乘"))
    }
}
