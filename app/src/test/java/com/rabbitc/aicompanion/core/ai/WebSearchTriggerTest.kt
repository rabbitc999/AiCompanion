package com.rabbitc.aicompanion.core.ai

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WebSearchTriggerTest {

    @Test
    fun `explicit web search requests trigger the search plugin hint`() {
        assertTrue(WebSearchTrigger.matches("帮我搜索一下 DeepSeek V4.1 的更新"))
        assertTrue(WebSearchTrigger.matches("帮我搜搜这个"))
        assertTrue(WebSearchTrigger.matches("你联网搜一下"))
        assertTrue(WebSearchTrigger.matches("上网搜一下今天的天气"))
    }

    @Test
    fun `local queries must not trigger web search`() {
        // 「查」字在中文里太宽泛——这些是本地导航/查询，走插件而不是联网。
        assertFalse(WebSearchTrigger.matches("查一下今天的新闻"))
        assertFalse(WebSearchTrigger.matches("你帮我查询一下子，我这个地方到光明怎么坐"))
        assertFalse(WebSearchTrigger.matches("查一下去松岗地铁站怎么走"))
    }

    @Test
    fun `normal chat does not trigger web search`() {
        assertFalse(WebSearchTrigger.matches("今天有点累，陪我聊聊"))
        assertFalse(WebSearchTrigger.matches("你还记得我上次说的那件事吗"))
        assertFalse(WebSearchTrigger.matches(""))
    }
}
