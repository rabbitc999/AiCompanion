package com.rabbitc.aicompanion.core.plugin

/**
 * 插件日志行格式化：把 Lua 侧 `host_log(...)` 的多个参数拼成一条审计日志。
 *
 * 纯 JVM object，不依赖 LuaState / Android，便于直接单测。
 * 约定：
 * - 首个参数是 `debug` / `info` / `warn` / `error`（不分大小写）时视为级别，其余参数进正文；
 * - 其余情况按 INFO 处理，全部参数进正文；
 * - Lua 的 number / boolean / nil 都转成可读文本，避免只认 string 时日志丢半截；
 * - 正文截断到 [MAX_BODY_CHARS]，避免单个插件刷屏把审计日志冲掉。
 */
object PluginLog {
    const val MAX_BODY_CHARS = 320
    private val LEVELS = setOf("debug", "info", "warn", "error")

    /**
     * 格式化输出。
     * @param pluginId 输入参数 pluginId
     * @param args 输入参数 args
     */
    fun format(pluginId: String, args: List<Any?>): String {
        val parts = args.map { value ->
            when (value) {
                null -> "nil"
                is String -> value
                else -> value.toString()
            }
        }
        val first = parts.firstOrNull()?.lowercase()
        val explicitLevel = first != null && first in LEVELS
        val level = if (explicitLevel) first!!.uppercase() else "INFO"
        val body = if (explicitLevel) parts.drop(1) else parts
        return "[$pluginId][$level] " + body.joinToString(" ").take(MAX_BODY_CHARS)
    }
}
