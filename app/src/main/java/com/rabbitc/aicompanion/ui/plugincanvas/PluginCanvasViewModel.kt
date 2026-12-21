package com.rabbitc.aicompanion.ui.plugincanvas

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.rabbitc.aicompanion.CompanionApp
import com.rabbitc.aicompanion.core.data.db.AppDatabase
import com.rabbitc.aicompanion.core.data.db.ConversationEntity
import com.rabbitc.aicompanion.core.data.db.MessageEntity
import com.rabbitc.aicompanion.core.plugin.PluginManager
import com.rabbitc.aicompanion.core.tool.RichComponent
import com.rabbitc.aicompanion.core.tool.ToolCall
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.jsonPrimitive
import java.util.UUID

/**
 * 插件画布页的通用状态与逻辑。
 *
 * 这一层**不认识任何具体游戏或业务**，只遵循一份通用插件协议，因此任何
 * 「渲染插件 SVG + 点击画布回传相对坐标 + 自定义操作按钮」的插件都能复用：
 *
 * 工具返回的 JSON 顶层带 `panel` 对象：
 * ```json
 * "panel": {
 *   "text": "状态文案（显示在画布下方）",
 *   "done": false,
 *   "record": false,
 *   "buttons": [
 *     {"id":"undo","label":"悔棋","action":"undo"},
 *     {"id":"exit","label":"退出对局","action":"stop","exit":true}
 *   ]
 * }
 * ```
 * 宿主只做三件事：渲染 `direct_reply.svg`；把点击的 0~1 相对坐标用 `tap` 回传；
 * 把 `panel.buttons` 渲染成按钮、`action` 原样回传插件。
 *
 * [Panel.record] 由插件声明「终局是否把画布写进会话」，宿主不硬编码任何具体插件：
 * 缺省 false（不落库）——棋类对弈的棋盘 / 战况只作为「会话记录」留在画布页，退出后
 * 由宿主请 AI 复盘点评（只有点评进会话），聊天记录里不会混进棋盘。一次性工具若确实
 * 需要把结果留在对话里，由插件自己声明 `record=true`。中间步骤与中途退出始终不落库。
 *
 * 为什么不走模型 / ChatViewModel：这类交互是确定性的（点击坐标 / 按钮即指令），
 * 没有自然语言理解需求。直接 dispatch 插件工具省掉联网请求。
 *
 * 会话里的画布状态仍存插件的 host_chat_set（按会话隔离），和聊天里模型调同一工具
 * 看到的是同一份状态。
 *
 * @param tool 工具名（插件 spec 里的 name）。
 * @param startArgs 进页面时执行的开局参数 JSON。
 */
