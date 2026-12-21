package com.rabbitc.aicompanion.core.tool

import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/**
 * 工具调用（function calling）的**桥接层骨架**。
 *
 * 现状：只搭架子、不接任何真实能力。模型请求里不会声明这些工具，客户端也不会执行它们。
 * 这样做的目的：将来要给 AI 加「查公交 / 查地铁 / 查详细地址」等能力时，
 * 只需要在 [ToolRegistry] 里注册实现并打开 [ChatToolGate]，不用再改 prompt / 解析 / 分发这些链路。
 *
 * 设计原则：
 * - **客户端工具 ≠ 服务端工具**：DeepSeek 的 `deepseek_web_search` 是服务端自己执行的，
 *   这里预留的是「模型给出 tool_calls、客户端执行并把结果回填」那一套，两者互不干扰。
 * - **默认全关**：[ChatToolGate.enabled] 默认 false，且每个工具自带 enabled 开关，
 *   避免哪天注册了工具就悄悄开始上传数据。
 * - **失败不打断聊天**：工具执行异常只会返回一条错误结果，绝不让聊天请求崩掉。
 */

/** 一个工具的描述。参数用 JSON Schema，和 OpenAI function calling 对齐。 */
@Serializable
data class ToolSpec(
    val name: String,
    val description: String,
    /** JSON Schema 对象（type/properties/required）。 */
    val parameters: JsonObject,
    /** 单个工具开关；false 时既不声明也不执行。 */
    val enabled: Boolean = false,
    /** 工具目录里的一行短说明；空则取 description 首句。必须短且稳定。 */
    val brief: String = "",
    /** SKILL.md 全文；只有模型明确要求或参数不合法时才追加到历史。 */
    val skill: String = "",
)

/** 模型发起的一次工具调用（从 `tool_calls` 里解析出来）。 */
@Serializable
data class ToolCall(
    val id: String,
    val name: String,
    /** 参数 JSON 字符串（模型给的 arguments）。 */
    val arguments: String,
    /**
     * 发起调用的单聊会话 id；插件用它做会话隔离存储（如棋局进度）。
     * 默认 -1：非会话上下文（解析模型 tool_calls、后台任务）不归属任何会话。
     */
    val conversationId: Long = -1L,
)

/**
 * 插件工具可以直接产出「给用户看的回复」，不再回传 AI。
 *
 * 插件在 handle 的 JSON 结果里带 `direct_reply` 对象即可：
 * ```json
 * {
 *   "ok": true,
 *   "direct_reply": {
 *     "text": "查到的结果",
 *     "html": "<section>...</section>",
 *     "svg": "<svg ...>...</svg>",
 *     "files": [{"name":"结果.txt","content":"..."}],
 *     "components": [{"type":"progress","label":"进度","value":7,"max":10}]
 *   }
 * }
 * ```
 * text / html / svg / files / components 可以任意组合；`ok=false` 时不生效，仍按失败口径处理。
 * components 是富组件（进度条 / 倒计时 / 表单），解析口径见 [RichComponent]。
 *
 * 画布交互工具（棋类 / 骰子等）会额外带 `panel` 对象，并可声明 `panel.record`（bool）：
 * 缺省 false。为 false 时本 [ToolDirectReply] 直接返回 null——结果改由 [toolResultNote]
 * 回传模型用文字转述，不把棋盘 / 战况当成最终回复落库成聊天消息，避免游戏内容泄漏到
 * 对话。真正需要把结果留在对话里的工具（如运势）不带 panel，或显式 `panel.record=true`。
 */
