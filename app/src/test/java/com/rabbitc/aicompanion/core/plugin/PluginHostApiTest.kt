package com.rabbitc.aicompanion.core.plugin

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 宿主 API 的纯 JVM 部分：域名白名单与请求格式校验。 */
class PluginHostApiTest {

    @Test
    fun `domain whitelist exact match`() {
        assertTrue(pluginHostAllowed("network:overpass-api.de", "overpass-api.de"))
        assertFalse(pluginHostAllowed("network:overpass-api.de", "evil.com"))
    }

    @Test
    fun `domain whitelist wildcard subdomain`() {
        assertTrue(pluginHostAllowed("network:*.example.com", "api.example.com"))
        assertTrue(pluginHostAllowed("network:*.example.com", "example.com"))
        assertFalse(pluginHostAllowed("network:*.example.com", "example.org"))
        assertFalse(pluginHostAllowed("network:*.example.com", "evil-example.com"))
        assertFalse(pluginHostAllowed("network:*.example.com", "a.b.example.com"))
    }

    @Test
    fun `http request url validation`() {
        assertTrue(pluginHttpRequestUrl("""{"url":"https://a.com/x","method":"GET"}""") == "https://a.com/x")
        assertNull(pluginHttpRequestUrl("""{"url":"file:///etc/passwd"}"""))
        assertNull(pluginHttpRequestUrl("not json"))
    }

    @Test
    fun `http request headers only allow safe names`() {
        val headers = pluginHttpRequestHeaders(
            """{"url":"https://a.com/x","headers":{"User-Agent":"ai-companion/2.0","Accept-Language":"zh-CN","Authorization":"Bearer x","Host":"evil.com"}}"""
        )
        assertTrue(headers["User-Agent"] == "ai-companion/2.0")
        assertTrue(headers["Accept-Language"] == "zh-CN")
        assertFalse(headers.containsKey("Authorization"))
        assertFalse(headers.containsKey("Host"))
        assertTrue(pluginHttpRequestHeaders("not json").isEmpty())
    }

    @Test
    fun `prompt fragment strict parse`() {
        val frag = PluginPromptFragment.parse("x", """{"inject_skill":true,"fragment":"hi"}""", "SKILL")
        assertTrue(frag!!.injectSkill)
        assertTrue(frag.fragment == "hi")
        assertTrue(frag.skill == "SKILL")
        assertNull(PluginPromptFragment.parse("x", "not json", ""))
    }

    @Test
    fun `action parse and field`() {
        val action = PluginAction.parse("x", """{"action":"cancel","message":"别发"}""")
        assertTrue(action!!.name == "cancel")
        assertTrue(action.stringField("message") == "别发")
    }

    @Test
    fun `ui node whitelist and nesting`() {
        val node = PluginUiNode.parse(
            """{"type":"card","children":[{"type":"label","text":"hi"},""" +
                """{"type":"button","id":"go","payload":"p","text":"Go"}]}"""
        )
        assertTrue(node!!.type == "card")
        assertTrue(node.children.size == 2)
        assertTrue(node.children[1].id == "go")
        assertNull(PluginUiNode.parse("""{"type":"webview","text":"x"}"""))
        assertNull(PluginUiNode.parse("not json"))
    }

    @Test
    fun `chat storage key isolates conversations`() {
        // 同一 key 在不同会话落进不同分区，互不串数据。
        assertTrue(chatStorageKey(12L, "board") != chatStorageKey(13L, "board"))
        assertTrue(chatStorageKey(12L, "board") == "chat.12.board")
        // 不同 key 在同一会话里也分开。
        assertTrue(chatStorageKey(12L, "board") != chatStorageKey(12L, "score"))
        // 非会话上下文（-1）统一落到 none 分区，和真实会话隔离。
        assertTrue(chatStorageKey(-1L, "board") == "chat.none.board")
        assertTrue(chatStorageKey(-1L, "board") != chatStorageKey(0L, "board"))
    }

    @Test
    fun `uri scheme whitelist`() {
        assertTrue(pluginUriSchemeAllowed("open_uri:amapuri", "amapuri"))
        assertTrue(pluginUriSchemeAllowed("open_uri:AMAPURI", "amapuri"))
        assertFalse(pluginUriSchemeAllowed("open_uri:amapuri", "weixin"))
        assertFalse(pluginUriSchemeAllowed("network:restapi.amap.com", "amapuri"))
    }

    @Test
    fun `setting types validate values`() {
        fun def(type: String, options: List<String> = emptyList()) =
            PluginSettingDef(key = "k", type = type, options = options)

        assertTrue(pluginSettingValueValid(def("bool"), "true"))
        assertFalse(pluginSettingValueValid(def("bool"), "yes"))
        assertTrue(pluginSettingValueValid(def("number"), "3.5"))
        assertFalse(pluginSettingValueValid(def("number"), "abc"))
        assertTrue(pluginSettingValueValid(def("date"), "2026-12-08"))
        assertFalse(pluginSettingValueValid(def("date"), "12/08/2026"))
        assertTrue(pluginSettingValueValid(def("dateTime"), "2026-12-08 09:30"))
        assertTrue(pluginSettingValueValid(def("time"), "09:30"))
        assertFalse(pluginSettingValueValid(def("time"), "25:00"))
        assertTrue(pluginSettingValueValid(def("choice", listOf("温柔", "简洁")), "温柔,简洁"))
        assertFalse(pluginSettingValueValid(def("choice", listOf("温柔")), "傲娇"))
        // "显示|值" 映射：界面显示中文，落库/传给 Lua 的是竖线右边的英文值。
        val mapped = def("choice", listOf("驾车|driving", "步行|walking", "公交|transit"))
        assertTrue(pluginSettingValueValid(mapped, "walking"))
        assertTrue(pluginSettingValueValid(mapped, "driving,transit"))
        assertFalse(pluginSettingValueValid(mapped, "步行"))
        assertFalse(pluginSettingValueValid(def("image"), "content://media/1"))
        assertTrue(pluginSettingValueValid(def("image"), "/data/user/0/app/files/x.jpg"))
    }

    @Test
    fun `settings flatten two-level groups`() {
        val manifest = PluginManifest.parse(
            """{"id":"x","name":"x","settings":[
                {"section":"接口","items":[
                  {"key":"url","type":"string","default":"https://a"},
                  {"group":"高级","items":[{"key":"timeout","type":"int","default":"8"}]}
                ]}
            ]}"""
        )
        val flat = manifest.flattenSettings()
        assertTrue(flat.size == 2)
        assertTrue(flat[0].key == "url")
        assertTrue(flat[1].key == "timeout")
    }
}