class PluginCanvasViewModel(
    private val db: AppDatabase,
    private val manager: PluginManager,
    private val companionId: Long,
    private val tool: String,
    private val startArgs: String,
) : ViewModel() {

    /**
     * 画布操作按钮。
     *
     * [args] 是点击时原样回传工具的 JSON 字符串，由插件声明（缺省由 `action` 拼出）；
     * [icon] 是插件 SVG 里 `<path d="...">` 的数据，由 [PluginCanvasActivity] 渲染成按钮图标；
     * [style] 取 `primary` / `danger` / `normal`，只决定文字颜色，危险色不参与换肤。
     */
    data class Button(
        val id: String,
        val label: String,
        val args: String,
        val exit: Boolean,
        val icon: String = "",
        val style: String = "normal",
    )

    /**
     * CanvasState 类。
     */
    data class CanvasState(
        val svg: String = "",
        val text: String = "",
        val done: Boolean = false,
        val buttons: List<Button> = emptyList(),
        /** 交互表单（来自 panel.components 里的 form），由页面渲染成原生输入控件。 */
        val forms: List<RichComponent.Form> = emptyList(),
        /**
         * 会话记录：把每一步的 `panel.text` 逐条累积，供画布页以列表展示整段交互，
         * 不再只显示最后一条状态。连续重复文案不重复入列（如重复点空白画布）。
         */
        val records: List<String> = emptyList(),
        /** 插件在 panel.record 声明的终局落库意图；仅当 done && record 才写会话。 */
        val record: Boolean = false,
        val loading: Boolean = true,
    )

    private val _state = MutableStateFlow(CanvasState())
    val state: StateFlow<CanvasState> = _state.asStateFlow()

    private val _event = MutableStateFlow<String?>(null)
    val event: StateFlow<String?> = _event.asStateFlow()

    private var conversationId: Long = 0L
    /** 本幅画布是否已按插件声明落库，避免终局 + 退出重复写两条。 */
    private var recorded = false

    init {
        viewModelScope.launch {
            conversationId = ensureConversation()
            dispatchArgs(startArgs)
        }
    }

    /** 单聊一个角色一段会话：没有就建，和 ChatViewModel.ensureConversation 同一口径。 */
    private suspend fun ensureConversation(): Long {
        db.conversationDao().getLatest(companionId)?.let { return it.id }
        val companion = db.companionDao().getById(companionId)
        val created = ConversationEntity(
            companionId = companionId,
            title = "与${companion?.name.orEmpty()}的对话",
        )
        return db.conversationDao().upsert(created)
    }

    /** 直接调用插件工具，拿 raw JSON；不经模型、不落库。 */
    private suspend fun callTool(arguments: String): String = withContext(Dispatchers.IO) {
        manager.registry.dispatch(
            ToolCall(
                id = UUID.randomUUID().toString(),
                name = tool,
                arguments = arguments,
                conversationId = conversationId,
            ),
        ).content
    }

    /** 执行一段参数并把结果渲染进 state；仅当插件声明 panel.record 且终局时落一条。 */
    private suspend fun dispatchArgs(arguments: String) {
        _state.value = _state.value.copy(loading = true)
        val raw = runCatching { callTool(arguments) }.getOrNull().orEmpty()
        val parsed = parse(raw)
        if (parsed == null) {
            _event.value = "画布暂不可用，请检查插件是否已启用"
            _state.value = _state.value.copy(loading = false)
            return
        }
        if (!parsed.ok && parsed.error.isNotBlank()) {
            _event.value = parsed.error
            _state.value = _state.value.copy(loading = false)
            return
        }
        // 累积会话记录：只记非空文案，连续重复不入列；重新开局时上面已清空。
        val records = _state.value.records.toMutableList()
        if (parsed.text.isNotBlank() && records.lastOrNull() != parsed.text) {
            records += parsed.text
        }
        _state.value = CanvasState(
            svg = parsed.svg,
            text = parsed.text,
            done = parsed.done,
            buttons = parsed.buttons,
            forms = parsed.forms,
            records = records,
            record = parsed.record,
            loading = false,
        )
        // 落库完全由插件的 panel.record 声明决定：缺省 false，取消对弈一律不进会话。
        if (parsed.done && parsed.record && !recorded) recordResult(parsed.svg, parsed.text)
    }

    /** 画布点击：nx/ny 是相对画布 SVG viewBox 的 0~1 坐标。 */
    fun tap(nx: Float, ny: Float) {
        val s = _state.value
        if (s.loading || s.done) return
        viewModelScope.launch {
            dispatchArgs("{\"action\":\"tap\",\"nx\":$nx,\"ny\":$ny}")
        }
    }

    /** 点击 `panel.buttons` 里的按钮：原样回传它的 args；标记为 exit 的走收尾流程。 */
    fun clickButton(button: Button, onReview: (String) -> Unit, onDone: () -> Unit) {
        if (button.exit) {
            exit(onReview, onDone)
            return
        }
        if (_state.value.loading) return
        viewModelScope.launch { dispatchArgs(button.args) }
    }

    /**
     * 提交表单：把用户填的字段值按 `{"action":...,"values":{...}}` 回传工具。
     * 和按钮走同一条 dispatch 链（不经模型、中间不落库），插件用 action 分发处理。
     */
    fun submitForm(form: RichComponent.Form, values: Map<String, String>) {
        if (_state.value.loading || _state.value.done) return
        val args = buildJsonObject {
            put("action", form.action)
            put("values", buildJsonObject {
                form.fields.forEach { field ->
                    put(field.key, values[field.key]?.take(200).orEmpty())
                }
            })
        }.toString()
        viewModelScope.launch { dispatchArgs(args) }
    }

    /**
     * 退出编排：
     * 1. 取工具的 `review`（完整棋谱文本，不改状态）交给调用方去请 AI 评价；
     * 2. 调 `stop` 清掉插件里的对局状态；
     * 3. 回调页面收尾（是否 finish 由调用方决定）。
     *
     * 退出本身**不写一条到会话**：中途退出不落棋盘消息，避免「新开一盘」这类开局提示
     * 混进聊天记录；终局是否落库由插件的 panel.record 声明决定（见 dispatchArgs），宿主
     * 不硬编码。顺序很关键：review 必须在 stop 之前取，否则棋局已清空、拿不到棋谱。
     */
    fun exit(onReview: (String) -> Unit, onDone: () -> Unit) {
        viewModelScope.launch {
            val review = runCatching { callTool("{\"action\":\"review\"}") }
                .getOrNull().orEmpty()
                .let { raw -> runCatching { Json.parseToJsonElement(raw).jsonObject["review"]?.jsonPrimitive?.content.orEmpty() }.getOrNull().orEmpty() }
            runCatching { callTool("{\"action\":\"stop\"}") }
            if (review.isNotBlank()) onReview(review)
            onDone()
        }
    }

    /** 重新开局：复位落库标记、清空上一局的会话记录，再执行 startArgs。 */
    fun restart() {
        viewModelScope.launch {
            recorded = false
            _state.value = _state.value.copy(records = emptyList())
            dispatchArgs(startArgs)
        }
    }

    /**
     * 按插件声明把终局画布写进会话：状态文案 + ```svg 围栏，和
     * [com.rabbitc.aicompanion.ui.chat.ChatViewModel] 的 directReplyJson 落库格式一致。
     * 只在 `panel.record=true` 且终局时被调用，见 dispatchArgs。
     */
    private suspend fun recordResult(svg: String, text: String) {
        if (conversationId <= 0L) return
        recorded = true
        withContext(Dispatchers.IO) {
            val content = buildString {
                if (text.isNotBlank()) append(text.trim())
                if (svg.isNotBlank()) {
                    if (isNotBlank()) append("\n\n")
                    append("```svg\n").append(svg.trim()).append("\n```")
                }
            }
            if (content.isBlank()) return@withContext
            db.messageDao().upsert(
                MessageEntity(conversationId = conversationId, role = "assistant", content = content),
            )
            db.conversationDao().touch(conversationId)
        }
    }

    /**
     * consumeEvent相关处理。
     */
    fun consumeEvent() {
        _event.value = null
    }

    /**
     * Parsed 类。
     */
    private data class Parsed(
        val ok: Boolean,
        val svg: String,
        val text: String,
        val done: Boolean,
        val record: Boolean,
        val buttons: List<Button>,
        val forms: List<RichComponent.Form>,
        val error: String,
    )

    /** 只认通用 `panel` 协议；没有 panel 时按「非终局、无按钮」处理，不崩。 */
    private fun parse(raw: String): Parsed? = runCatching {
        val obj = Json.parseToJsonElement(raw).jsonObject
        val ok = obj["ok"]?.jsonPrimitive?.content?.toBooleanStrictOrNull() ?: true
        val direct = obj["direct_reply"]?.jsonObject
        val panel = obj["panel"]?.jsonObject
        Parsed(
            ok = ok,
            svg = direct?.get("svg")?.jsonPrimitive?.content.orEmpty(),
            text = panel?.get("text")?.jsonPrimitive?.content.orEmpty()
                ?: direct?.get("text")?.jsonPrimitive?.content.orEmpty().orEmpty(),
            done = panel?.get("done")?.jsonPrimitive?.content?.toBooleanStrictOrNull() ?: false,
            // record 缺省 false：插件不声明就一律不落库，避免任何棋盘 / 战况泄漏到对话。
            record = panel?.get("record")?.jsonPrimitive?.content?.toBooleanStrictOrNull() ?: false,
            buttons = panel?.get("buttons")?.let { parseButtons(it) }.orEmpty(),
            // 表单优先取 panel.components，兼容放在 direct_reply.components 的旧写法。
            forms = RichComponent.parseAll(panel?.toString() ?: obj.toString())
                .filterIsInstance<RichComponent.Form>()
                .ifEmpty { RichComponent.parseAll(obj.toString()).filterIsInstance<RichComponent.Form>() },
            error = obj["error"]?.jsonPrimitive?.content.orEmpty(),
        )
    }.getOrNull()

    /**
     * 解析Buttons。
     *
     * @param el el
     * @return List<Button> 类型结果
     */
    private fun parseButtons(el: JsonElement): List<Button> {
        val arr = el as? JsonArray ?: return emptyList()
        return arr.mapNotNull { item ->
            val o = item as? JsonObject ?: return@mapNotNull null
            val id = o["id"]?.jsonPrimitive?.content?.trim().orEmpty()
            val label = o["label"]?.jsonPrimitive?.content?.trim().orEmpty()
            val action = o["action"]?.jsonPrimitive?.content?.trim().orEmpty()
            val customArgs = buttonArgs(o)
            // 有自定义 args 就不需要 action；否则必须有 action 才能拼出默认回传参数。
            if (id.isBlank() || (customArgs == null && action.isBlank())) return@mapNotNull null
            val style = o["style"]?.jsonPrimitive?.content?.trim().orEmpty().lowercase()
            Button(
                id = id,
                label = label.ifBlank { id },
                args = customArgs ?: "{\"action\":\"$action\"}",
                exit = o["exit"]?.jsonPrimitive?.content?.toBooleanStrictOrNull() ?: false,
                icon = o["icon"]?.jsonPrimitive?.content?.trim().orEmpty(),
                style = if (style in setOf("primary", "danger")) style else "normal",
            )
        }
    }

    /**
     * 读取按钮的自定义回传参数。接受两种写法：JSON 字符串 `"args":"{\"notation\":\"d20\"}"`
     * 或直接对象 `"args":{...}`。统一序列化成字符串交给 `dispatchArgs` 原样回传工具。
     */
    private fun buttonArgs(o: JsonObject): String? = runCatching {
        when (val el = o["args"]) {
            null -> null
            else -> when {
                el is JsonObject -> el.toString()
                el is JsonPrimitive && el.isString -> {
                    val raw = el.content.trim()
                    // 校验是合法 JSON 对象，避免把垃圾字符串回传插件。
                    if (raw.startsWith("{") && Json.parseToJsonElement(raw) is JsonObject) raw else null
                }
                else -> null
            }
        }
    }.getOrNull()

    companion object {
        /**
         * 构造 ViewModelProvider.Factory。
         * 统一封装依赖注入入口。
         *
         * @param context 上下文
         * @param companionId 角色标识
         * @param tool tool
         * @param startArgs startArgs
         * @return ViewModelProvider.Factory 类型结果
         */
        fun factory(
            context: Context,
            companionId: Long,
            tool: String,
            startArgs: String,
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            /**
             * 创建 ViewModel 实例并注入依赖。
             * 把数据库等共享依赖集中注入，避免各 ViewModel 自行获取。
             *
             * @param modelClass ViewModel 类型
             * @return T 类型结果
             */
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                val app = context.applicationContext as CompanionApp
                return PluginCanvasViewModel(
                    AppDatabase.get(app), app.pluginManager, companionId, tool, startArgs,
                ) as T
            }
        }
    }
}
