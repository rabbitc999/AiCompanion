package com.rabbitc.aicompanion.core.ai

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WebSearchTriggerTest {

    @Test
    fun `explicit search requests trigger web search`() {
        assertTrue(WebSearchTrigger.matches("帮我搜索一下 DeepSeek V4.1 的更新"))
        assertTrue(WebSearchTrigger.matches("帮我搜搜这个"))
        assertTrue(WebSearchTrigger.matches("查一下今天的新闻"))
        assertTrue(WebSearchTrigger.matches("你联网搜一下"))
    }

    @Test
    fun `normal chat does not trigger web search`() {
        assertFalse(WebSearchTrigger.matches("今天有点累，陪我聊聊"))
        assertFalse(WebSearchTrigger.matches("你还记得我上次说的那件事吗"))
        assertFalse(WebSearchTrigger.matches(""))
    }
}
