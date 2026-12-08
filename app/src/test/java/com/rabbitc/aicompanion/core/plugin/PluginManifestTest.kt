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
}
