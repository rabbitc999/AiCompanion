package com.rabbitc.aicompanion.core.tool

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 工具桥接层：只验证「声明 / 解析 / 分发 / 失败兜底」这套骨架，
 * 不验证任何具体工具能力（这一版全是预留）。
 */
class ToolBridgeTest {

    @Test
    fun `reserved tools are disabled so nothing is declared by default`() {
        val registry = ToolRegistry()
        ReservedTools.registerAll(registry)
        assertTrue(registry.enabledSpecs().isEmpty())
        assertNull("一条都没开时不往请求里塞 tools", registry.toolsJson())
        assertFalse(ChatToolGate.shouldDeclare(registry))
    }

    @Test
    fun `enabling a tool produces a valid openai function schema`() {
        val registry = ToolRegistry()
        val enabled = ReservedTools.REVERSE_GEOCODE.copy(enabled = true)
        registry.register(enabled)
        val json = registry.toolsJson()!!
        val root = Json.parseToJsonElement(json).jsonArray
        assertEquals(1, root.size)
        val fn = root[0].jsonObject["function"]!!.jsonObject
        assertEquals("reverse_geocode", fn["name"].toString().trim('"'))
        val params = fn["parameters"]!!.jsonObject
        assertEquals("object", params["type"].toString().trim('"'))
        assertTrue(params["required"]!!.jsonArray.isNotEmpty())
    }

    @Test
    fun `direct reply is parsed only when tool succeeded`() {
        val raw = """{"ok":true,"direct_reply":{"text":"结果","svg":"<svg/>","files":[{"name":"a.txt","content":"x"}]}}"""
        val direct = ToolDirectReply.parse(raw)!!
        assertEquals("结果", direct.text)
        assertEquals("<svg/>", direct.svg)
        assertEquals("a.txt", direct.files[0].name)
        assertTrue(direct.asMessageText().contains("```svg"))
        assertNull(ToolDirectReply.parse("""{"ok":false,"direct_reply":{"text":"不该出现"}}"""))
    }

    @Test
    fun `canvas panel opts out of chat logging unless record is true`() {
        // 画布交互工具（棋类 / 骰子）带 panel：缺省不把 direct_reply 落库成聊天消息，
        // 避免棋盘 / 战况泄漏到对话；只有插件显式声明 record=true 才保留。
        val board = """{"ok":true,"direct_reply":{"text":"黑棋五子连珠，赢了！","svg":"<svg/>"},"panel":{"done":true,"record":false}}"""
        assertNull("棋类 record=false 不得落库", ToolDirectReply.parse(board))
        val boardDefault = """{"ok":true,"direct_reply":{"text":"棋盘","svg":"<svg/>"},"panel":{"done":true}}"""
        assertNull("画布工具缺省 record 也不得落库", ToolDirectReply.parse(boardDefault))
        val recorded = """{"ok":true,"direct_reply":{"text":"结果"},"panel":{"record":true}}"""
        assertEquals("结果", ToolDirectReply.parse(recorded)!!.text)
        // 不带 panel 的普通工具（运势 / 天气）行为不变，照常落库。
        assertTrue(
            "普通工具照常落库",
            ToolDirectReply.parse("""{"ok":true,"direct_reply":{"text":"今日幸运色"}}""") != null,
        )
    }

    @Test
    fun `parse calls skips malformed entries`() {
        val registry = ToolRegistry()
        val calls = registry.parseCalls(
            """[{"id":"1","name":"reverse_geocode","arguments":"{}"},{"id":"2"},"oops"]""",
        )
        assertEquals(1, calls.size)
        assertEquals("1", calls[0].id)
        assertEquals("reverse_geocode", calls[0].name)
    }

    @Test
    fun `blank tool calls yield nothing`() = runBlocking {
        val registry = ToolRegistry()
        assertTrue(registry.parseCalls(null).isEmpty())
        assertTrue(registry.parseCalls("").isEmpty())
    }

    @Test
    fun `dispatch on unregistered tool returns a failure result not an exception`() = runBlocking {
        val registry = ToolRegistry()
        val result = registry.dispatch(ToolCall("x", "no_such_tool", "{}"))
        assertFalse(result.ok)
        assertTrue(result.content.contains("未注册"))
    }

    @Test
    fun `unimplemented reserved tool answers clearly instead of faking data`() = runBlocking {
        val registry = ToolRegistry()
        ReservedTools.registerAll(registry)
        val result = registry.dispatch(ToolCall("1", "nearby_transit", """{"address":"x"}"""))
        assertFalse(result.ok)
        assertTrue(result.content.contains("尚未开放"))
    }

    @Test
    fun `catalog stays short ordered and free of full schema`() {
        val registry = ToolRegistry()
        val params = Json.parseToJsonElement("""{"type":"object"}""").jsonObject
        registry.register(ToolSpec("zeta", "不需要详细展开", params, enabled = true, brief = "Z 工具"))
        registry.register(ToolSpec("alpha", "第一句。后面是很长的说明", params, enabled = true))
        val catalog = registry.catalogText()
        assertTrue(catalog.indexOf("alpha") < catalog.indexOf("zeta"))
        assertTrue(catalog.contains("- alpha：第一句"))
        assertTrue(catalog.contains("- zeta：Z 工具"))
        assertFalse(catalog.contains("properties"))
    }

    @Test
    fun `argument validation catches missing keys and wrong types`() {
        val registry = ToolRegistry()
        val params = Json.parseToJsonElement(
            """{"type":"object","properties":{"city":{"type":"string"}},"required":["city"]}""",
        ).jsonObject
        registry.register(ToolSpec("metro", "地铁", params, enabled = true))
        assertTrue(registry.validateArgs("metro", "{}")!!.contains("city"))
        assertEquals(null, registry.validateArgs("metro", """{"city":"北京"}"""))
        assertTrue(registry.validateArgs("metro", """{"city":123}""")!!.contains("city"))
        assertFalse(registry.briefOf("missing").isNotEmpty())
    }

    @Test
    fun `handler exception is contained in a failure result`() = runBlocking {
        val registry = ToolRegistry()
        registry.register(
            ToolSpec("boom", "会抛错的工具", Json.parseToJsonElement("{}").jsonObject, enabled = true),
            ToolHandler { throw IllegalStateException("故意的") },
        )
        val result = registry.dispatch(ToolCall("1", "boom", "{}"))
        assertFalse(result.ok)
        assertTrue(result.content.contains("故意的"))
    }
}
