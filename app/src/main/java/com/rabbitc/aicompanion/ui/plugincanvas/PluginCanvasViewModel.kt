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
 *   "buttons": [
 *     {"id":"undo","label":"悔棋","action":"undo"},
 *     {"id":"exit","label":"退出对局","action":"stop","exit":true}
 *   ]
 * }
 * ```
 * 宿主只做三件事：渲染 `direct_reply.svg`；把点击的 0~1 相对坐标用 `tap` 回传；
 * 把 `panel.buttons` 渲染成按钮、`action` 原样回传插件。
 *
 * 为什么不走模型 / ChatViewModel：这类交互是确定性的（点击坐标 / 按钮即指令），
 * 没有自然语言理解需求。直接 dispatch 插件工具省掉联网请求，也自然做到
 * 「中间步骤不落库」——只有 `panel.done=true`（终局）或退出时才把最后一幅画布
 * 作为一条 assistant 消息写进会话。这正对应用户的「除了输了或者退出，不记录会话」。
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

    data class Button(val id: String, val label: String, val args: String, val exit: Boolean)

    data class CanvasState(
        val svg: String = "",
        val text: String = "",
        val done: Boolean = false,
        val buttons: List<Button> = emptyList(),
        /** 交互表单（来自 panel.components 里的 form），由页面渲染成原生输入控件。 */
        val forms: List<RichComponent.Form> = emptyList(),
        val loading: Boolean = true,
    )

    private val _state = MutableStateFlow(CanvasState())
    val state: StateFlow<CanvasState> = _state.asStateFlow()

    private val _event = MutableStateFlow<String?>(null)
    val event: StateFlow<String?> = _event.asStateFlow()

    private var conversationId: Long = 0L
    /** 本幅画布是否已把结果写入会话，避免终局 + 退出重复落两条。 */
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

    /** 执行一段参数并把结果渲染进 state；`panel.done` 时落一条到会话。 */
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
        _state.value = CanvasState(
            svg = parsed.svg,
            text = parsed.text,
            done = parsed.done,
            buttons = parsed.buttons,
            forms = parsed.forms,
            loading = false,
        )
        if (parsed.done && !recorded) recordResult(parsed.svg, parsed.text)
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
     * 1. 若画布有内容且本局未落库，先把最后一幅画布写成一条 assistant 消息；
     * 2. 取工具的 `review`（完整棋谱文本，不改状态）交给调用方去请 AI 评价；
     * 3. 调 `stop` 清掉插件里的对局状态；
     * 4. 回调页面收尾（是否 finish 由调用方决定）。
     *
     * 顺序很关键：review 必须在 stop 之前取，否则棋局已清空、拿不到棋谱。
     */
    fun exit(onReview: (String) -> Unit, onDone: () -> Unit) {
        viewModelScope.launch {
            val s = _state.value
            if (s.svg.isNotBlank() && !recorded) recordResult(s.svg, s.text)
            val review = runCatching { callTool("{\"action\":\"review\"}") }
                .getOrNull().orEmpty()
                .let { raw -> runCatching { Json.parseToJsonElement(raw).jsonObject["review"]?.jsonPrimitive?.content.orEmpty() }.getOrNull().orEmpty() }
            runCatching { callTool("{\"action\":\"stop\"}") }
            if (review.isNotBlank()) onReview(review)
            onDone()
        }
    }

    /** 重新开局：复位落库标记，重新执行 startArgs。 */
    fun restart() {
        viewModelScope.launch {
            recorded = false
            dispatchArgs(startArgs)
        }
    }

    /** 把当前画布写进会话：状态文案 + ```svg 围栏，和 ChatViewModel.directReplyJson 落库格式一致。 */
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

    fun consumeEvent() {
        _event.value = null
    }

    private data class Parsed(
        val ok: Boolean,
        val svg: String,
        val text: String,
        val done: Boolean,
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
            buttons = panel?.get("buttons")?.let { parseButtons(it) }.orEmpty(),
            // 表单优先取 panel.components，兼容放在 direct_reply.components 的旧写法。
            forms = RichComponent.parseAll(panel?.toString() ?: obj.toString())
                .filterIsInstance<RichComponent.Form>()
                .ifEmpty { RichComponent.parseAll(obj.toString()).filterIsInstance<RichComponent.Form>() },
            error = obj["error"]?.jsonPrimitive?.content.orEmpty(),
        )
    }.getOrNull()

    private fun parseButtons(el: JsonElement): List<Button> {
        val arr = el as? JsonArray ?: return emptyList()
        return arr.mapNotNull { item ->
            val o = item as? JsonObject ?: return@mapNotNull null
            val id = o["id"]?.jsonPrimitive?.content?.trim().orEmpty()
            val label = o["label"]?.jsonPrimitive?.content?.trim().orEmpty()
            val action = o["action"]?.jsonPrimitive?.content?.trim().orEmpty()
            if (id.isBlank() || action.isBlank()) return@mapNotNull null
            Button(
                id = id,
                label = label.ifBlank { id },
                args = "{\"action\":\"$action\"}",
                exit = o["exit"]?.jsonPrimitive?.content?.toBooleanStrictOrNull() ?: false,
            )
        }
    }

    companion object {
        fun factory(
            context: Context,
            companionId: Long,
            tool: String,
            startArgs: String,
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                val app = context.applicationContext as CompanionApp
                return PluginCanvasViewModel(
                    AppDatabase.get(app), app.pluginManager, companionId, tool, startArgs,
                ) as T
            }
        }
    }
}
