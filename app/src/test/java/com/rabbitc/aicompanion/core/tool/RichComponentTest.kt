package com.rabbitc.aicompanion.core.tool

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 富组件协议：解析限流 + SVG 转义 + 文本摘要，纯 JVM 验证。 */
class RichComponentTest {

    @Test
    fun `parse progress countdown and form with strict types`() {
        val raw = """{"components":[
            {"type":"progress","id":"p","label":"任务进度","value":7,"max":10,"text":"7/10"},
            {"type":"countdown","id":"c","label":"距离开始","deadline":"2026-12-20T10:00:00+08:00","text":"还有2天"},
            {"type":"form","id":"f","title":"点单","action":"order","submit":"下单","fields":[
                {"key":"drink","label":"饮品","type":"choice","options":["咖啡","茶"],"default":"咖啡"},
                {"key":"note","label":"备注","type":"text","default":""},
                {"key":"weird","label":"未知类型按文本","type":"slider"}
            ]}
        ]}"""
        val list = RichComponent.parseAll(raw)
        assertEquals(3, list.size)
        val p = list[0] as RichComponent.Progress
        assertEquals("任务进度", p.label)
        assertEquals(7, p.value)
        assertEquals(10, p.max)
        val c = list[1] as RichComponent.Countdown
        assertEquals("2026-12-20T10:00:00+08:00", c.deadline)
        val f = list[2] as RichComponent.Form
        assertEquals("order", f.action)
        assertEquals("下单", f.submit)
        assertEquals(3, f.fields.size)
        assertEquals("choice", f.fields[0].type)
        assertEquals(listOf("咖啡", "茶"), f.fields[0].options)
        assertEquals("text", f.fields[2].type) // 未知类型兜底成文本
    }

    @Test
    fun `malformed and hostile input degrades safely`() {
        assertTrue(RichComponent.parseAll("not json").isEmpty())
        assertTrue(RichComponent.parseAll("""{"components":"nope"}""").isEmpty())
        // 无 action 的表单、choice 无选项、未知类型都整条丢弃
        val raw = """{"components":[
            {"type":"form","id":"f1","fields":[{"key":"a","type":"text"}]},
            {"type":"form","id":"f2","action":"go","fields":[{"key":"a","type":"choice"}]},
            {"type":"wat","id":"x"}
        ]}"""
        assertTrue(RichComponent.parseAll(raw).isEmpty())
    }

    @Test
    fun `limits cap components fields options and text`() {
        val many = (1..20).joinToString(",") { """{"type":"progress","id":"p$it","label":"L$it"}""" }
        assertEquals(8, RichComponent.parseAll("""{"components":[$many]}""").size)

        val fields = (1..20).joinToString(",") { """{"key":"k$it","type":"text"}""" }
        val opts = (1..30).joinToString(",") { "\"o$it\"" }
        val form = RichComponent.parseAll(
            """{"components":[{"type":"form","action":"go","fields":[
                {"key":"pick","type":"choice","options":[$opts]},$fields
            ]}]}""",
        ).first() as RichComponent.Form
        assertEquals(6, form.fields.size)
        assertEquals(12, form.fields[0].options.size)
        // 超长的 text 字段 key 被截断到 40（第 2 个字段起是 k1..k20）
        assertTrue(form.fields[1].key.length <= 40)
    }

    @Test
    fun `svg escapes hostile text and clamps progress`() {
        val p = RichComponent.Progress("p", "<b>进度&", 150, 100, "已<b>完成")
        val svg = RichComponentSvg.render(p, RichComponentSvg.Palette("#fff", "#eee", "#000", "#999"))
        assertTrue(svg.contains("&lt;b&gt;进度&amp;"))
        assertTrue(svg.contains("&lt;b&gt;完成"))
        assertTrue(!svg.contains("<b>"))
        assertTrue(svg.contains("viewBox=\"0 0 320 76\""))
    }

    @Test
    fun `tool direct reply carries components and summaries`() {
        val raw = """{"ok":true,"direct_reply":{"text":"结果","components":[
            {"type":"progress","label":"进度","value":1,"max":3},
            {"type":"form","title":"点单","action":"order","fields":[{"key":"a","type":"text"}]}
        ]}}"""
        val reply = ToolDirectReply.parse(raw)!!
        assertEquals(2, reply.components.size)
        assertTrue(reply.asMessageText().contains("[进度]"))
        assertTrue(reply.asMessageText().contains("[表单]"))
    }
}
