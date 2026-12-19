package com.rabbitc.aicompanion.core.plugin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 即时编译缓存的纯 JVM 部分：缓存 key 决定复用的正确性。
 *
 * native 编译链路（LoadBufferX "t" + LUA_Dump → LoadBufferX "bt"）在 Python 侧已做
 * roundtrip 验证；这里只测无需 .so 的逻辑，保证 key 只随源码/chunk 名变化。
 */
class LuaBytecodeCacheTest {

    @Test
    fun `相同源码与 chunk 名得到相同 key`() {
        val a = LuaBytecodeCache.cacheKey("return 1 + 1", "=demo")
        val b = LuaBytecodeCache.cacheKey("return 1 + 1", "=demo")
        assertEquals(a, b)
        assertEquals(64, a.length) // SHA-256 hex
    }

    @Test
    fun `源码变化导致 key 变化`() {
        val a = LuaBytecodeCache.cacheKey("return 1", "=demo")
        val b = LuaBytecodeCache.cacheKey("return 2", "=demo")
        assertNotEquals(a, b)
    }

    @Test
    fun `chunk 名参与 key 但不会与源码边界混淆`() {
        // "ab"+"c" 与 "a"+"bc" 拼接会撞，key 计算在两者间插入分隔符避免这类歧义。
        val a = LuaBytecodeCache.cacheKey("c", "ab")
        val b = LuaBytecodeCache.cacheKey("bc", "a")
        assertNotEquals(a, b)
    }

    @Test
    fun `manifest 改写 entry 后序列化可原样解析回来`() {
        val original = PluginManifest.parse(
            """{"id":"demo","name":"演示","kind":["tool"],"tools":["x"],""" +
                """"entry":"main.lua","permissions":["storage"],"ui":[{"point":"chat_more","label":"演示","icon":"icon.svg"}]}"""
        )
        val updated = original.copy(entry = "main.luac")
        val roundTrip = PluginManifest.parse(PluginManifest.toJson(updated))
        assertEquals("main.luac", roundTrip.entry)
        assertEquals(original.id, roundTrip.id)
        assertEquals(original.permissions, roundTrip.permissions)
        assertEquals(original.ui, roundTrip.ui)
        assertTrue(roundTrip.hasHook("on_prompt") == false)
    }
}
