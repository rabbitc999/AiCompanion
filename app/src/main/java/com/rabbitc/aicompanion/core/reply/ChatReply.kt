package com.rabbitc.aicompanion.core.reply

import com.rabbitc.aicompanion.core.mood.MoodDirective
import com.rabbitc.aicompanion.core.relation.RelationCodec
import com.rabbitc.aicompanion.core.relation.RelationDirective
import com.rabbitc.aicompanion.core.relation.RelationKind
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive

/** 模型在 JSON 里返回的一张图。 */
data class ReplyImage(val type: String, val content: String) {
    /** 还原成聊天里能渲染的代码块；content 里已经带围栏时先剥掉，避免双层。 */
    fun fence(): String {
        val t = type.lowercase()
        if (t != "svg" && t != "html") return ""
        val body = content.trim()
            .removePrefix("```svg").removePrefix("```html").removePrefix("```")
            .removeSuffix("```")
            .trim()
        return if (body.isBlank()) "" else "```$t\n$body\n```"
    }
}

/** 模型产出的文本文件；本期只支持纯文本，不生成二进制。 */
data class ReplyFile(val name: String, val content: String)

/**
 * 模型在 JSON 回复里给出的插件工具意图。
 *
 * 客户端工具不走 `tools` 数组：那会改变请求开头的提示词，打断 DeepSeek 的前缀缓存。
 * 简表常驻 stable system，完整 SKILL 只在 load_skill / 参数不合法时追加到历史尾部。
 */
data class ToolIntent(
    val action: String,
    val name: String,
    /** invoke 时的参数 JSON 字符串；load_skill 时为空。 */
    val arguments: String = "",
) {
    val isLoadSkill: Boolean get() = action.equals("load_skill", ignoreCase = true)
    val isInvoke: Boolean get() = action.equals("invoke", ignoreCase = true)
}

/**
 * 单聊回复的结构化结果。
 *
 * 协议从「正文 + `<<REL:>>` / `<<MOOD:>>` 哨兵」改成一次 JSON Output：
 * ```json
 * {
 *   "text": "正文",
 *   "silent": false,
 *   "image": [{"type": "svg", "content": "<svg ...>"}],
 *   "file": [{"name": "笔记.md", "content": "..."}],
 *   "relation": {"kind": "BRO", "delta": 2, "reason": "一句话"},
 *   "mood": {"v": -0.6, "a": 0.7, "cause": "对方", "why": "一句评价"}
 * }
 * ```
 *
 * 图片和文件都不塞进 text：image 渲染时还原成 ```svg / ```html 代码块，
 * file 落成本地附件卡片。解析必须容错：模型可能套 ```json 围栏、在前后加解释、
 * 输出被 max_tokens 截断，或中转站不支持 JSON Output；失败时退回纯文本 + 旧哨兵解析。
 */