@Serializable
data class ToolDirectReply(
    val text: String = "",
    val html: String = "",
    val svg: String = "",
    val files: List<ToolDirectFile> = emptyList(),
    /** 富组件只在 parse() 里手工取，不参与 kotlinx 序列化（sealed 无 serializer），故标 Transient。 */
    @Transient val components: List<RichComponent> = emptyList(),
) {
    val hasContent: Boolean
        get() = text.isNotBlank() || html.isNotBlank() || svg.isNotBlank() ||
            files.isNotEmpty() || components.isNotEmpty()

    /** 只认正文的地方用：HTML/SVG 还原成 fences，文件给一个可见占位。 */
    fun asMessageText(): String {
        val parts = mutableListOf<String>()
        if (text.isNotBlank()) parts += text.trim()
        if (html.isNotBlank()) parts += fence("html", html)
        if (svg.isNotBlank()) parts += fence("svg", svg)
        files.forEach { parts += "[文件：${it.name}]\n${it.content}" }
        // 富组件在只有文字的场合（列表预览 / 导出）给一个可读摘要，不摊字段名。
        components.forEach { parts += componentSummary(it) }
        return parts.joinToString("\n\n")
    }

    companion object {
        /**
         * 解析。
         * @param raw 原始输入
         */
        fun parse(raw: String): ToolDirectReply? = runCatching {
            val obj = Json.parseToJsonElement(raw).jsonObject
            if (obj["ok"]?.jsonPrimitive?.content == "false") return null
            // 画布交互工具带 panel 时，只有插件显式声明 record=true 才允许 direct_reply
            // 落库成聊天消息；缺省 / false 一律跳过，避免棋盘 / 战况混入对话。
            val panel = obj["panel"]?.jsonObject
            if (panel != null &&
                panel["record"]?.jsonPrimitive?.content?.toBooleanStrictOrNull() != true
            ) return null
            val el = obj["direct_reply"]?.jsonObject ?: return null
            ToolDirectReply(
                text = el["text"]?.jsonPrimitive?.content.orEmpty(),
                html = el["html"]?.jsonPrimitive?.content.orEmpty(),
                svg = el["svg"]?.jsonPrimitive?.content.orEmpty(),
                files = (el["files"] as? JsonArray).orEmpty().mapNotNull { file ->
                    val f = file as? JsonObject ?: return@mapNotNull null
                    val name = f["name"]?.jsonPrimitive?.content?.trim().orEmpty()
                    val content = f["content"]?.jsonPrimitive?.content.orEmpty()
                    if (name.isBlank() || content.isBlank()) null else ToolDirectFile(name, content)
                },
                // 组件既可能在 direct_reply.components，也可能和旧协议一样挂在顶层；两种都收。
                components = RichComponent.parseAll(el.toString()).ifEmpty {
                    RichComponent.parseAll(obj.toString())
                },
            ).takeIf { it.hasContent }
        }.getOrNull()

        /**
         * 组件摘要。
         * @param c 输入参数 c
         */
        private fun componentSummary(c: RichComponent): String = when (c) {
            is RichComponent.Progress -> "[进度] ${c.label} ${c.text.ifBlank { "${c.value}/${c.max}" }}"
            is RichComponent.Countdown -> "[倒计时] ${c.label} ${c.text.ifBlank { c.deadline }}"
            is RichComponent.Form -> "[表单] ${c.title.ifBlank { c.id }}（${c.fields.size} 项）"
        }

        /**
         * 代码围栏。
         * @param type 输入参数 type
         * @param content 正文
         */
        private fun fence(type: String, content: String): String {
            val body = content.trim()
                .removePrefix("```$type").removePrefix("```").removeSuffix("```").trim()
            return "```$type\n$body\n```"
        }
    }
}

@Serializable
data class ToolDirectFile(val name: String, val content: String)

/** 一次工具执行的结果，回填给模型时用 `role=tool, tool_call_id=id`。 */
@Serializable
data class ToolResult(
    val callId: String,
    val name: String,
    val content: String,
    val ok: Boolean = true,
    /**
     * true 表示崩溃 / 超时 / 宿主异常等运行时故障，AI 应说明“工具出错了”。
     * false + [ok]=false 表示工具正常运行后给出的说明性失败（error），AI 应如实转述。
     */
    val systemError: Boolean = false,
    /** 非空表示工具直接回复用户；此时不应再把结果回传 AI。 */
    val directReply: ToolDirectReply? = null,
) {
    companion object {
        /**
         * 失败结果。
         * @param callId 输入参数 callId
         * @param name 名称
         * @param reason 输入参数 reason
         */
        fun failure(callId: String, name: String, reason: String) =
            ToolResult(callId, name, "工具执行失败：$reason", ok = false, systemError = true)
    }
}

