package com.rabbitc.aicompanion.core.group

import com.rabbitc.aicompanion.core.reply.DsmlToolCall
import com.rabbitc.aicompanion.core.reply.PlaceholderEcho
import com.rabbitc.aicompanion.core.reply.ReplyFile
import com.rabbitc.aicompanion.core.reply.ReplyImage
import com.rabbitc.aicompanion.core.reply.ToolIntent
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * 群聊结构化回复：`{"speak": true, "text": "...", "next": "名字"}`。
 *
 * 核心判断（AGENTS.md §11.5）：**不让模型在正文里写 `@名字`**——它会写 `＠`、`@小兔`、
 * `@小兔糖糖_OvO（`，客户端删不干净。抢下一位说话权改用结构字段 `next`。
 *
 * 解析必须容错，宁可当纯文本也不能因为格式不对中断整轮：
 * - 带 ```json 围栏、前后有废话、`speak` 给了字符串 `"true"`；
 * - 输出被截断（此时当 speak=true，正文取已生成的部分）；
 * - 中转站不支持 `response_format` 时退路是正文后一行哨兵 `<<NEXT:名字>>`。
 */
data class GroupReply(
    val speak: Boolean,
    val text: String,
    /** 抢下一位说话权：名字；解析不到就是空串（**绝不因为对不上名字而中断整轮**）。 */
    val next: String = "",
    /** 模型声称自己不说话的说明（仅供 debug 日志，不落库）。 */
    val reason: String = "",
    /** 群聊里也可以一次调用多个插件工具。 */
    val toolCalls: List<ToolIntent> = emptyList(),
    /**
     * 这一句附带的图（群里一次最多一张，由提示词约束、解析端限 2 张兜底）。
     * 落库时由编排器转成 ```svg / ```html 围栏拼进正文，复用聊天页既有的渲染路径。
     */
    val images: List<ReplyImage> = emptyList(),
    /**
     * 这一句附带的纯文本文件（公式 / 推导写成 md 就走这里）。
     * 落库时由编排器存成附件卡片，和单聊 [ReplyFile] 完全同一口径。
     */
    val files: List<ReplyFile> = emptyList(),
) {
    companion object {
        /** 单张群聊图的源码上限：够画一张中等复杂 SVG，又不至于把上下文刷爆。 */
        private const val GROUP_IMAGE_CHARS = 60_000

        /** 单个文本文件内容上限：和单聊一致，避免一份超大输出拖垮数据库。 */
        private const val GROUP_FILE_CHARS = 200_000

        /** 哨兵行：`<<NEXT:小兔>>`，整行匹配，落库前剥掉。 */
        val SENTINEL = Regex("<<\\s*NEXT\\s*[:：]\\s*([^>\\n]{0,40})>>", RegexOption.IGNORE_CASE)

        /** 从第一个 `{` 截到最后一个 `}`：中间夹着花括号的正文也不会被截半。 */
        private val JSON_SPAN = Regex("\\{.*\\}", RegexOption.DOT_MATCHES_ALL)

        /** 被截断的 JSON：开了 `{` 和 `"text"` 但没有收尾（max_tokens 用完时很常见）。 */
        private val JSON_UNCLOSED = Regex("\\{(?=\\s*\"speak\").*", RegexOption.DOT_MATCHES_ALL)
        private val KEY_SPEAK = Regex("\"speak\"\\s*:\\s*(\"?(true|false)\"?|1|0)", RegexOption.IGNORE_CASE)
        private val KEY_NEXT = Regex("\"next\"\\s*:\\s*\"([^\"]{0,40})\"", RegexOption.IGNORE_CASE)
        private val KEY_REASON = Regex("\"reason\"\\s*:\\s*\"([^\"]{0,60})\"", RegexOption.IGNORE_CASE)
        private val PREFIX = Regex("^\\s*(我是|这里是小?)?[\\u4e00-\\u9fa5A-Za-z0-9_]{0,20}\\s*[：:]\\s*")
        private val AT_SYMBOL = Regex("@|＠")

        /** 全空 = 模型既没说话也没给结构：按「说了但内容空白」处理，交给上层当沉默。 */
        val EMPTY = GroupReply(speak = false, text = "")

        /**
         * 流式过程中从「半截 JSON」里抠正文：播放气泡时不能把 `{"speak": true, "text": "…` 露出来。
         * 只取已经出现的 text 字段内容，其余一律不显示；正文里的提示托词会边流边去掉，
         * 不会出现「先看到托词、播完才消失」的闪烁。
         */
        fun streamPreview(raw: String): String = parseInternal(raw, emptyList(), partial = true).text

        /**
         * 解析一次群聊回复。
         *
         * @param names 群成员名字集合，用来剥离正文里模型自作主张写的「我是XX：」前缀
         */
        fun parse(raw: String, names: Collection<String> = emptyList()): GroupReply {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return EMPTY
            return parseInternal(trimmed, names, partial = false)
        }

        /**
         * 这条原始输出是不是「附件占位符回显」：正文只有 `[图片]` / `[文件]` 这类方括号，
         * 而且没真带 image / file / 工具。和单聊同一口径，命中即判无效、强制重生成。
         * 流式半截（`[文`）不算，避免刚冒头就重发。
         */
        fun isPlaceholderEcho(raw: String, names: Collection<String> = emptyList()): Boolean {
            val r = parse(raw, names)
            return r.speak && r.toolCalls.isEmpty() && r.files.isEmpty() && r.images.isEmpty() &&
                PlaceholderEcho.isEcho(r.text)
        }

        private fun parseInternal(raw: String, names: Collection<String>, partial: Boolean): GroupReply {
            var trimmed = raw.trim()
            // DSML 工具标记：群聊同样归一成 tool_calls，不让 `<｜｜DSML｜｜` 漏进群消息。
            var dsmlTools = emptyList<ToolIntent>()
            if (DsmlToolCall.contains(trimmed)) {
                dsmlTools = DsmlToolCall.parse(trimmed)
                trimmed = DsmlToolCall.strip(trimmed).trim()
                if (trimmed.isEmpty()) return GroupReply(speak = false, text = "", toolCalls = dsmlTools)
            }
            val jsonMatch = JSON_SPAN.find(trimmed) ?: JSON_UNCLOSED.find(trimmed)
            if (jsonMatch != null) {
                val obj = jsonMatch.value
                val speakFlag = KEY_SPEAK.find(obj)
                val text = extractText(obj)
                if (speakFlag == null && text == null) {
                    // 有花括号但不是我们的协议（比如模型在正文里写了一段 JSON 给人看）
                    return plainText(trimmed, names, dsmlTools)
                }
                val speak = speakFlag == null || speakFlag.groupValues[2].equals("true", true) ||
                    speakFlag.groupValues[1] == "1"
                val next = cleanNext(KEY_NEXT.find(obj)?.groupValues?.get(1).orEmpty())
                val reason = KEY_REASON.find(obj)?.groupValues?.get(1).orEmpty()
                val body = stripSentinel(cleanBody(text.orEmpty(), names))
                val tools = parseToolCalls(obj) + dsmlTools
                // 纯图也算开口：只画图、不写正文是合法的（比如「画个梗图」），
                // 不能因为 text 空就当沉默把图丢掉。
                val images = parseImages(obj)
                val files = parseFiles(obj)
                // 纯图 / 纯文件也算开口：只发个文档、正文一句「写好了」都没有时也合法，
                // 不能因为 text 空就当沉默把文件丢掉（和纯图同一口径）。
                return if (speak && body.isBlank() && tools.isEmpty() && images.isEmpty() && files.isEmpty()) {
                    GroupReply(speak = false, text = "", next = "", reason = reason)
                } else {
                    GroupReply(
                        speak = speak, text = body, next = next, reason = reason,
                        toolCalls = tools, images = images, files = files,
                    )
                }
            }

            // 没有 JSON：要么是纯文本，要么是截断在前面。`"speak":false` 走上面分支，这里到不了 false。
            return if (partial) {
                GroupReply(speak = false, text = "", toolCalls = dsmlTools)
            } else {
                plainText(trimmed, names, dsmlTools)
            }
        }

        private fun plainText(
            raw: String,
            names: Collection<String>,
            tools: List<ToolIntent> = emptyList(),
        ): GroupReply {
            val sentinel = SENTINEL.find(raw)
            val next = cleanNext(sentinel?.groupValues?.get(1).orEmpty())
            val body = stripSentinel(cleanBody(raw, names))
            return GroupReply(speak = body.isNotBlank(), text = body, next = next, toolCalls = tools)
        }

        /** 从群聊 JSON 里取 tool_calls；解析失败当没有，绝不打断编排。 */
        private fun parseToolCalls(obj: String): List<ToolIntent> = runCatching {
            val root = Json.parseToJsonElement(obj).jsonObject
            val arr: List<JsonObject> = when (val v = root["tool_calls"]) {
                is JsonArray -> v.mapNotNull { it as? JsonObject }
                is JsonObject -> listOf(v)
                else -> emptyList()
            }
            arr.mapNotNull { call ->
                val action = call["action"]?.jsonPrimitive?.content?.trim().orEmpty()
                val name = call["name"]?.jsonPrimitive?.content?.trim().orEmpty()
                if (action.isBlank() || name.isBlank()) return@mapNotNull null
                val args = when (val value = call["arguments"]) {
                    null -> ""
                    is JsonPrimitive -> value.content
                    else -> value.toString()
                }
                ToolIntent(action, name, args)
            }.take(8)
        }.getOrDefault(emptyList())

        /**
         * 从群聊 JSON 里取 `image` 数组，口径和单聊 [ReplyImage] 完全一致：
         * type 只认 svg / html、content 限长、最多两张。解析失败当没有，绝不打断编排。
         * 群聊一次发言只该画一张，这里放宽到两张是为了兼容模型偶尔不听话。
         */
        private fun parseImages(obj: String): List<ReplyImage> = runCatching {
            val root = Json.parseToJsonElement(obj).jsonObject
            when (val v = root["image"]) {
                is JsonArray -> v.mapNotNull { it as? JsonObject }
                is JsonObject -> listOf(v)
                else -> emptyList()
            }.mapNotNull { img ->
                val type = img["type"]?.jsonPrimitive?.content?.trim()?.lowercase().orEmpty()
                val content = img["content"]?.jsonPrimitive?.content?.trim().orEmpty()
                if ((type != "svg" && type != "html") || content.isBlank()) null
                else ReplyImage(type, content.take(GROUP_IMAGE_CHARS))
            }.take(2)
        }.getOrDefault(emptyList())

        /**
         * 从群聊 JSON 里取 `file` 数组，口径和单聊 [ReplyFile] 一致：
         * name 去掉路径字符、限长，content 限长，最多五个。解析失败当没有，绝不打断编排。
         * 公式 / 推导写成 .md 放进这里，客户端会渲染成排版。
         */
        private fun parseFiles(obj: String): List<ReplyFile> {
            val strict = runCatching {
                val root = Json.parseToJsonElement(obj).jsonObject
                when (val v = root["file"]) {
                    is JsonArray -> v.mapNotNull { it as? JsonObject }
                    is JsonObject -> listOf(v)
                    else -> emptyList()
                }.mapNotNull { file ->
                    val name = file["name"]?.jsonPrimitive?.content ?: ""
                    val content = file["content"]?.jsonPrimitive?.content ?: ""
                    buildFile(name, content)
                }
            }.getOrNull()
            if (!strict.isNullOrEmpty()) return strict.take(5)

            // 严格解析失败：多半是公式里的 LaTeX 反斜杠没转义（"\int" 不是合法 JSON 转义），
            // 整段 JsonObject 都会挂。手工从 file 数组的每个 {...} 里抠 name / content，
            // 未知转义原样保留反斜杠——公式不能丢，和单聊 BareFileJson 同一口径。
            return extractFileObjects(obj).mapNotNull { buildFile(extractJsonString(it, "name"), extractJsonString(it, "content")) }.take(5)
        }

        /** name 清洗 + content 限额；空内容不当文件。 */
        private fun buildFile(rawName: String, rawContent: String): ReplyFile? {
            val name = rawName.trim().replace(Regex("[\\\\/:*?\"<>|]"), "_").take(60).ifBlank { "输出.txt" }
            val content = rawContent.trim()
            if (content.isEmpty()) return null
            return ReplyFile(name, content.take(GROUP_FILE_CHARS))
        }

        /** 从 JSON 里粗抠每个含 content 的对象片段（容错，不依赖严格解析）。 */
        private fun extractFileObjects(obj: String): List<String> {
            if (!obj.contains("\"content\"")) return emptyList()
            // 以「,{」为界把对象拆开；每段补回花括号交给 extractJsonString 抠字段。
            return obj.split(Regex("\\},\\s*\\{")).mapIndexed { i, part ->
                val withBrace = if (part.startsWith("{")) part else "{$part"
                if (i > 0 && !withBrace.endsWith("}")) "$withBrace}" else withBrace
            }
        }

        /** 从半截 JSON 对象里抠一个字符串字段，未知转义保留反斜杠（LaTeX 公式）。 */
        private fun extractJsonString(raw: String, key: String): String {
            val k = raw.indexOf("\"$key\"")
            if (k < 0) return ""
            val colon = raw.indexOf(':', k + key.length + 2)
            if (colon < 0) return ""
            val quote = raw.indexOf('"', colon + 1)
            if (quote < 0) return ""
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
                            '/' -> sb.append('/')
                            // 不把 \f / \b 当控制字符：公式里 \frac / \box 必须原样保住反斜杠。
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
                    else -> { sb.append(c); i++ }
                }
            }
            return sb.toString()
        }

        /** 取 `"text"` 字段；被截断（没有闭合引号）时取到末尾。 */
        private fun extractText(obj: String): String? {
            val key = obj.indexOf("\"text\"")
            if (key < 0) return null
            val colon = obj.indexOf(':', key + 6)
            if (colon < 0) return null
            val quote = obj.indexOf('"', colon + 1)
            // `"text": null` 之类的写法直接当没有
            if (quote < 0 || obj.substring(colon + 1, quote).any { it.isLetter() }) return null
            val sb = StringBuilder()
            var i = quote + 1
            var closed = false
            while (i < obj.length) {
                val c = obj[i]
                when {
                    c == '\\' && i + 1 < obj.length -> {
                        val n = obj[i + 1]
                        when (n) {
                            'n' -> sb.append('\n')
                            't' -> sb.append('\t')
                            'r' -> sb.append('\r')
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            'u' -> {
                                val hex = obj.substring(i + 2, minOf(i + 6, obj.length))
                                val code = hex.toIntOrNull(16)
                                if (code != null) sb.append(code.toChar())
                                i += 4
                            }
                            else -> sb.append(n)
                        }
                        i += 2
                    }
                    c == '"' -> {
                        closed = true
                        break
                    }
                    else -> {
                        sb.append(c)
                        i++
                    }
                }
            }
            if (!closed) return sb.toString()
            return if (sb.isBlank()) null else sb.toString()
        }

        /** 正文清洗：去掉「我是XX：」前缀与 @ 符号；`next` 只是抢话权，不算正文。 */
        private fun cleanBody(raw: String, names: Collection<String>): String {
            var body = raw.trim()
            if (body.startsWith("```")) {
                body = body.removePrefix("```json").removePrefix("```JSON").removePrefix("```").trim()
            }
            val prefix = PREFIX.find(body)
            if (prefix != null) {
                val head = prefix.value.trim().removeSuffix("：").removeSuffix(":")
                val looksLikeSelfIntro = names.any { head.contains(it) } ||
                    head.endsWith("说") || head.startsWith("我是")
                if (looksLikeSelfIntro) body = body.removePrefix(prefix.value).trim()
            }
            // 模型偶尔还是会写 @：不给它当语法，直接抹掉符号，名字留着（读起来像是叫了对方一声）
            body = AT_SYMBOL.replace(body, "")
            // 模型有时会把「系统托词」原样吐出来：截掉整句带提示的话（整轮观感全靠这一步）
            body = PROMPT_LEAK.replace(body, "")
            // 「不完整的括号 + 提示词」会留下半截「（现在轮到你说话了，」，把没配平的残句清掉
            body = PROMPT_RESIDUE.replace(body, "")
            return body.replace(Regex("\n{3,}"), "\n\n").trim()
        }

        /** 整句 / 整行里带「按上面的格式」「轮到你说话」这种提示味道的，直接丢掉。 */
        private val PROMPT_LEAK = Regex(
            "[（(][^（()）]*(轮到你说话|按上面的格式|输出\\s*JSON|speak=true|这一轮你必须|别附和|回我)[^（()）]*[)）]",
            RegexOption.IGNORE_CASE,
        )

        /** 残留：没配平的括号 + 提示词尾巴，一直到句末标点。 */
        private val PROMPT_RESIDUE = Regex(
            "[（(][^（(）)]*(轮到你说话|按上面的格式|输出\\s*JSON|这一轮你必须)[^。！？\\n]*[。！？]?",
            RegexOption.IGNORE_CASE,
        )

        private fun stripSentinel(raw: String): String =
            raw.replace(SENTINEL, "").lines().joinToString("\n") { it.trimEnd() }.trim()

        private fun cleanNext(raw: String): String =
            raw.trim().trim('@', '＠', ' ', '\n', '"', '，', ',', '。', '.', '：', ':')
                .take(20)
    }
}