data class ChatReply(
    val text: String,
    /** 模型选择沉默已读：不写正文、不显示气泡，只留已读占位。 */
    val silent: Boolean = false,
    val images: List<ReplyImage> = emptyList(),
    val files: List<ReplyFile> = emptyList(),
    val relation: RelationDirective? = null,
    val mood: MoodDirective? = null,
    /**
     * 这一轮给出的全部工具意图。一次可以调用多个工具；为空表示正常回复。
     *
     * [toolCall] 保留旧字段，指向第一条，兼容历史测试与外部调用方。
     */
    val toolCalls: List<ToolIntent> = emptyList(),
    /** 旧的单工具字段：等价于 `toolCalls.firstOrNull()`。 */
    val toolCall: ToolIntent? = null,
) {
    /** 落库 / 显示用：正文 + 图片代码块。 */
    val displayText: String
        get() {
            if (silent) return ""
            val body = text.trim()
            val fences = images.mapNotNull { it.fence().takeIf(String::isNotBlank) }
            return when {
                fences.isEmpty() -> body
                body.isBlank() -> fences.joinToString("\n\n")
                else -> body + "\n\n" + fences.joinToString("\n\n")
            }
        }

    /**
     * 一次回复拆成几条气泡：正文里每出现一个空行（双换行）就是一次连发。
     *
     * 旧协议靠 JSON 的 `second` 字段，最多两条、第二条还被砍到 40 字；用户截图里
     * AI 把三段话塞进同一条气泡，读起来很挤。现在改成「空行即分段」：
     * 想连发几条就写几段，段与段之间空一行，客户端按空行拆开依次落库。
     * 图片 / 文件卡片只挂第一段，不跟着正文重复。
     */
    fun bubbles(): List<String> {
        if (silent) return emptyList()
        val fences = images.mapNotNull { it.fence().takeIf(String::isNotBlank) }
        val body = text.trim()
        if (body.isEmpty()) {
            return if (fences.isEmpty()) emptyList() else listOf(fences.joinToString("\n\n"))
        }
        val slices = BubbleSplitter.split(body)
        return if (fences.isEmpty()) slices
        else slices.toMutableList().also { it[0] = it[0] + "\n\n" + fences.joinToString("\n\n") }
    }

    companion object {

        /** 一轮最多执行 8 个工具，防止模型一次塞几十个把请求打爆。 */
        private const val MAX_TOOL_CALLS = 8

        private val json = Json {
            ignoreUnknownKeys = true
            isLenient = true
            coerceInputValues = true
        }

        /** 正文里的旧标记还要剥：历史消息、模型手滑、中转站回退都可能带。 */
        private fun clean(raw: String): String =
            if (raw.isBlank()) "" else RelationDirective.parseAndStrip(raw).first.trim()

        /**
         * 解析。
         * @param raw 原始输入
         */
        fun parse(raw: String): ChatReply {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return ChatReply("")
            if (MoodDirective.silenceNote(trimmed) != null) {
                return ChatReply("", silent = true)
            }

            // DSML 是 DeepSeek 在 Chat Completion 下偶发的工具标记，客户端协议只认 JSON。
            // 先把它归一成 ToolIntent，别让 `<｜｜DSML｜｜...>` 原样出现在气泡里。
            if (DsmlToolCall.contains(trimmed)) {
                val calls = DsmlToolCall.parse(trimmed)
                if (calls.isNotEmpty()) {
                    return ChatReply("", toolCalls = calls, toolCall = calls.first())
                }
                val stripped = DsmlToolCall.strip(trimmed)
                return if (stripped.isBlank()) ChatReply("") else parseBody(stripped)
            }

            return parseBody(trimmed)
        }

        /** 正文解析主链路：JSON → 裸图/裸文件对象 → 截断容错 → 旧哨兵协议。 */
        private fun parseBody(trimmed: String): ChatReply {
            parseJson(trimmed)?.let { return it }
            val body = stripFence(trimmed)
            // 裸工具意图数组/对象：旧版会整段当正文上屏，现在归一成工具调用。
            val bareCalls = DsmlToolCall.parseBare(body)
            if (bareCalls.isNotEmpty() && DsmlToolCall.isToolIntentOnly(body)) {
                return ChatReply("", toolCalls = bareCalls, toolCall = bareCalls.first())
            }
            // 模型偶尔只回一个裸的图片对象：把它当图，别当正文
            BareImageJson.parse(body)?.let {
                return ChatReply("", images = listOf(ReplyImage(it.type, it.content)))
            }
            // 模型偶尔只回一个裸的文件对象（没套 text/file 外壳）：当附件收下，
            // 否则整段 JSON 会被 parseLegacy 当正文摊在气泡里
            BareFileJson.parse(body)?.let {
                return ChatReply("", files = listOf(ReplyFile(it.name, it.content)))
            }

            // 被截断的 JSON：至少把 text 抠出来，别把 `{"text":` 显示给用户
            if (body.trimStart().startsWith("{")) {
                val text = extractString(body, "text")
                if (text != null) {
                    return ChatReply(text = clean(text))
                }
                // 形如 JSON 但没有可识别字段：别把整段字段名念给用户
                if (looksLikeJsonObject(body)) return ChatReply("")
                // 只是普通文本里带花括号：退回纯文本，别把整条回复丢了
                return parseLegacy(body)
            }

            return parseLegacy(body)
        }

        /** 流式预览：只取 JSON 的 text 字段，没解析出正文时返回空，避免把 JSON 露在气泡里。 */
        fun streamPreview(raw: String): String {
            if (raw.isBlank()) return ""
            // 流式时 DSML 可能还没闭合：先剥标记，别把 `<｜｜DSML｜｜` 一点一点吐给用户。
            val source = if (DsmlToolCall.contains(raw)) DsmlToolCall.strip(raw) else raw
            if (source.isBlank()) return ""
            if (DsmlToolCall.contains(raw) && DsmlToolCall.parse(raw).isNotEmpty()) return ""
            if (DsmlToolCall.isToolIntentOnly(source)) return ""
            val preview = parseJson(source)?.text ?: run {
                val body = stripFence(source)
                // 裸图片 / 裸文件对象都没有可上屏的文字；流式期间别把 JSON 露出来
                if (BareImageJson.parse(body) != null || BareFileJson.parse(body) != null) return ""
                if (body.trimStart().startsWith("{")) {
                    clean(extractString(body, "text") ?: return "")
                } else {
                    clean(body)
                }
            }
            // 占位符回显（[文件] / [图片] / 半截 `[文`）不上屏：
            // 这类正文会被 requestReply 判为无效强制重生成，先别让它闪一下再被覆盖。
            return if (PlaceholderEcho.isEchoOrPending(preview)) "" else preview
        }

        /**
         * 解析 JSON。
         * @param raw 原始输入
         */
        private fun parseJson(raw: String): ChatReply? {
            val body = stripFence(raw)
            val dto = decode(body) ?: decode(span(body))
                ?: decode(repairEscapes(body)) ?: decode(repairEscapes(span(body)))
                ?: return null

            val singles = listOfNotNull(dto.tool_call).mapNotNull { it.toIntent() }
            val calls = (dto.tool_calls.orEmpty().mapNotNull { it.toIntent() } + singles)
                .distinctBy { "${it.action}|${it.name}|${it.arguments}" }
                .take(MAX_TOOL_CALLS)
            val toolCall = calls.firstOrNull()

            // 工具意图轮 text 本来就该是空的；即使模型顺手写了点东西，也以工具意图为准。
            if (calls.isNotEmpty()) {
                return ChatReply("", toolCalls = calls, toolCall = toolCall)
            }
            if (dto.silent) return ChatReply("", silent = true)

            val first = clean(dto.text)
            val images = dto.image.orEmpty().mapNotNull { it.toReplyImage() }.take(2)
            val files = dto.file.orEmpty().mapNotNull { it.toReplyFile() }.take(5)
            val relation = dto.relation?.toDirective()
            val mood = dto.mood?.toDirective()

            if (first.isBlank() && images.isEmpty() && files.isEmpty() &&
                relation == null && mood == null
            ) {
                return null
            }
            return ChatReply(
                text = first,
                images = images,
                files = files,
                relation = relation,
                mood = mood,
                toolCall = toolCall,
            )
        }

        /**
         * 解码。
         * @param raw 原始输入
         */
        private fun decode(raw: String): JsonReply? =
            runCatching { json.decodeFromString(JsonReply.serializer(), raw) }.getOrNull()

        /**
         * 把 JSON 字符串里非法的 `\x` 补成 `\\x`。
         *
         * 模型写 LaTeX 时经常直接吐 `"content":"\int_0^1 ..."`，`\i`、`\l` 都不是
         * 合法 JSON 转义，严格解析会整条失败；补完之后 text / file 都能正常解析，
         * 且反斜杠原样保留给公式渲染。
         */
        private fun repairEscapes(raw: String): String {
            val sb = StringBuilder(raw.length)
            var inString = false
            var i = 0
            while (i < raw.length) {
                val c = raw[i]
                if (inString && c == '\\' && i + 1 < raw.length) {
                    val n = raw[i + 1]
                    if (n in "\"\\/bfnrtu") sb.append(c).append(n)
                    else sb.append("\\\\").append(n)
                    i += 2
                    continue
                }
                sb.append(c)
                if (c == '"') inString = !inString
                i++
            }
            return sb.toString()
        }

        /** 形如完整 JSON 对象却没有可识别字段（含空对象 `{}`）：别把 JSON 当聊天正文摊出来。 */
        private fun looksLikeJsonObject(raw: String): Boolean {
            val s = raw.trim()
            if (!s.startsWith("{") || !s.endsWith("}")) return false
            val inner = s.substring(1, s.length - 1).trim()
            return inner.isEmpty() || s.contains(':')
        }

        /** 从第一个 `{` 截到最后一个 `}`，容忍前后夹着「好的，这是 JSON：」这类话。 */
        private fun span(raw: String): String {
            val start = raw.indexOf('{')
            val end = raw.lastIndexOf('}')
            return if (start >= 0 && end > start) raw.substring(start, end + 1) else raw
        }

        /**
         * 去除 Markdown 代码围栏。
         * @param raw 原始输入
         */
        private fun stripFence(raw: String): String {
            var s = raw.trim()
            if (s.startsWith("```")) {
                s = s.removePrefix("```json").removePrefix("```JSON").removePrefix("```")
                s = s.substringBeforeLast("```").trim()
            }
            return s
        }

        /** 从半截 JSON 里抠一个字符串字段；未闭合时取到末尾。 */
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
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            'u' -> {
                                val hex = raw.substring(i + 2, minOf(i + 6, raw.length))
                                hex.toIntOrNull(16)?.let { sb.append(it.toChar()) }
                                i += 4
                            }
                            else -> sb.append(n)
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

        /** 旧协议回退：正文 + `<<REL:>>` / `<<MOOD:>>` / `<<SPLIT>>`。 */
        private fun parseLegacy(raw: String): ChatReply {
            if (MoodDirective.silenceNote(raw.trim()) != null) {
                return ChatReply("", silent = true)
            }
            val relation = RelationDirective.parseAndStrip(raw).second
            val mood = MoodDirective.parseAndStrip(raw).second
            // 老回复里可能残留 `<<SPLIT>>`：parseAndStrip 已经剥掉，分段统一走正文空行。
            return ChatReply(text = clean(raw), relation = relation, mood = mood)
        }
    }
}

