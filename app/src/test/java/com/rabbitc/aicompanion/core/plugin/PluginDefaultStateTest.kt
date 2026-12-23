package com.rabbitc.aicompanion.core.plugin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 默认插件开关白名单与状态补齐（纯函数），与 CLI 的 DEFAULT_ENABLED_PLUGINS 保持一致。 */
class PluginDefaultStateTest {

    @Test
    fun `默认只有联网搜索与导航服务开启`() {
        assertEquals(setOf("web-search", "navigation-service"), PluginManager.DEFAULT_ENABLED_PLUGINS)
        val discovered = listOf("web-search", "navigation-service", "dice", "daily-fortune")
        val states = PluginManager.missingDefaultStates(emptyList(), discovered, { "1.0.0" }, 42L)
        assertEquals(discovered.toSet(), states.map { it.pluginId }.toSet())
        assertTrue(states.first { it.pluginId == "web-search" }.enabled)
        assertTrue(states.first { it.pluginId == "navigation-service" }.enabled)
        assertFalse(states.first { it.pluginId == "dice" }.enabled)
        assertFalse(states.first { it.pluginId == "daily-fortune" }.enabled)
        assertTrue(states.all { it.version == "1.0.0" && it.installedAt == 42L })
    }

    @Test
    fun `已有显式开关不被默认状态覆盖`() {
        val existing = listOf(
            PluginStateEntity("web-search", enabled = false, version = "1.0.0"),
            PluginStateEntity("dice", enabled = true, version = "1.0.0"),
        )
        val discovered = listOf("web-search", "navigation-service", "dice", "daily-fortune")
        val defaults = PluginManager.missingDefaultStates(existing, discovered, { "2.0.0" }, 99L)
        assertEquals(setOf("navigation-service", "daily-fortune"), defaults.map { it.pluginId }.toSet())
        assertTrue(defaults.first { it.pluginId == "navigation-service" }.enabled)
        assertFalse(defaults.first { it.pluginId == "daily-fortune" }.enabled)
        assertTrue((existing + defaults).first { it.pluginId == "web-search" }.enabled.not())
        assertTrue((existing + defaults).first { it.pluginId == "dice" }.enabled)
    }
}
