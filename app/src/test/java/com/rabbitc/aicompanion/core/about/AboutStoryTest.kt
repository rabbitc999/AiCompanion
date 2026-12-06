package com.rabbitc.aicompanion.core.about

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「作者的故事」那篇 Markdown 的解析。
 *
 * 这篇是整个包里唯一随应用发布的正文，写死在 assets 里，解析器只服务它——
 * 所以这里钉的是**它实际用到的语法**，而不是一份通用 Markdown 规范。
 */
class AboutStoryTest {

    private val md = """
        # 陪你说话的那一个

        ## 一

        第一段。

        第二段。

        - 列表一
        - 列表二

        ```text
        [长期记忆 · 已确认]
          缩进要留住
        ```

        ---

        > 小兔糖糖_OvO
    """.trimIndent()

    @Test
    fun `parses every block type this story uses`() {
        val blocks = AboutStory.parse(md)
        assertTrue(blocks[0] is AboutStory.Block.Title)
        assertEquals("陪你说话的那一个", (blocks[0] as AboutStory.Block.Title).text)

        // 小节号只有编号，没有标题名
        val heading = blocks.filterIsInstance<AboutStory.Block.Heading>()
        assertEquals(listOf("一"), heading.map { it.num })

        assertEquals(2, blocks.count { it is AboutStory.Block.Bullet })
        assertEquals(1, blocks.count { it is AboutStory.Block.Code })
        assertEquals(1, blocks.count { it is AboutStory.Block.Rule })
        assertEquals(1, blocks.count { it is AboutStory.Block.Sign })
    }

    @Test
    fun `code block keeps indentation and drops the trailing blank line`() {
        val code = AboutStory.parse(md).filterIsInstance<AboutStory.Block.Code>().single()
        assertEquals(listOf("[长期记忆 · 已确认]", "  缩进要留住"), code.lines)
    }

    @Test
    fun `preview joins the opening paragraphs and stops at the limit`() {
        val blocks = AboutStory.parse(md)
        assertEquals("第一段。第二段。", AboutStory.preview(blocks))
        assertEquals("第一段。", AboutStory.preview(blocks, maxParas = 1))
        // 没有段落时不能崩，也不能回一个 null
        assertEquals("", AboutStory.preview(listOf(AboutStory.Block.Rule)))
    }

    @Test
    fun `counts skip headings code and signature`() {
        val blocks = AboutStory.parse(md)
        // 汉字只数正文（标题 + 两段 + 两条列表）：小节号、代码块、署名都不算
        assertEquals(1, AboutStory.sectionCount(blocks))
        assertTrue("标题与正文要算进字数", AboutStory.hanziCount(blocks) > 10)
        assertFalse("代码块里的字不该算进「约多少字」", AboutStory.hanziCount(blocks) > 60)
    }

    @Test
    fun `unclosed fence does not swallow the rest of the file`() {
        val broken = "# 标题\n\n```text\n只有一行"
        val blocks = AboutStory.parse(broken)
        assertEquals(2, blocks.size)
        assertEquals(listOf("只有一行"), (blocks[1] as AboutStory.Block.Code).lines)
    }
}