@Serializable
private data class JsonReply(
    val text: String = "",
    val silent: Boolean = false,
    val image: List<JsonImage>? = null,
    val file: List<JsonFile>? = null,
    val relation: JsonRelation? = null,
    val mood: JsonMood? = null,
    /** 新协议：一次可以给出多个工具调用。 */
    val tool_calls: List<JsonToolCall>? = null,
    /** 旧协议：单个工具调用，仍然兼容。 */
    val tool_call: JsonToolCall? = null,
)

@Serializable
private data class JsonToolCall(
    val action: String = "",
    val name: String = "",
    val arguments: JsonElement? = null,
) {
    /**
     * 解析为工具意图。
     * @return ToolIntent，找不到时为 null
     */
    fun toIntent(): ToolIntent? {
        val action = action.trim().ifBlank { return null }
        val name = name.trim().ifBlank { return null }
        // 模型有时把 arguments 写成对象，有时写成 JSON 字符串，两种都吃。
        val args = when (val value = arguments) {
            null -> ""
            is JsonPrimitive -> value.content
            else -> value.toString()
        }
        return ToolIntent(action, name, args)
    }
}

@Serializable
private data class JsonImage(
    val type: String = "",
    val content: String = "",
) {
    /**
     * 解析为图片回复。
     * @return ReplyImage，找不到时为 null
     */
    fun toReplyImage(): ReplyImage? {
        val t = type.trim().lowercase()
        if (t != "svg" && t != "html") return null
        val body = content.trim()
        if (body.isBlank()) return null
        return ReplyImage(t, body.take(60_000))
    }
}

