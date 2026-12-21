package com.rabbitc.aicompanion.core.plugin

import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 插件审计日志：一行一条，落文件，只保留最近 [MAX_LINES] 条。
 *
 * 写在插件线程上（数据量小、同步 IO 可接受）；读取在 UI 线程，用同一把锁保护。
 * 敏感值（secret / HTTP body）绝不进这里，调用方负责只传摘要。
 */
class PluginAudit(private val file: File) {
    private val lock = Any()
    private val stamp = SimpleDateFormat("MM-dd HH:mm:ss", Locale.getDefault())

    /**
     * 输出日志。
     * @param line 输入参数 line
     */
    fun log(line: String) {
        val text = line.replace('\n', ' ').replace('\r', ' ').take(MAX_LINE_CHARS)
        synchronized(lock) {
            runCatching {
                val existing = if (file.isFile) file.readLines(Charsets.UTF_8) else emptyList()
                val kept = (existing + "${stamp.format(Date())} $text").takeLast(MAX_LINES)
                file.writeText(kept.joinToString("\n") + "\n", Charsets.UTF_8)
            }
        }
    }

    /**
     * 读取。
     * @param limit 最多返回条数
     */
    fun read(limit: Int = MAX_LINES): List<String> = synchronized(lock) {
        if (!file.isFile) emptyList()
        else runCatching { file.readLines(Charsets.UTF_8).takeLast(limit).asReversed() }
            .getOrDefault(emptyList())
    }

    /** 清空。 */
    fun clear() = synchronized(lock) { runCatching { file.delete() } }

    companion object {
        const val MAX_LINES = 300
        // 要装得下 PluginLog.MAX_BODY_CHARS(320) + 插件 id / 级别前缀 + 时间戳。
        const val MAX_LINE_CHARS = 400
    }
}
