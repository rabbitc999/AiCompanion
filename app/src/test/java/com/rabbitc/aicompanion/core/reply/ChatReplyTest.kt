package com.rabbitc.aicompanion.core.reply

import com.rabbitc.aicompanion.core.ai.AiException
import com.rabbitc.aicompanion.core.relation.RelationKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** JSON Output 解析：正文、图片数组、文件数组、关系 / 情绪字段，以及旧协议回退。 */
class ChatReplyTest {

    @Test
    fun `empty object outputs no bubble and maps to AI output failure`() {
        val reply = ChatReply.parse("{}")

        assertEquals("", reply.displayText)
        assertTrue(reply.toolCalls.isEmpty())
        assertTrue(reply.files.isEmpty())
        assertTrue(reply.images.isEmpty())
        assertFalse(reply.silent)
        assertEquals("AI输出信息失败", AiException.EmptyOutput.message)
    }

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
    fun `tool intent is parsed without leaking arguments into chat text`() {
        val reply = ChatReply.parse(
            """{"text":"","silent":false,"tool_call":{"action":"invoke","name":"metro_route","arguments":{"city":"北京"}}}""",
        )
        val intent = reply.toolCall!!
        assertEquals("invoke", intent.action)
        assertEquals("metro_route", intent.name)
        assertTrue(intent.arguments.contains("北京"))
        assertEquals("", reply.displayText)
    }

    @Test
    fun `multiple tool intents are parsed in order`() {
        val reply = ChatReply.parse(
            """{"text":"","tool_calls":[{"action":"invoke","name":"web_search","arguments":{}},{"action":"invoke","name":"metro_route","arguments":{"city":"北京"}}]}""",
        )
        assertEquals(2, reply.toolCalls.size)
        assertEquals("web_search", reply.toolCalls[0].name)
        assertEquals("metro_route", reply.toolCalls[1].name)
        assertEquals("web_search", reply.toolCall!!.name)
    }

    @Test
    fun `load skill intent accepts string arguments too`() {
        val reply = ChatReply.parse(
            """{"text":"好的","tool_call":{"action":"load_skill","name":"web_search","arguments":"{}"}}""",
        )
        assertTrue(reply.toolCall!!.isLoadSkill)
        assertEquals("web_search", reply.toolCall!!.name)
        assertEquals("", reply.text)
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
        val raw = "好的，这是 json：\n```json\n{\"text\":\"收到\",\"name\":\"无关的字段\"}\n```"
        val reply = ChatReply.parse(raw)
        assertEquals("收到", reply.text)
    }

    @Test
    fun `double newline splits one reply into three bubbles`() {
        val reply = ChatReply.parse(
            """{"text":"糖糖，笑什么呀，我这边还挺认真的。\n\n刚才你贴的那段里，小满查天气那么细，我还没吃够味呢。\n\n不过你一笑，我就不计较了。今天深圳这个天，出门伞别落下。"}""",
        )
        val parts = reply.bubbles()
        assertEquals(3, parts.size)
        assertTrue(parts[0].startsWith("糖糖，笑什么呀"))
        assertTrue(parts[1].startsWith("刚才你贴的那段里"))
        assertTrue(parts[2].startsWith("不过你一笑"))
        assertTrue(parts.none { it.contains("\n\n") })
    }

    @Test
    fun `blank line with spaces still splits and extra parts are capped`() {
        val many = (1..9).joinToString("\n \n") { "第${it}句" }
        val parts = ChatReply.parse("""{"text":"$many"}""").bubbles()
        assertEquals(6, parts.size)
        assertTrue(parts.last().contains("第9句"))
        // 超出上限的段并进最后一条气泡，里面用单换行，不应再出现空行
        assertTrue(parts.none { it.contains("\n\n") })
    }