@Serializable
private data class JsonFile(
    val name: String = "",
    val content: String = "",
) {
    /**
     * 解析为文件回复。
     * @return ReplyFile，找不到时为 null
     */
    fun toReplyFile(): ReplyFile? {
        val safe = name.trim().ifBlank { "输出.txt" }.take(60)
        if (content.isBlank()) return null
        return ReplyFile(safe, content.take(200_000))
    }
}

@Serializable
private data class JsonRelation(
    val kind: String? = null,
    val delta: Int? = null,
    val reason: String = "",
)

@Serializable
private data class JsonMood(
    val v: Double? = null,
    val a: Double? = null,
    @SerialName("t") val tension: Double? = null,
    val cause: String = "",
    val why: String = "",
) {
    /**
     * 解析为情绪/关系指令。
     * @return MoodDirective，找不到时为 null
     */
    fun toDirective(): MoodDirective? {
        val vv = v ?: return null
        val aa = a ?: return null
        return MoodDirective(
            v = vv.coerceIn(-1.0, 1.0),
            a = aa.coerceIn(0.0, 1.0),
            tension = tension?.coerceIn(0.0, 1.0),
            cause = cause.take(20),
            why = why.take(80),
        )
    }
}

/**
 * 解析为情绪/关系指令。
 * @return RelationDirective，找不到时为 null
 */
private fun JsonRelation.toDirective(): RelationDirective? {
    val kindValue = kind?.trim().orEmpty()
    val resolved = RelationKind.entries.firstOrNull {
        it.name.equals(kindValue, true) || it.label == kindValue
    }
    val d = RelationDirective(
        kind = resolved,
        delta = RelationCodec.sanitizeDelta(delta),
        reason = reason.take(60),
    )
    return if (d.isEmpty) null else d
}
