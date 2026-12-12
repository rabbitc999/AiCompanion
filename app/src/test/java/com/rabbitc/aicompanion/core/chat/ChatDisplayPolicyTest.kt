package com.rabbitc.aicompanion.core.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 句末标点只影响显示，原文与其它内容都不能动。纯逻辑，不碰 Android。 */
class ChatDisplayPolicyTest {

    @Test
    fun `default strips trailing punctuation`() {
        assertTrue(ChatDisplayPolicy.DEFAULT_STRIP_TRAILING_PUNCTUATION)
    }

    @Test
    fun `strips trailing marks and whitespace`() {
        assertEquals("好的", ChatDisplayPolicy.stripTrailingPunctuation("好的。"))
        assertEquals("真的吗", ChatDisplayPolicy.stripTrailingPunctuation("真的吗？！  "))
        assertEquals("hello", ChatDisplayPolicy.stripTrailingPunctuation("hello...\n"))
        assertEquals("等一下", ChatDisplayPolicy.stripTrailingPunctuation("等一下～"))
        assertEquals("", ChatDisplayPolicy.stripTrailingPunctuation("。  "))
    }

    @Test
    fun `keeps inner punctuation and code fences`() {
        assertEquals("第一，第二。第三", ChatDisplayPolicy.stripTrailingPunctuation("第一，第二。第三"))
        assertEquals(
            "用法：\n```\nval a = 1\n```",
            ChatDisplayPolicy.stripTrailingPunctuation("用法：\n```\nval a = 1\n```"),
        )
    }
}
