package com.rabbitc.aicompanion.core.reply

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

/**
 * DeepSeek DSML 工具调用标记的兼容层。
 *
 * 部分模型在 Chat Completion（非原生 function calling）下会吐出 DSML 标记，例如：
 * ```
 * <｜｜DSML｜｜ calls>
 * <｜｜DSML｜｜ invoke name="tool_call">
 * <｜｜DSML｜｜ parameter name="action" string="true">load_skill<|｜DSML｜｜ parameter>
 * <｜｜DSML｜｜ parameter name="name" string="true">metro_route<|｜DSML｜｜ parameter>
 * </｜｜DSML｜｜ invoke>
 * </｜｜DSML｜｜ calls>
 * ```
 * 客户端协议只认 JSON 的 `tool_calls`，以前整段会被当正文显示在气泡里。这里把 DSML
 * 归一到同一套 [ToolIntent]，同时提供 [strip] 清掉历史里的残留，避免模型看到后模仿复述。
 *
 * 解析保持宽容：全角 `｜` / 半角 `|`、1~2 根竖线、带不带 `</` 关闭斜杠都能吃；
 * 外层 `name="tool_call"` 的参数里带 action/name 时按我们的协议拆，否则把 invoke 名当工具名。
 */
object DsmlToolCall {

    /** 匹配任意 `<｜DSML｜｜ tag ...>` 标签，捕获标签名和属性串。 */
    private val TAG = Regex(
        "</?\\s*[|｜]{1,2}\\s*DSML\\s*[|｜]{1,2}\\s*([A-Za-z_][A-Za-z0-9_]*)([^>]*)>",
        RegexOption.IGNORE_CASE,
    )
    private val ATTR = Regex("""([A-Za-z_][A-Za-z0-9_-]*)\s*=\s*"([^"]*)"""")
    private val json = Json { isLenient = true; ignoreUnknownKeys = true }

    private data class Token(
        val closing: Boolean,
        val name: String,
        val attrs: Map<String, String>,
        val start: Int,
        val end: Int,
    )

    /** 原文里是否含 DSML 标记；正常聊天正文（含 svg）不会误判。 */
    fun contains(raw: String): Boolean = TAG.containsMatchIn(raw)

    /**
     * 有些模型/中转站会直接吐裸的工具意图数组：
     * `[{"action":"invoke","name":"metro_route","arguments":{...}}]`。
     * 以前 `ChatReply` 只认带 `tool_calls` 外壳的对象，整段 JSON 会被当正文显示在气泡里。
     * 这里兼容裸数组、裸对象，以及 `tool_calls` / `tool_call` 外壳。
     */
    fun parseBare(raw: String): List<ToolIntent> {
        val element = runCatching { json.parseToJsonElement(raw.trim()) }.getOrNull() ?: return emptyList()
        val array = when (element) {
            is JsonArray -> element
            is JsonObject -> when {
                element["tool_calls"] is JsonArray -> element["tool_calls"] as JsonArray
                element["tool_call"] is JsonObject -> buildJsonArray { add(element["tool_call"] as JsonObject) }
                // 只有 name 的对象也可能是附件（{"name":"报告.md","content":"..."}），必须再见到
                // action/arguments 才认作工具意图，否则会把文件当工具调用吞掉。
                element.containsKey("action") || element.containsKey("arguments") ->
                    buildJsonArray { add(element) }
                else -> return emptyList()
            }
            else -> return emptyList()
        }
        return array.mapNotNull { entry ->
            val obj = entry as? JsonObject ?: return@mapNotNull null
            if (!obj.containsKey("action") && !obj.containsKey("arguments")) return@mapNotNull null
            val action = (obj["action"] as? JsonPrimitive)?.content
                ?.trim()?.takeIf(String::isNotBlank) ?: "invoke"
            val name = (obj["name"] as? JsonPrimitive)?.content
                ?.trim()?.takeIf(String::isNotBlank) ?: return@mapNotNull null
            val arguments = when (val value = obj["arguments"]) {
                is JsonObject -> value.toString()
                is JsonPrimitive -> value.content
                else -> ""
            }
            ToolIntent(action, name, arguments)
        }.distinctBy { "${it.action}|${it.name}|${it.arguments}" }.take(8)
    }

    /**
     * 这条 assistant 消息是否只是工具意图（没有给人看的正文）。
     * 历史展示与模型上下文都要把这类消息剔除，否则模型会照着复述。
     */
    fun isToolIntentOnly(raw: String): Boolean {
        val text = raw.trim()
        if (text.isEmpty()) return false
        if (contains(text)) {
            return parse(text).isNotEmpty() || strip(text).isBlank()
        }
        val calls = parseBare(text)
        if (calls.isEmpty()) return false
        val obj = runCatching { json.parseToJsonElement(text) }.getOrNull() as? JsonObject
            ?: return true // 裸数组：整条都是工具意图
        val body = (obj["text"] as? JsonPrimitive)?.content.orEmpty()
        return body.isBlank()
    }

    /** 把 DSML invoke 转成工具意图；解析不出返回空，交给上层按正文处理。 */
    fun parse(raw: String): List<ToolIntent> {
        val tokens = tokenize(raw)
        if (tokens.isEmpty()) return emptyList()
        val out = mutableListOf<ToolIntent>()
        var i = 0
        while (i < tokens.size) {
            val token = tokens[i]
            if (token.closing || !token.name.equals("invoke", true)) {
                i++
                continue
            }
            val invokeName = token.attrs["name"].orEmpty().trim()
            val params = linkedMapOf<String, String>()
            var j = i + 1
            while (j < tokens.size) {
                val next = tokens[j]
                if (next.closing && next.name.equals("invoke", true)) break
                if (!next.closing && next.name.equals("parameter", true)) {
                    val key = next.attrs["name"].orEmpty().trim()
                    val valueEnd = tokens.getOrNull(j + 1)?.start ?: raw.length
                    val value = if (key.isNotBlank() && next.end <= valueEnd) {
                        raw.substring(next.end, valueEnd).trim()
                    } else {
                        ""
                    }
                    if (key.isNotBlank()) params[key] = value
                }
                j++
            }
            val intent = intentOf(invokeName, params)
            if (intent != null) out += intent
            i = if (j < tokens.size) j + 1 else j
        }
        return out.distinctBy { "${it.action}|${it.name}|${it.arguments}" }.take(8)
    }

    /**
     * 剥掉全部 DSML 标记及其 invoked 参数，只留下正常正文；用于上屏与历史清洗。
     * parameter 的结束标签在模型输出里常写成 `<｜｜DSML｜｜ parameter>`（没有 `/`），
     * 所以不能用深度计数，改成「成对标签整段跳、孤立标签跳到下一个同类标签」。
     */
    fun strip(raw: String): String {
        val tokens = tokenize(raw)
        if (tokens.isEmpty()) return raw
        val sb = StringBuilder(raw.length)
        var cursor = 0
        var i = 0
        while (i < tokens.size) {
            val token = tokens[i]
            if (token.start > cursor) sb.append(raw, cursor, token.start)
            if (!token.closing && (token.name.equals("calls", true) || token.name.equals("invoke", true))) {
                // 成对块：从开标签跳到同名闭标签之后，块内所有标记与参数值都不上屏。
                var j = i + 1
                while (j < tokens.size) {
                    val c = tokens[j]
                    if (c.closing && c.name.equals(token.name, true)) break
                    j++
                }
                cursor = if (j < tokens.size) tokens[j].end else raw.length
                i = if (j < tokens.size) j + 1 else tokens.size
            } else if (!token.closing && token.name.equals("parameter", true)) {
                cursor = token.end
                val next = tokens.getOrNull(i + 1)
                if (next != null && next.name.equals("parameter", true)) {
                    cursor = next.end
                    i += 2
                } else {
                    i++
                }
            } else {
                cursor = token.end
                i++
            }
        }
        if (cursor < raw.length) sb.append(raw, cursor, raw.length)
        return sb.toString().trim()
    }

    /**
     * 历史里的模型原文归一化：有 DSML 就变成干净的 JSON 工具意图，
     * 没 DSML 原样返回。避免把标记喂给模型导致下一轮照抄。
     */
    fun normalizeForHistory(raw: String): String {
        val hasDsml = contains(raw)
        if (!hasDsml) {
            // 裸 JSON 工具意图同样不能原样喂给模型，否则下一轮继续复述数组。
            if (!isToolIntentOnly(raw)) return raw
        }
        val intents = if (hasDsml) parse(raw) else parseBare(raw)
        if (hasDsml && intents.isEmpty()) return strip(raw)
        if (intents.isEmpty()) return raw
        val calls = buildJsonArray {
            intents.forEach { intent ->
                add(buildJsonObject {
                    put("action", intent.action)
                    put("name", intent.name)
                    if (intent.arguments.isNotBlank()) {
                        val args = runCatching { json.parseToJsonElement(intent.arguments).jsonObject }
                            .getOrNull()
                        if (args != null) put("arguments", args) else put("arguments", intent.arguments)
                    }
                })
            }
        }
        return buildJsonObject {
            put("text", "")
            put("silent", false)
            put("tool_calls", calls)
        }.toString()
    }

    /**
     * 分词。
     * @param raw 原始输入
     */
    private fun tokenize(raw: String): List<Token> = TAG.findAll(raw).map { m ->
        val head = m.groupValues[0]
        Token(
            closing = head.startsWith("</") || head.startsWith("< /"),
            name = m.groupValues[1],
            attrs = ATTR.findAll(m.groupValues[2]).associate { it.groupValues[1] to it.groupValues[2] },
            start = m.range.first,
            end = m.range.last + 1,
        )
    }.toList()

    /**
     * DSML 里常见两种形态：
     * - `invoke name="tool_call"` + parameter 里带 action/name/arguments（我们的 JSON 协议被套了一层）
     * - `invoke name="metro_route"` + parameter 直接是工具参数
     */
    private fun intentOf(invokeName: String, params: Map<String, String>): ToolIntent? {
        if (invokeName.isBlank()) return null
        val wrapped = invokeName.equals("tool_call", true) || invokeName.equals("tool_calls", true) ||
            invokeName.equals("invoke", true)
        val action = (params["action"] ?: if (wrapped) "" else "invoke").orEmpty().trim()
            .ifBlank { "invoke" }
        val name = (if (wrapped) params["name"] else invokeName).orEmpty().trim()
        if (name.isBlank()) return null
        if (!action.equals("invoke", true) && !action.equals("load_skill", true)) return null
        val arguments = params["arguments"].orEmpty().trim()
            .ifBlank { params["args"].orEmpty().trim() }
        return ToolIntent(action, name, arguments)
    }
}
