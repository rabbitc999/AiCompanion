package com.rabbitc.aicompanion.core.reply

import com.rabbitc.aicompanion.core.mood.MoodDirective
import com.rabbitc.aicompanion.core.relation.RelationCodec
import com.rabbitc.aicompanion.core.relation.RelationDirective
import com.rabbitc.aicompanion.core.relation.RelationKind
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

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
 * 单聊回复的结构化结果。
 *
 * 协议从「正文 + `<<REL:>>` / `<<MOOD:>>` 哨兵」改成一次 JSON Output：
 * ```json
 * {
 *   "text": "正文",
 *   "silent": false,
 *   "image": [{"type": "svg", "content": "<svg ...>"}],
 *   "file": [{"name": "笔记.md", "content": "..."}],
 *   "second": "可选：连发的第二条，≤40 字",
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
    /** 连发第二条；空 = 只有一条。 */
    val second: String = "",
    val images: List<ReplyImage> = emptyList(),
    val files: List<ReplyFile> = emptyList(),
    val relation: RelationDirective? = null,
    val mood: MoodDirective? = null,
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

    companion object {

        private val json = Json {
            ignoreUnknownKeys = true
            isLenient = true
            coerceInputValues = true
        }

        /** 正文里的旧标记还要剥：历史消息、模型手滑、中转站回退都可能带。 */
        private fun clean(raw: String): String =
            if (raw.isBlank()) "" else RelationDirective.parseAndStrip(raw).first.trim()

        fun parse(raw: String): ChatReply {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return ChatReply("")
            if (MoodDirective.silenceNote(trimmed) != null) {
                return ChatReply("", silent = true)
            }

            parseJson(trimmed)?.let { return it }
            val body = stripFence(trimmed)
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
                    return ChatReply(
                        text = clean(text),
                        second = clean(extractString(body, "second").orEmpty()),
                    )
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
            parseJson(raw)?.let { return it.text.ifBlank { it.second } }
            val body = stripFence(raw)
            // 裸图片 / 裸文件对象都没有可上屏的文字；流式期间别把 JSON 露出来
            if (BareImageJson.parse(body) != null) return ""
            if (BareFileJson.parse(body) != null) return ""

            if (!body.trimStart().startsWith("{")) return clean(body)

            val text = extractString(body, "text") ?: return ""
            return clean(text)
        }

        private fun parseJson(raw: String): ChatReply? {
            val body = stripFence(raw)
            val dto = decode(body) ?: decode(span(body))
                ?: decode(repairEscapes(body)) ?: decode(repairEscapes(span(body)))
                ?: return null

            if (dto.silent) return ChatReply("", silent = true)

            val first = clean(dto.text)
            val second = clean(dto.second.orEmpty())
            val images = dto.image.orEmpty().mapNotNull { it.toReplyImage() }.take(2)
            val files = dto.file.orEmpty().mapNotNull { it.toReplyFile() }.take(5)
            val relation = dto.relation?.toDirective()
            val mood = dto.mood?.toDirective()

            if (first.isBlank() && second.isBlank() && images.isEmpty() && files.isEmpty() &&
                relation == null && mood == null
            ) {
                return null
            }
            return ChatReply(
                text = first.ifBlank { second },
                second = if (first.isBlank()) "" else second,
                images = images,
                files = files,
                relation = relation,
                mood = mood,
            )
        }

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

        /** 形如完整 JSON 对象却没有可识别字段：别把字段名当聊天正文摊出来。 */
        private fun looksLikeJsonObject(raw: String): Boolean {
            val s = raw.trim()
            return s.startsWith("{") && s.endsWith("}") && s.contains(':')
        }

        /** 从第一个 `{` 截到最后一个 `}`，容忍前后夹着「好的，这是 JSON：」这类话。 */
        private fun span(raw: String): String {
            val start = raw.indexOf('{')
            val end = raw.lastIndexOf('}')
            return if (start >= 0 && end > start) raw.substring(start, end + 1) else raw
        }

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
            val parts = raw.split(MoodDirective.SPLIT)
            val first = clean(parts.firstOrNull().orEmpty())
            val second = clean(parts.getOrNull(1).orEmpty())
            return ChatReply(text = first, second = second, relation = relation, mood = mood)
        }
    }
}

@Serializable
private data class JsonReply(
    val text: String = "",
    val silent: Boolean = false,
    val second: String? = null,
    val image: List<JsonImage>? = null,
    val file: List<JsonFile>? = null,
    val relation: JsonRelation? = null,
    val mood: JsonMood? = null,
)

@Serializable
private data class JsonImage(
    val type: String = "",
    val content: String = "",
) {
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
