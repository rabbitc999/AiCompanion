package com.rabbitc.aicompanion.core.plugin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 插件 manifest 与 on_prompt 片段解析：格式定死了，改一处就会影响所有插件。 */
class PluginManifestTest {

    private val manifestJson = """
        {
          "id": "tsundere",
          "name": "傲娇语气包",
          "version": "1.0.0",
          "kind": ["prompt"],
          "hooks": ["on_prompt"],
          "permissions": ["secret"],
          "settings": [
            {"section": "语气", "items": [
              {"key": "enabled", "type": "bool", "default": "true", "label": "启用"},
              {"group": "高级", "items": [
                {"key": "apiKey", "type": "secret", "label": "API Key"}
              ]}
            ]}
          ],
          "skill": "SKILL.md",
          "unknownField": "ignore me"
        }
    """.trimIndent()

    @Test
    fun `parses manifest with two-level settings and ignores unknown fields`() {
        val m = PluginManifest.parse(manifestJson)
        assertEquals("tsundere", m.id)
        assertTrue(m.isPrompt)
        assertFalse(m.isTool)
        assertTrue(m.hasHook("on_prompt"))
        assertTrue("secret" in m.permissions)

        val section = m.settings.first()
        assertTrue(section.isSection)
        val group = section.items.first { it.isGroup }
        val secret = group.items.first { it.isSecret }
        assertEquals("apiKey", secret.key)
        assertEquals("SKILL.md", m.skill)
    }

    @Test
    fun `defaults kind to tool for backward compatibility`() {
        val m = PluginManifest.parse("""{"id":"x","name":"X"}""")
        assertTrue(m.isTool)
        assertFalse(m.isPrompt)
        assertEquals("main.lua", m.entry)
        assertEquals(1, m.apiVersion)
    }

    @Test
    fun `parses on_prompt fragment`() {
        val f = PluginPromptFragment.parse(
            "tsundere",
            """{"inject_skill":true,"fragment":"当前为傲娇语气"}""",
        )
        assertEquals("tsundere", f?.pluginId)
        assertTrue(f!!.injectSkill)
        assertEquals("当前为傲娇语气", f.fragment)

        val off = PluginPromptFragment.parse("x", """{"inject_skill":false}""")
        assertFalse(off!!.injectSkill)
        assertEquals("", off.fragment)
    }

    @Test
    fun `invalid fragment returns null`() {
        assertEquals(null, PluginPromptFragment.parse("x", "not json"))
    }

    @Test
    fun `parses declarative promptText field`() {
        val m = PluginManifest.parse("""{"id":"x","name":"X","promptText":"你有能力真正完成下面的事"}""")
        assertEquals("你有能力真正完成下面的事", m.promptText)
        // 老插件没这个字段时保持空串，不影响既有行为。
        assertEquals("", PluginManifest.parse("""{"id":"y","name":"Y"}""").promptText)
    }

    @Test
    fun `declared prompt only needs json field, no lua fragment`() {
        val f = mergePromptFragment("x", "你有能力真正完成下面的事", null, "")
        assertEquals("x", f?.pluginId)
        assertEquals("你有能力真正完成下面的事", f?.fragment)
        assertFalse(f!!.injectSkill) // 声明式是纯文本，不该顺带注入整篇 SKILL
    }

    @Test
    fun `declared prompt merges before lua fragment`() {
        val f = mergePromptFragment(
            "x", "声明段",
            """{"inject_skill":true,"fragment":"lua段"}""", "SKILL文本",
        )
        assertEquals("声明段\nlua段", f?.fragment)
        assertTrue(f!!.injectSkill) // inject_skill 只由 Lua 片段决定
        assertEquals("SKILL文本", f.skill)
    }

    @Test
    fun `empty declared and no lua yields no fragment`() {
        assertEquals(null, mergePromptFragment("x", "  ", null, ""))
        assertEquals(null, mergePromptFragment("x", "", "not json", ""))
    }

    @Test
    fun `chat more icon path is restricted to in-package svg`() {
        assertTrue("包内 svg 应放行", PluginManager.iconPathAllowed("icon.svg"))
        assertTrue("子目录 svg 应放行", PluginManager.iconPathAllowed("assets/icon.svg"))
        assertFalse("系统 drawable 名不能当图标路径", PluginManager.iconPathAllowed("ic_robot"))
        assertFalse("绝对路径拒绝", PluginManager.iconPathAllowed("/etc/passwd.svg"))
        assertFalse("目录穿越拒绝", PluginManager.iconPathAllowed("../secret.svg"))
        assertFalse("内嵌穿越拒绝", PluginManager.iconPathAllowed("a/../../b.svg"))
        assertFalse("反斜杠拒绝", PluginManager.iconPathAllowed("a\\b.svg"))
        assertFalse("非 svg 拒绝", PluginManager.iconPathAllowed("icon.png"))
        assertFalse("空路径拒绝", PluginManager.iconPathAllowed(""))
        assertFalse("超长路径拒绝", PluginManager.iconPathAllowed("a".repeat(130) + ".svg"))
    }
}
