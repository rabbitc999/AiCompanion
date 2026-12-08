package com.rabbitc.aicompanion.core.reply

import com.rabbitc.aicompanion.core.relation.RelationKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** JSON Output 解析：正文、图片数组、文件数组、关系 / 情绪字段，以及旧协议回退。 */
class ChatReplyTest {

    @Test
    fun `parses text image file relation and mood`() {
        val raw = """
            {
              "text": "看这张图",
              "image": [{"type": "svg", "content": "<svg viewBox=\"0 0 10 10\"></svg>"}],
              "file": [{"name": "笔记.md", "content": "# 标题"}],
              "relation": {"kind": "BRO", "delta": 3, "reason": "挺够意思"},
              "mood": {"v": -0.6, "a": 0.7, "cause": "对方", "why": "我觉得她不在乎"}
            }
        """.trimIndent()

        val reply = ChatReply.parse(raw)

        assertEquals("看这张图", reply.text)
        assertEquals(1, reply.images.size)
        assertEquals("svg", reply.images[0].type)
        assertTrue(reply.displayText.contains("```svg"))
        assertEquals("笔记.md", reply.files[0].name)
        assertEquals(RelationKind.BRO, reply.relation?.kind)
        assertEquals(3, reply.relation?.delta)
        assertEquals(-0.6, reply.mood?.v ?: 0.0, 0.001)
    }

    @Test
    fun `image content already fenced is not double wrapped`() {
        val reply = ChatReply.parse(
            """{"text":"图","image":[{"type":"svg","content":"```svg\n<svg/>\n```"}]}""",
        )
        assertEquals("图\n\n```svg\n<svg/>\n```", reply.displayText)
    }

    @Test
    fun `unknown image type is ignored`() {
        val reply = ChatReply.parse(
            """{"text":"图","image":[{"type":"mermaid","content":"graph TD"}]}""",
        )
        assertTrue(reply.images.isEmpty())
        assertEquals("图", reply.displayText)
    }

    @Test
    fun `bare image object is treated as an image not text`() {
        val reply = ChatReply.parse(
            """{"type":"svg","content":"<svg viewBox=\"0 0 10 10\"></svg>"}""",
        )
        assertEquals("", reply.text)
        assertEquals(1, reply.images.size)
        assertEquals("svg", reply.images[0].type)
        assertTrue(reply.displayText.startsWith("```svg"))
        assertFalse(reply.displayText.startsWith("{"))
    }

    @Test
    fun `bare image array uses its first image`() {
        val reply = ChatReply.parse(
            """[{"type":"html","content":"<div>卡片</div>"}]""",
        )
        assertEquals(1, reply.images.size)
        assertEquals("html", reply.images[0].type)
        assertTrue(reply.displayText.contains("<div>"))
    }

    @Test
    fun `stream preview hides bare image json`() {
        assertEquals(
            "",
            ChatReply.streamPreview("""{"type":"svg","content":"<svg></svg>"}"""),
        )
    }

    @Test
    fun `fenced json and surrounding prose are tolerated`() {
        val raw = "好的，这是 json：\n```json\n{\"text\":\"收到\",\"second\":\"早点睡\"}\n```"
        val reply = ChatReply.parse(raw)
        assertEquals("收到", reply.text)
        assertEquals("早点睡", reply.second)
    }

    @Test
    fun `truncated json still salvages text`() {
        val reply = ChatReply.parse("""{"text": "还没说完""")
        assertEquals("还没说完", reply.text)
        assertEquals("还没说完", ChatReply.streamPreview("""{"text": "还没说完"""))
    }

    @Test
    fun `stream preview hides json shell`() {
        assertEquals("", ChatReply.streamPreview("""{"te"""))
        assertEquals("你好", ChatReply.streamPreview("""{"text":"你好"""))
    }

    @Test
    fun `legacy sentinels still parse for old messages`() {
        val raw = "我在呢。\n<<REL:kind=BRO,delta=2,reason=够意思>>\n" +
            "<<MOOD:v=-0.2,a=0.5,cause=对方,why=有点心疼>>"
        val reply = ChatReply.parse(raw)

        assertEquals("我在呢。", reply.text)
        assertEquals(RelationKind.BRO, reply.relation?.kind)
        assertEquals(-0.2, reply.mood?.v ?: 0.0, 0.001)
        assertFalse(reply.displayText.contains("<<REL"))
    }