/**
 * 工具处理器：真正做事的地方。
 *
 * 目前只有 [UnimplementedHandler]，表示「预留但没实现」。将来接具体能力时，
 * 实现这个接口并注册到 [ToolRegistry] 即可。
 */
fun interface ToolHandler {
    /**
     * 处理。
     * @param call 输入参数 call
     */
    suspend fun handle(call: ToolCall): ToolResult
}

/** 所有工具都还没实现时的占位处理器：明确回一句「未开放」，不伪造数据。 */
object UnimplementedHandler : ToolHandler {
    /**
     * 处理。
     * @param call 输入参数 call
     */
    override suspend fun handle(call: ToolCall): ToolResult =
        ToolResult.failure(call.id, call.name, "该工具尚未开放")
}

/**
 * 工具注册表 + 分发器。
 *
 * 线程安全：注册用同步锁，读取时返回快照。聊天是单协程串行调用，这里主要是防止将来误用。
 */
class ToolRegistry {
    private val lock = Any()
    private val specs = LinkedHashMap<String, ToolSpec>()
    private val handlers = LinkedHashMap<String, ToolHandler>()

    /** 注册一个工具；同名的覆盖。 MUST 显式传 enabled=true 才会对外声明。 */
    fun register(spec: ToolSpec, handler: ToolHandler = UnimplementedHandler) {
        synchronized(lock) {
            specs[spec.name] = spec
            handlers[spec.name] = handler
        }
    }

    /** 当前对外声明的工具（已开启的）。未开启的不出现在请求里。 */
    fun enabledSpecs(): List<ToolSpec> = synchronized(lock) {
        specs.values.filter { it.enabled }.toList()
    }

    /** 声明给模型的 `tools` 数组；一条都没开时返回 null，不往请求里塞空数组。 */
    fun toolsJson(): String? {
        val list = enabledSpecs()
        if (list.isEmpty()) return null
        val json = Json { ignoreUnknownKeys = true }
        return buildString {
            append('[')
            list.forEachIndexed { index, spec ->
                if (index > 0) append(',')
                val params = spec.parameters.toString()
                append(
                    buildJsonObject {
                        put("type", "function")
                        putJsonObject("function") {
                            put("name", spec.name)
                            put("description", spec.description)
                            // parameters 已经是 JsonObject，直接塞进去
                            putJsonObject("parameters") {
                                json.parseToJsonElement(params).let { el ->
                                    require(el is JsonObject)
                                    el.entries.forEach { (k, v) -> put(k, v) }
                                }
                            }
                        }
                    }.toString(),
                )
            }
            append(']')
        }
    }

    /**
     * 常驻稳定区的工具目录：只有「工具名 + 一句话用途」。
     *
     * 这是延迟加载的关键：完整 schema / SKILL.md 不进 system，只有这张短表进。
     * 顺序按 name 排，插件开关不变时逐字节稳定，DeepSeek 的前缀缓存才能命中。
     */
    fun catalogText(): String = synchronized(lock) {
        val lines = specs.values.filter { it.enabled }
            .sortedBy { it.name }
            .take(MAX_CATALOG_TOOLS)
            .joinToString("\n") { spec ->
                val brief = spec.brief.ifBlank { shortBrief(spec.description) }
                "- ${spec.name}：${brief}"
            }
        // 对所有工具（含用户自定义插件）统一声明调用意愿，避免模型只认内置工具或只用文字推脱。
        // 这句话只随插件开关变化，不逐轮变，不破坏前缀缓存。
        if (lines.isEmpty()) lines else lines + "\n以上是你能真正调用的工具；用户提出对应请求时，用 tool_calls 里的 invoke 调用，不要只说你在做或说你没这个能力。"
    }

    /** 模型请求看用法时返回 SKILL 全文；没登记时返回空串，不伪造说明。 */
    fun skillOf(name: String): String = synchronized(lock) { specs[name]?.skill.orEmpty() }

    /** 失败口径里的「无法获取 XXX」用短名，不让模型去猜技术细节。 */
    fun briefOf(name: String): String = synchronized(lock) {
        specs[name]?.let { it.brief.ifBlank { shortBrief(it.description) } }.orEmpty()
    }

    /**
     * 生成规格。
     * @param name 名称
     */
    fun specOf(name: String): ToolSpec? = synchronized(lock) { specs[name] }

