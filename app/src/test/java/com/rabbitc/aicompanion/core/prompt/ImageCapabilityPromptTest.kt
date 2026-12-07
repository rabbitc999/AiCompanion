package com.rabbitc.aicompanion.core.prompt

import com.rabbitc.aicompanion.core.data.db.CompanionEntity
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 提示词里必须明确告诉模型「你能画图」。
 *
 * 现场问题：用户问角色能不能画图，模型答「我发不了图片」。
 * 根因是这段说明要么太靠后、要么写得像免责条款，模型根本没当回事。
 *
 * 这几条断言防止有人把它改回去（或者删掉）。
 */
class ImageCapabilityPromptTest {

    private fun prompt(): String = PromptAssembler.buildSystemPrompt(
        CompanionEntity(id = 1, name = "小雪", personalityJson = """{"styles":["温柔"]}"""),
        memories = emptyList(),
        insights = emptyList(),
    )

    @Test
    fun `prompt tells the model it can draw`() {
        val p = prompt()
        assertTrue("缺少画图能力段落", p.contains("你可以直接画图"))
        assertTrue("没说明客户端会渲染成图片", p.contains("渲染成图片") || p.contains("真正渲染成图片"))
    }

    @Test
    fun `prompt forbids denying the ability`() {
        val p = prompt()
        // 模型最典型的错误回答就是「我不能画图/发不了图片」，提示里要明确禁止
        assertTrue("没禁止说「我不能画图」", p.contains("我不能画图"))
        assertTrue("没禁止说「发不了图片」", p.contains("发不了图片"))
    }

    @Test
    fun `prompt gives a minimal svg template`() {
        val p = prompt()
        assertTrue("缺少 image 数组里的 svg 示例", p.contains("\"type\":\"svg\""))
        assertTrue("示例缺少 viewBox", p.contains("viewBox"))
        assertTrue("示例缺少 xmlns", p.contains("xmlns"))
    }

    @Test
    fun `prompt mentions html fallback and its restriction`() {
        val p = prompt()
        assertTrue("缺少 html 用法", p.contains("type=html"))
        assertTrue("要禁止 script", p.contains("<script>"))
    }

    @Test
    fun `prompt caps image count`() {
        val p = prompt()
        assertTrue("要限制每轮图片数量", p.contains("最多两张"))
    }
}