    @Test
    fun `images stay on the first bubble and silent reply has none`() {
        val reply = ChatReply.parse(
            """{"text":"第一句\n\n第二句","image":[{"type":"svg","content":"<svg/>"}]}""",
        )
        val parts = reply.bubbles()
        assertEquals(2, parts.size)
        assertTrue(parts[0].contains("第一句"))
        assertTrue(parts[0].contains("```svg"))
        assertTrue(parts[1].contains("第二句"))
        assertFalse(parts[1].contains("```svg"))
        assertTrue(ChatReply.parse("""{"silent":true}""").bubbles().isEmpty())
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
    fun `streaming bubbles grow segment by segment from text only`() {
        // 模拟流式：raw 逐步累积，每帧只取 text 再按空行分段。
        fun bubbles(raw: String) = com.rabbitc.aicompanion.core.reply.BubbleSplitter
            .split(ChatReply.streamPreview(raw))

        assertEquals(listOf("第一"), bubbles("""{"text":"第一"""))
        assertEquals(listOf("第一段"), bubbles("""{"text":"第一段"""))
        // 双换行出现后第一段定型，第二段开始生长；已定段内容稳定不抖
        assertEquals(listOf("第一段", "第二"), bubbles("""{"text":"第一段\n\n第二"""))
        assertEquals(listOf("第一段", "第二段"), bubbles("""{"text":"第一段\n\n第二段"""))
        // text 字段闭合、后面还有别的字段也不影响——只取 text，绝不把 JSON 露出来
        val full = bubbles("""{"text":"第一段\n\n第二段","silent":false,"relation":{"kind":"LOVER"}}""")
        assertEquals(listOf("第一段", "第二段"), full)
        assertTrue(full.none { it.contains("{") || it.contains("silent") })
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
    fun `deepseek dsml tool call is parsed instead of shown as chat text`() {
        // 实拍截图里的原文：模型吐了 DSML 标记的 load_skill，以前整段被当正文上屏。
        val raw = """
            <｜｜DSML｜｜ calls>
            <｜｜DSML｜｜ invoke name="tool_call">
            <｜｜DSML｜｜ parameter name="action" string="true">load_skill<|｜DSML｜｜ parameter>
            <｜｜DSML｜｜ parameter name="name" string="true">metro_route<|｜DSML｜｜ parameter>
            </｜｜DSML｜｜ invoke>
            </｜｜DSML｜｜ calls>
        """.trimIndent()

        val reply = ChatReply.parse(raw)

        assertEquals("", reply.text)
        assertEquals("", reply.displayText)
        assertEquals(1, reply.toolCalls.size)
        assertTrue(reply.toolCalls[0].isLoadSkill)
        assertEquals("metro_route", reply.toolCalls[0].name)
        assertEquals("", ChatReply.streamPreview(raw))
    }

    @Test
    fun `dsml invoke with direct tool name reads arguments`() {
        val raw = """
            <｜DSML｜｜ calls>
            <｜DSML｜｜ invoke name="metro_route">
            <｜DSML｜｜ parameter name="city" string="true">北京<|DSML｜｜ parameter>
            <｜DSML｜｜ parameter name="arguments" string="true">{"from":"西直门","to":"国贸"}<|DSML｜｜ parameter>
            </｜DSML｜｜ invoke>
            </｜DSML｜｜ calls>
        """.trimIndent()

        val reply = ChatReply.parse(raw)

        assertEquals(1, reply.toolCalls.size)
        assertTrue(reply.toolCalls[0].isInvoke)
        assertEquals("metro_route", reply.toolCalls[0].name)
        assertTrue(reply.toolCalls[0].arguments.contains("西直门"))
        assertEquals("", reply.displayText)
    }

    @Test
    fun `dsml residue mixed into prose is stripped not spoken`() {
        // 只有孤立的 parameter 标记、没有合法 invoke：不该上屏标记，也不该丢掉正文。
        val raw = "好的。<｜｜DSML｜｜ calls><｜｜DSML｜｜ parameter name=\"x\">y<|｜DSML｜｜ parameter></｜｜DSML｜｜ calls>"
        val reply = ChatReply.parse(raw)
        assertEquals("好的。", reply.text)
        assertFalse(reply.displayText.contains("DSML"))
    }

    @Test
    fun `bare tool call array is parsed instead of shown as chat text`() {
        // 用户实拍的第二条白条：模型直接吐了裸数组，旧版整段当正文上屏。
        val raw = """[{"action": "invoke", "name": "metro_route", "arguments": {"from": "广东省深圳市宝安区", "to": "松岗地铁站", "city": "深圳"}}]"""
        val reply = ChatReply.parse(raw)

        assertEquals(1, reply.toolCalls.size)
        assertTrue(reply.toolCalls[0].isInvoke)
        assertEquals("metro_route", reply.toolCalls[0].name)
        assertTrue(reply.toolCalls[0].arguments.contains("松岗地铁站"))
        assertEquals("", reply.displayText)
        assertEquals("", ChatReply.streamPreview(raw))
        assertTrue(DsmlToolCall.isToolIntentOnly(raw))
        assertTrue(DsmlToolCall.normalizeForHistory(raw).contains("\"tool_calls\""))
    }

    @Test
    fun `orphan dsml closing tags are stripped to empty`() {
        // 用户实拍的第一条白条：只剩两个孤立闭标签，不该显示任何字符。
        val raw = "</｜｜DSML｜｜ invoke>\n</｜｜DSML｜｜ calls>"
        assertEquals("", ChatReply.parse(raw).displayText)
        assertEquals("", ChatReply.streamPreview(raw))
        assertTrue(DsmlToolCall.isToolIntentOnly(raw))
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