    @Test
    fun `markers inside json text are stripped`() {
        val reply = ChatReply.parse(
            """{"text":"正文<<REL:delta=2>><<MOOD:v=0.1,a=0.2,why=还行>>"}""",
        )
        assertEquals("正文", reply.text)
        assertNull(reply.relation)
        assertNull(reply.mood)
    }

    @Test
    fun `silent flag means read without bubble`() {
        val reply = ChatReply.parse("""{"silent":true,"text":""}""")
        assertTrue(reply.silent)
        assertEquals("", reply.displayText)
    }

    @Test
    fun `legacy silence marker still means silent`() {
        val reply = ChatReply.parse("[[SILENCE]]|她现在不想说话")
        assertTrue(reply.silent)
        assertEquals("", reply.displayText)
    }

    @Test
    fun `plain text without json falls back`() {
        val reply = ChatReply.parse("就是普通的一句话。")
        assertEquals("就是普通的一句话。", reply.text)
        assertTrue(reply.images.isEmpty())
        assertTrue(reply.files.isEmpty())
    }

    @Test
    fun `bare file object becomes an attachment not raw chat text`() {
        // 模型漏掉 text/file 外壳，直接吐文件对象：以前整段 JSON 会摊在气泡里
        val raw = """{"name":"积分推导.md","content":"# 计算\n\int_0^1 \ln x\,dx"}"""
        val reply = ChatReply.parse(raw)

        assertEquals("", reply.text)
        assertEquals(1, reply.files.size)
        assertEquals("积分推导.md", reply.files[0].name)
        assertTrue(reply.files[0].content.startsWith("# 计算\n"))
        assertTrue(reply.files[0].content.contains("""\int_0^1"""))
        assertFalse(reply.displayText.startsWith("{"))
    }

    @Test
    fun `bare file array uses its first file`() {
        val reply = ChatReply.parse("""[{"name":"笔记.md","content":"# 笔记"}]""")
        assertEquals(1, reply.files.size)
        assertEquals("笔记.md", reply.files[0].name)
        assertEquals("", reply.text)
    }

    @Test
    fun `stream preview hides bare file json`() {
        assertEquals("", ChatReply.streamPreview("""{"name":"a.md","content":"# 标题"}"""))
        assertEquals("", ChatReply.streamPreview("""{"name":"a.md","content":"# 标"""))
    }

    @Test
    fun `full json with illegal latex escapes still yields text and file`() {
        // \i / \l / \, 都不是合法 JSON 转义，严格解析会整条失败并丢掉 file 数组
        val raw = """{"text":"写成文档了","file":[{"name":"推导.md","content":"\int_0^1 x\,dx = 1/2"}]}"""
        val reply = ChatReply.parse(raw)

        assertEquals("写成文档了", reply.text)
        assertEquals(1, reply.files.size)
        assertTrue(reply.files[0].content.contains("""\int_0^1"""))
        assertTrue(reply.files[0].content.contains("""\,dx"""))
    }

    @Test
    fun `unrecognized json object is not dumped as chat text`() {
        assertEquals("", ChatReply.parse("""{"foo":"bar"}""").text)
        assertEquals("", ChatReply.parse("""{"other":1}""").displayText)
    }

    @Test
    fun `reported payload keeps the original markdown as file content`() {
        // 用户实拍的那条输出：合法 JSON，但只有裸的 name/content 对象
        val raw = """{"name":"积分推导.md","content":"# 计算 ∫₀¹ ln x · ln(1−x) dx\n\n## 一、展开 ln(1−x)\n\n\\ln(1-x) = -\\sum_{n=1}^{\\infty} \\frac{x^n}{n}\n\n结论一致。"}"""
        val reply = ChatReply.parse(raw)

        assertEquals("", reply.text)
        assertEquals(1, reply.files.size)
        assertEquals("积分推导.md", reply.files[0].name)
        val md = reply.files[0].content
        assertTrue(md.startsWith("# 计算 ∫₀¹"))
        assertTrue(md.contains("\n\n## 一、展开 ln(1−x)"))
        assertTrue(md.contains("""\ln(1-x)"""))       // 双反斜杠还原成单个
        assertFalse(md.contains("""\\ln"""))          // 不该残留 JSON 转义
        assertFalse(reply.displayText.contains("\"name\""))
    }
}