    /**
     * 调用前的最小参数校验：只查 required 与基本类型。
     *
     * 不合法时不要把错误丢给模型猜——把 SKILL 追加到历史尾部让它重填，
     * 这样不会改动请求开头的缓存前缀。
     */
    fun validateArgs(name: String, rawArgs: String): String? {
        val spec = specOf(name) ?: return "未登记的工具：$name"
        val args = runCatching { Json.parseToJsonElement(rawArgs.ifBlank { "{}" }) }.getOrNull()
            as? JsonObject ?: return "参数必须是 JSON 对象"
        val schema = spec.parameters
        val required = (schema["required"] as? JsonArray).orEmpty()
            .mapNotNull { (it as? JsonPrimitive)?.content }
        val missing = required.filter { !args.containsKey(it) }
        if (missing.isNotEmpty()) return "缺少参数：${missing.joinToString("、")}"
        val properties = (schema["properties"] as? JsonObject).orEmpty()
        for ((key, value) in args) {
            val expected = (properties[key] as? JsonObject)?.get("type")
                ?.let { (it as? JsonPrimitive)?.content } ?: continue
            val actual = when (value) {
                is JsonPrimitive -> if (value.isString) "string" else "number"
                is JsonArray -> "array"
                is JsonObject -> "object"
                else -> continue
            }
            if (expected == "number" && actual == "number") continue
            if (expected == "integer" && actual == "number") continue
            if (expected == "boolean" && actual == "number") continue
            if (expected != actual) return "参数 $key 应为 $expected"
        }
        return null
    }

    /** 把模型给的参数解析成调用列表；不认识的工具体验上直接丢弃，不执行。 */
    fun parseCalls(rawToolCalls: String?): List<ToolCall> {
        if (rawToolCalls.isNullOrBlank()) return emptyList()
        val json = Json { ignoreUnknownKeys = true; isLenient = true }
        return runCatching {
            val arr = json.parseToJsonElement(rawToolCalls) as? kotlinx.serialization.json.JsonArray
                ?: return emptyList()
            arr.mapNotNull { el ->
                val obj = el as? JsonObject ?: return@mapNotNull null
                val id = obj["id"]?.toString()?.trim('"') ?: return@mapNotNull null
                val name = obj["name"]?.toString()?.trim('"') ?: return@mapNotNull null
                val args = obj["arguments"]?.toString().orEmpty()
                ToolCall(id, name, args)
            }
        }.getOrDefault(emptyList())
    }

    /** 清空并重建注册表（插件启用/禁用时刷新用）。 */
    fun clear() = synchronized(lock) {
        specs.clear()
        handlers.clear()
    }

    companion object {
        /** 目录不能比角色设定还长：短表常驻稳定区，长 SKILL 按需追加。 */
        const val MAX_CATALOG_TOOLS = 12
        const val MAX_BRIEF_CHARS = 48
    }

    /** 分发一次调用；找不到工具 / 执行异常都收敛成失败结果，不抛出。 */
    suspend fun dispatch(call: ToolCall): ToolResult {
        val handler = synchronized(lock) { handlers[call.name] } ?: return ToolResult.failure(
            call.id, call.name, "未注册的工具",
        )
        return runCatching { handler.handle(call) }
            .getOrElse { ToolResult.failure(call.id, call.name, it.message ?: "未知错误") }
    }
}

/** 取描述的第一句当短说明，避免整段 SKILL 被塞进目录。 */
private fun shortBrief(description: String): String {
    val first = description.trim().substringBefore('\n').substringBefore('。').substringBefore('.')
    return first.take(ToolRegistry.MAX_BRIEF_CHARS).ifBlank { "工具调用" }
}

/**
 * 聊天请求层的总开关。
 *
 * 这里控制的是「客户端插件工具」：模型在 JSON 回复里给 tool_call，客户端执行后回填。
 * DeepSeek 的服务端联网工具（deepseek_web_search）走另一条 allowTools 路径，互不影响。
 */
object ChatToolGate {
    const val ENABLED = true

    /**
     * 是否声明。
     * @param registry 输入参数 registry
     */
    fun shouldDeclare(registry: ToolRegistry): Boolean = ENABLED && registry.toolsJson() != null
}
