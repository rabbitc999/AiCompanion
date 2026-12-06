package com.rabbitc.aicompanion.core.local

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 思考块过滤的回归测试。
 *
 * 这几个断言是拿真机日志反推出来的：Qwen3 会先吐一整段 `think` 再回答，
 * 过滤器一旦失效，用户就会在气泡里看到原始标记（曾经真的发生过，
 * 因为源码里的标签常量被写坏成 `" thinking"`，`indexOf` 永远匹配不上）。
 *
 * 注意标签用字符串拼接构造，不要写成字面量——历史上正是字面量被工具链吃掉了 `<`。
 */
class ChatMlPromptTest {

    private val opener = "<" + "think" + ">"
    private val closer = "<" + "/think" + ">"

    @Test
    fun `stripThinking 去掉整段思考`() {
        val raw = "$opener\n\n$closer\n\n（轻笑）你在啊。"
        assertEquals("（轻笑）你在啊。", ChatMlPrompt.stripThinking(raw))
    }

    @Test
    fun `stripThinking 处理多段思考`() {
        val raw = "$opener\n第一段\n$closer\n台词一 $opener\n第二段\n$closer\n台词二"
        val out = ChatMlPrompt.stripThinking(raw)
        assertFalse(out.contains(opener))
        assertFalse(out.contains(closer))
        assertTrue(out.contains("台词一"))
        assertTrue(out.contains("台词二"))
    }

    @Test
    fun `stripThinking 对没有思考块的文本原样返回`() {
        assertEquals("普通回复", ChatMlPrompt.stripThinking("普通回复"))
    }

    @Test
    fun `流式过滤吃掉开头的思考块`() {
        val filter = ThinkingStreamFilter()
        // 模拟逐 token 到达：标签被切成好几块
        val out = StringBuilder()
        for (piece in listOf("<", "thi", "nk" + ">", "\n好的", "，我想想", closer, "\n（点头）嗯。")) {
            out.append(filter.accept(piece))
        }
        out.append(filter.flush())
        assertEquals("（点头）嗯。", out.toString().trim())
    }

    @Test
    fun `流式过滤对普通回复不做任何截断`() {
        val filter = ThinkingStreamFilter()
        val out = StringBuilder()
        for (piece in listOf("你", "好", "呀")) {
            out.append(filter.accept(piece))
        }
        assertEquals("你好呀", out.toString())
        assertEquals("", filter.flush())
    }

    @Test
    fun `流式过滤在思考块未闭合时整段丢弃`() {
        val filter = ThinkingStreamFilter()
        assertTrue(filter.accept("$opener\n想了很久还没说完").isEmpty())
        assertEquals("", filter.flush())
    }

    @Test
    fun `ChatML 渲染带 system 时补 no_think`() {
        val prompt = ChatMlPrompt.render(
            listOf(
                com.rabbitc.aicompanion.core.ai.ChatMessage(role = "system", content = "你是小满"),
                com.rabbitc.aicompanion.core.ai.ChatMessage(role = "user", content = "在吗"),
            )
        )
        assertTrue(prompt.contains("/no_think"))
        assertTrue(prompt.contains("你是小满 /no_think"))
        // 末尾必须预填一个「空的思考块」：这是关掉思考最有效的手段，
        // 0.6B 对 /no_think 软开关基本不听话（实测 230 token 里 200 个是思考）
        assertTrue(prompt.endsWith("assistant\n$opener\n\n$closer\n\n"))
    }
}
