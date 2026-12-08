package com.rabbitc.aicompanion.core.plugin

import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 纯 JVM 单测：RSS / Tavily 解析器，不打网络。 */
class WebSearchClientTest {

    @Test
    fun `parses bing rss items into hits`() {
        val xml = """
            <?xml version="1.0"?><rss version="2.0"><channel>
            <title>必应搜索</title>
            <item><title>DeepSeek &amp; AI</title><link>https://example.com/a</link>
            <description>第一条 &lt;摘要&gt;</description><pubDate>今天</pubDate></item>
            <item><title><![CDATA[第二条标题]]></title><link>https://example.com/b</link>
            <description>第二条摘要</description></item>
            <item><title>空链接</title><link></link><description>略</description></item>
            </channel></rss>
        """.trimIndent()
        val hits = WebSearchClient.parseBingRss(xml, 8)
        assertEquals(2, hits.size)
        assertEquals("DeepSeek & AI", hits[0].title)
        assertEquals("https://example.com/a", hits[0].url)
        assertEquals("第一条 <摘要>", hits[0].snippet)
        assertEquals("第二条标题", hits[1].title)
    }

    @Test
    fun `bing parser respects limit and handles blank input`() {
        val xml = (1..10).joinToString("") {
            "<item><title>t$it</title><link>https://e.com/$it</link><description>d</description></item>"
        }
        assertEquals(3, WebSearchClient.parseBingRss(xml, 3).size)
        assertTrue(WebSearchClient.parseBingRss("", 5).isEmpty())
    }

    @Test
    fun `parses tavily json results`() {
        val json = """
            {"query":"x","results":[
              {"title":"T1","url":"https://t.com/1","content":"摘要一","score":0.9},
              {"title":"T2","url":"https://t.com/2","content":"摘要二","score":0.8}
            ]}
        """.trimIndent()
        val hits = WebSearchClient.parseTavily(json, 5)
        assertEquals(2, hits.size)
        assertEquals("T1", hits[0].title)
        assertEquals("摘要二", hits[1].snippet)
        assertTrue(WebSearchClient.parseTavily("{ bad json", 5).isEmpty())
    }

    @Test
    fun `parses deepseek search results with summary preference`() {
        val json = """
            {"results":[
              {"title":"V4 发布","url":"https://example.com/v4","summary":"给模型读的长摘要","snippet":"短摘要","content":"正文"},
              {"title":"无摘要","url":"https://example.com/x","snippet":"短摘要二","content":"正文二"}
            ]}
        """.trimIndent()
        val hits = WebSearchClient.parseDeepSearch(json, 5)
        assertEquals(2, hits.size)
        assertEquals("给模型读的长摘要", hits[0].snippet)
        assertEquals("短摘要二", hits[1].snippet)
        assertTrue(WebSearchClient.parseDeepSearch("{\"error\":{}}", 5).isEmpty())
    }

    @Test
    fun `hasResults checks the results array`() {
        val with = """{"ok":true,"results":[{"title":"t"}]}"""
        val without = """{"ok":true,"results":[]}"""
        assertTrue(WebSearchClient.hasResults(with))
        assertFalse(WebSearchClient.hasResults(without))
        assertFalse(WebSearchClient.hasResults("not json"))
    }

    @Test
    fun `decodes xml entities in the right order`() {
        assertEquals("A & B < C", WebSearchClient.decodeXml("A &amp; B &lt; C"))
        assertEquals("it's", WebSearchClient.decodeXml("it&#39;s"))
    }
}
