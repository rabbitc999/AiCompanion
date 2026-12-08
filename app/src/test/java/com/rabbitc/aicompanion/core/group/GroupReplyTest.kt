package com.rabbitc.aicompanion.core.group

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 群聊结构化回复的解析：这一层必须「怎么回都能吃下」，错了就是整轮中断。 */
class GroupReplyTest {

    private val names = listOf("小兔", "小兔糖糖", "Workbuddy")

    @Test
    fun `parses clean json`() {
        val r = GroupReply.parse("""{"speak": true, "text": "Workbuddy 你这方案太保守了", "next": "小兔糖糖"}""", names)
        assertTrue(r.speak)
        assertEquals("Workbuddy 你这方案太保守了", r.text)
        assertEquals("小兔糖糖", r.next)
    }

    @Test
    fun `parses json inside code fence and with chatter`() {
        val raw = "好的，这是我的回答：\n```json\n{\"speak\": true, \"text\": \"这不行\", \"next\": \"\"}\n```\n以上。"
        val r = GroupReply.parse(raw, names)
        assertTrue(r.speak)
        assertEquals("这不行", r.text)
    }

    @Test
    fun `group reply can carry multiple tool calls`() {
        val r = GroupReply.parse(
            """{"speak":true,"text":"","next":"","tool_calls":[{"action":"invoke","name":"current_location","arguments":{"refresh":true}},{"action":"load_skill","name":"metro_route"}]}""",
            names,
        )
        assertEquals(2, r.toolCalls.size)
        assertEquals("current_location", r.toolCalls[0].name)
        assertTrue(r.toolCalls[0].arguments.contains("refresh"))
        assertTrue(r.toolCalls[1].isLoadSkill)
    }

    @Test
    fun `speak false means silent`() {
        val r = GroupReply.parse("""{"speak": false, "text": "", "next": ""}""", names)
        assertFalse(r.speak)
        assertEquals("", r.text)
    }

    @Test
    fun `speak as quoted string still works`() {
        assertTrue(GroupReply.parse("""{"speak": "true", "text": "有"}""").speak)
        assertFalse(GroupReply.parse("""{"speak": "false", "text": "没有"}""").speak)
    }

    @Test
    fun `truncated output keeps generated text and counts as speaking`() {
        val r = GroupReply.parse("""{"speak": true, "text": "我觉得这件事得从另一头想""", names)
        assertTrue(r.speak)
        assertEquals("我觉得这件事得从另一头想", r.text)
    }

    @Test
    fun `text containing braces is not cut in half`() {
        val r = GroupReply.parse("""{"speak": true, "text": "他说 {a} 和 {b} 都对，但 {c} 不对", "next": ""}""")
        assertTrue(r.speak)
        assertTrue(r.text.contains("{b}"))
        assertTrue(r.text.contains("{c}"))
    }

    @Test
    fun `sentinel fallback is stripped from text`() {
        val r = GroupReply.parse("这方案我还是不同意。\n<<NEXT:小兔>>", names)
        assertTrue(r.speak)
        assertEquals("这方案我还是不同意。", r.text)
        assertEquals("小兔", r.next)
    }

    @Test
    fun `plain text is treated as speech`() {
        val r = GroupReply.parse("哈哈你这话说得，我可不同意。")
        assertTrue(r.speak)
        assertEquals("哈哈你这话说得，我可不同意。", r.text)
    }

    @Test
    fun `at symbols are removed from body`() {
        val r = GroupReply.parse("""{"speak": true, "text": "@小兔 你又在偷懒", "next": ""}""", names)
        assertEquals("小兔 你又在偷懒", r.text)
    }

    @Test
    fun `self intro prefix is stripped`() {
        val r = GroupReply.parse("""{"speak": true, "text": "我是小兔：我先说两句", "next": ""}""", names)
        assertEquals("我先说两句", r.text)
    }

    @Test
    fun `empty output is silent`() {
        assertFalse(GroupReply.parse("   ").speak)
        assertFalse(GroupReply.parse("""{"speak": true, "text": ""}""").speak)
    }

    @Test
    fun `stream preview never shows raw json`() {
        assertEquals("", GroupReply.streamPreview("{\"speak\": true"))
        assertEquals("你好啊", GroupReply.streamPreview("{\"speak\": true, \"text\": \"你好啊"))
        assertEquals("你好啊", GroupReply.streamPreview("{\"speak\": true, \"text\": \"你好啊\", \"next\": \"小"))
        // 还没开始写 JSON 时什么都不显示：宁可空一会，也别把协议露在气泡里
        assertEquals("", GroupReply.streamPreview("我觉得"))
    }

    @Test
    fun `mention parser prefers longer names`() {
        val members = listOf(
            Speaker(1, "小兔", "member", ""),
            Speaker(2, "小兔糖糖", "member", ""),
            Speaker(3, "Workbuddy", "host", ""),
        )
        assertEquals(listOf(2L, 3L), MentionParser.parse("@小兔糖糖 你怎么看，@Workbuddy", members))
        assertEquals(listOf(1L), MentionParser.parse("＠小兔 来", members))
        assertEquals(emptyList<Long>(), MentionParser.parse("没有人被点到", members))
    }

    @Test
    fun `prompt leaks are stripped from the body`() {
        val r = GroupReply.parse(
            """{"speak": true, "text": "说白了周末出门就是人挤人，图什么，（现在轮到你说话了，说完这一句，第 2 那套我不太买账。", "next": ""}""",
            names,
        )
        assertTrue(r.speak)
        assertEquals("说白了周末出门就是人挤人，图什么，", r.text)
    }

    @Test
    fun `jaccard catches near duplicates`() {
        val a = "这个想法其实挺不错的，我们可以再想想看"
        val b = "这个想法其实挺不错的，我们可以再讨论一下"
        assertTrue("similarity=${jaccardSimilarity(a, b)}", jaccardSimilarity(a, b) > 0.6)
        assertTrue(jaccardSimilarity(a, "我完全不同意你这个方案") < 0.3)
        // 标点差异不算「说了不同的话」
        assertEquals(1.0, jaccardSimilarity("好，我同意。", "好！我同意"), 0.0001)
    }
}
