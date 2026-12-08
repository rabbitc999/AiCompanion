package com.rabbitc.aicompanion.core.plugin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 插件日志格式化：纯 JVM 单测，覆盖参数拼接 / 级别 / 截断。 */
class PluginLogTest {

    @Test
    fun `multiple arguments are joined with spaces`() {
        assertEquals(
            "[demo][INFO] hello world",
            PluginLog.format("demo", listOf("hello", "world")),
        )
    }

    @Test
    fun `first argument selects level case insensitively`() {
        assertEquals("[demo][WARN] disk low", PluginLog.format("demo", listOf("warn", "disk", "low")))
        assertEquals("[demo][ERROR] boom", PluginLog.format("demo", listOf("ERROR", "boom")))
        assertEquals("[demo][DEBUG] tick", PluginLog.format("demo", listOf("DeBuG", "tick")))
        assertEquals("[demo][INFO] info is normal text",
            PluginLog.format("demo", listOf("info is normal text")))
    }

    @Test
    fun `numbers booleans and nil stay readable`() {
        assertEquals(
            "[demo][INFO] retries=3 true nil",
            PluginLog.format("demo", listOf("retries=3", true, null)),
        )
    }

    @Test
    fun `body is capped to avoid flooding the audit log`() {
        val line = PluginLog.format("demo", listOf("error", "x".repeat(1000)))
        assertTrue("body must be capped", line.length <= "[demo][ERROR] ".length + PluginLog.MAX_BODY_CHARS)
        assertEquals(PluginLog.MAX_BODY_CHARS, line.removePrefix("[demo][ERROR] ").length)
    }

    @Test
    fun `empty args still produce a parseable line`() {
        assertEquals("[demo][INFO] ", PluginLog.format("demo", emptyList()))
    }
}
