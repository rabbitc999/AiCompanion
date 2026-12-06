package com.rabbitc.aicompanion.ui.memory

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 长期记忆页里「记忆画像」预览的拼接口径。
 *
 * 截图里出现过「。；」和截断在「并且」上的情况，这里锁住清洗规则。
 */
class MemoryPortraitTextTest {

    @Test
    fun `summary drops trailing punctuation and dangling conjunction`() {
        val summary = MemoryPortraitText.summary(
            listOf(
                "现在更倾向于直白表达想念。",
                "情绪表达较为直接外露，但也能较快缓过来，并且",
            ),
        )

        assertEquals("现在更倾向于直白表达想念；情绪表达较为直接外露，但也能较快缓过来。", summary)
    }

    @Test
    fun `summary skips blank descriptions`() {
        val summary = MemoryPortraitText.summary(listOf("第一条。", "  ", "第二条。"))

        assertEquals("第一条；第二条。", summary)
    }

    @Test
    fun `summary respects the limit`() {
        val summary = MemoryPortraitText.summary(listOf("第一条。", "第二条。", "第三条。"), limit = 2)

        assertEquals("第一条；第二条。", summary)
    }

    @Test
    fun `all blank returns empty string`() {
        assertEquals("", MemoryPortraitText.summary(listOf("", "  ")))
    }
}
