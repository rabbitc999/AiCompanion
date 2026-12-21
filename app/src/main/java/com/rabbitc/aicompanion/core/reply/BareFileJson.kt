package com.rabbitc.aicompanion.core.reply

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

/**
 * 模型偶尔不按 `{"text":..,"file":[...]}` 的完整协议输出，而是直接甩一个
 * `{"name":"笔记.md","content":"..."}`（或这类对象的数组）。客户端要认得它，
 * 否则整段 JSON 会被当成聊天正文显示出来——用户看到的就是一屏字段名和转义符。
 *
 * 另一个现实问题：写 LaTeX 时模型常漏转义反斜杠，`"content":"\int_0^1 ..."` 里的
 * `\i`、`\l` 不是合法 JSON 转义，严格解析直接失败。所以这里除了走一遍标准解析，
 * 还有一条手工提取的宽容路径：**未知转义保留反斜杠**（公式不能丢），
 * 字符串里出现真实换行也能照常取到末尾。
 */
object BareFileJson {

    data class File(val name: String, val content: String)

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    /**
     * 解析。
     * @param raw 原始输入
     */
    fun parse(raw: String): File? {
        val text = raw.trim()
        if (text.isEmpty()) return null
        val start = text.indexOf('{').let { if (it >= 0) it else text.indexOf('[') }
        if (start < 0) return null
        val body = text.substring(start)
        parseStrict(body)?.let { return it }
        parseLenient(body)?.let { return it }
        // 模型偶尔在 JSON 前后夹解释；从第一个 { 截到最后一个 } 再试一次
        val end = body.lastIndexOf('}').let { if (it > 0) it else body.lastIndexOf(']') }
        if (end <= 0) return null
        val spanned = body.substring(0, end + 1)
        if (spanned == body) return null
        return parseStrict(spanned) ?: parseLenient(spanned)
    }

    /**
     * 严格解析。
     * @param text 文本
     */
    private fun parseStrict(text: String): File? {
        val element = runCatching { json.parseToJsonElement(text) }.getOrNull() ?: return null
        val obj = when (element) {
            is JsonObject -> element
            is JsonArray -> runCatching { element.firstOrNull()?.jsonObject }.getOrNull()
            else -> null
        } ?: return null
        val name = obj["name"]?.jsonPrimitive?.contentOrNull?.trim() ?: return null
        val content = obj["content"]?.jsonPrimitive?.contentOrNull ?: return null
        return build(name, content)
    }

    /** 严格解析失败后的兜底：按 JSON 字符串规则手工抠 name / content。 */
    private fun parseLenient(text: String): File? {
        // 数组形式只取第一个对象；从第一个 { 开始，后面的括号都交给 extractString 处理
        val body = if (text.startsWith("[")) {
            val brace = text.indexOf('{')
            if (brace < 0) return null
            text.substring(brace)
        } else {
            text
        }
        if (!body.startsWith("{")) return null
        val name = extractString(body, "name")?.trim() ?: return null
        val content = extractString(body, "content") ?: return null
        return build(name, content)
    }

    /**
     * 构建结果。
     * @param name 名称
     * @param content 正文
     */
    private fun build(name: String, content: String): File? {
        if (name.isBlank() || content.isBlank()) return null
        return File(name.take(60), content.take(200_000))
    }

    /**
     * 从半截 / 非法 JSON 里抠一个字符串字段。
     *
     * 和 `ChatReply.extractString` 的区别只在 `else` 分支：这里把未知转义的
     * 反斜杠原样留下（`\int` → `\int`），那边丢掉反斜杠（`\i` → `i`），
     * 公式场景必须选这边。
     */
    private fun extractString(raw: String, key: String): String? {
        val k = raw.indexOf("\"$key\"")
        if (k < 0) return null
        val colon = raw.indexOf(':', k + key.length + 2)
        if (colon < 0) return null
        val quote = raw.indexOf('"', colon + 1)
        if (quote < 0) return null
        val sb = StringBuilder()
        var i = quote + 1
        while (i < raw.length) {
            val c = raw[i]
            when {
                c == '\\' && i + 1 < raw.length -> {
                    when (val n = raw[i + 1]) {
                        'n' -> sb.append('\n')
                        't' -> sb.append('\t')
                        'r' -> sb.append('\r')
                        'b' -> sb.append('\b')
                        'f' -> sb.append('\u000C')
                        '"' -> sb.append('"')
                        '\\' -> sb.append('\\')
                        '/' -> sb.append('/')
                        'u' -> {
                            val hex = raw.substring(i + 2, minOf(i + 6, raw.length))
                            hex.toIntOrNull(16)?.let { sb.append(it.toChar()) }
                            i += 4
                        }
                        else -> sb.append('\\').append(n) // 保留 LaTeX 反斜杠
                    }
                    i += 2
                }
                c == '"' -> return sb.toString()
                else -> {
                    sb.append(c)
                    i++
                }
            }
        }
        return sb.toString()
    }
}
