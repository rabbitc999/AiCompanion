package com.rabbitc.aicompanion.core.tool

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * `direct_reply` 的富组件：进度条 / 表单 / 倒计时。
 *
 * 为什么单独建模而不是让插件直接写 HTML：HTML 要渲染就得开 WebView + JS，
 * 而聊天气泡里的 WebView 明确不注入 `@JavascriptInterface`（模型输出等于不可信输入）。
 * 组件走「结构化数据 + 白名单类型」：宿主自己按类型画原生 View 或自包含 SVG，
 * 插件碰不到宿主能力，提交/超时也只能经既有的工具 dispatch 回传。
 *
 * 协议（放在 `direct_reply.components` 或工具结果的 `panel.components`）：
 * ```json
 * {"type":"progress","id":"p","label":"任务进度","value":7,"max":10,"text":"7/10"}
 * {"type":"countdown","id":"c","label":"距离开始","deadline":"2026-12-20T10:00:00+08:00","text":"还有 2 天"}
 * {"type":"form","id":"f","title":"点单","action":"order","fields":[
 *   {"key":"drink","label":"饮品","type":"choice","options":["咖啡","茶"],"default":"咖啡"},
 *   {"key":"note","label":"备注","type":"text","default":""}
 * ],"submit":"提交"}
 * ```
 *
 * 解析严格限流：组件 / 字段 / 选项都有上限，超长文本直接截断，未知类型整条丢弃。
 * 这样插件就算被恶意构造，也撑不爆一轮回复的预算。
 */
sealed class RichComponent {
    abstract val id: String

    /** 进度条：value/max 由插件算好，宿主只按比例画，不做任何时间/状态推断。 */
    data class Progress(
        override val id: String,
        val label: String,
        val value: Int,
        val max: Int,
        val text: String,
    ) : RichComponent()

    /** 倒计时：deadline 是 ISO-8601 时间；text 是插件给的可读兜底（宿主不自己算剩余）。 */
    data class Countdown(
        override val id: String,
        val label: String,
        val deadline: String,
        val text: String,
    ) : RichComponent()

    /** 表单字段：choice 走单选芯片，text 走输入框；不支持富文本 / 文件上传。 */
    data class Field(
        val key: String,
        val label: String,
        val type: String,
        val options: List<String>,
        val default: String,
    )

    /** 表单：提交时把字段值拼成 JSON，作为 `{"action":action,"values":{...}}` 回传工具。 */
    data class Form(
        override val id: String,
        val title: String,
        val action: String,
        val fields: List<Field>,
        val submit: String,
    ) : RichComponent()

    companion object {
        private const val MAX_COMPONENTS = 8
        private const val MAX_FIELDS = 6
        private const val MAX_OPTIONS = 12
        private const val MAX_TEXT = 120
        private const val MAX_KEY = 40

        private val json = Json { ignoreUnknownKeys = true; isLenient = true }

        /**
         * 从 `components` 数组解析组件；非数组 / 超限 / 未知类型都安全降级为空或部分列表。
         * 纯 JVM 函数，不碰 Android，便于单测。
         */
        fun parseAll(raw: String): List<RichComponent> {
            val arr = runCatching {
                json.parseToJsonElement(raw).jsonObject["components"] as? JsonArray
            }.getOrNull() ?: runCatching {
                json.parseToJsonElement(raw) as? JsonArray
            }.getOrNull() ?: return emptyList()
            return arr.mapNotNull { parseOne(it as? JsonObject ?: return@mapNotNull null) }
                .take(MAX_COMPONENTS)
        }

        /**
         * 转换为字符串。
         * @param o 输入参数 o
         * @param key 键名
         * @param cap 输入参数 cap
         */
        private fun str(o: JsonObject, key: String, cap: Int = MAX_TEXT): String =
            o[key]?.jsonPrimitive?.contentOrNull?.trim().orEmpty().take(cap)

        /**
         * 解析单条。
         * @param o 输入参数 o
         */
        private fun parseOne(o: JsonObject): RichComponent? {
            val type = str(o, "type", 20)
            val id = str(o, "id", MAX_KEY).ifBlank { type }
            return when (type) {
                "progress" -> {
                    val max = o["max"]?.jsonPrimitive?.content?.toIntOrNull()?.coerceIn(1, 1_000_000) ?: 100
                    val value = o["value"]?.jsonPrimitive?.content?.toIntOrNull()?.coerceIn(0, max) ?: 0
                    Progress(id, str(o, "label"), value, max, str(o, "text"))
                }
                "countdown" -> Countdown(id, str(o, "label"), str(o, "deadline", MAX_KEY), str(o, "text"))
                "form" -> {
                    val action = str(o, "action", MAX_KEY)
                    if (action.isBlank()) return null // 没有回传动作的表单点了也没处去，直接丢弃
                    val fields = (o["fields"] as? JsonArray).orEmpty()
                        .mapNotNull { it as? JsonObject }
                        .mapNotNull(::parseField)
                        .take(MAX_FIELDS)
                    if (fields.isEmpty()) return null
                    Form(id, str(o, "title"), action, fields, str(o, "submit", 20).ifBlank { "提交" })
                }
                else -> null
            }
        }

        /**
         * 解析单个字段。
         * @param o 输入参数 o
         */
        private fun parseField(o: JsonObject): Field? {
            val key = str(o, "key", MAX_KEY)
            if (key.isBlank()) return null
            val raw = str(o, "type", 20).lowercase()
            val type = if (raw == "choice") "choice" else "text" // 未知类型按文本兜底，不丢字段
            val options = (o["options"] as? JsonArray).orEmpty()
                .mapNotNull { it.jsonPrimitive.contentOrNull?.trim()?.take(MAX_TEXT) }
                .filter { it.isNotBlank() }
                .take(MAX_OPTIONS)
            if (type == "choice" && options.isEmpty()) return null
            return Field(key, str(o, "label", MAX_KEY), type, options, str(o, "default"))
        }
    }
}
