package com.rabbitc.aicompanion.core.prompt

import com.rabbitc.aicompanion.core.data.db.CompanionEntity
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 单聊提示词必须告诉模型：要写公式就发 .md 文件，别把 LaTeX 源码摊在正文里。
 *
 * 现场问题：正文协议禁止 Markdown，模型却把 `$$...$$` 直接写进聊天气泡，
 * 客户端只能原样显示，用户看到一堆看不懂的符号。提示词层面把公式引导到 file 数组，
 * 客户端的 md 预览页负责把公式渲染出来。
 *
 * 群聊现在也解析 file 数组（`rules_json_group.tmpl`），所以单聊 / 群聊都要把公式引到 .md 文件。
 */
class FormulaFilePromptTest {

    private companion object {
        val COMPANION = CompanionEntity(
            id = 1,
            name = "小雪",
            personalityJson = """{"styles":["温柔"]}""",
        )
    }

    private fun singlePrompt(): String = PromptAssembler.buildStableSystemPrompt(COMPANION)

    @Test
    fun `单聊提示词引导公式写进 md 文件`() {
        val p = singlePrompt()
        assertTrue("没说明公式要写成 md 文件", p.contains(".md 文件"))
        assertTrue("没说明放进 file 数组", p.contains("file 数组"))
        assertTrue("没说明客户端会渲染公式", p.contains("渲染成好看的排版"))
    }

    @Test
    fun `单聊提示词禁止正文里写裸公式`() {
        val p = singlePrompt()
        assertTrue("没禁止正文写 LaTeX 源码", p.contains("LaTeX 源码"))
    }

    @Test
    fun `群聊提示词也引导公式写进 md 文件`() {
        val p = PromptAssembler.buildGroupStablePrompt(COMPANION)
        assertTrue("群聊没说明公式要写成 md 文件", p.contains(".md 文件"))
        assertTrue("群聊没说明放进 file 数组", p.contains("file 数组"))
        assertTrue("群聊没说明客户端会渲染公式", p.contains("渲染成好看的排版"))
    }
}
