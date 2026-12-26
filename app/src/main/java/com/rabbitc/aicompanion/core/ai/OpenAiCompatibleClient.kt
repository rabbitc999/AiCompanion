package com.rabbitc.aicompanion.core.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import android.util.Log
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * OpenAI Compatible 协议客户端（统一非流式请求）。
 *
 * 支持文本与图片（vision）消息、超时与取消；错误按 [AiException] 分类，
 * API Key 仅在请求头中使用，不写日志。流式（SSE）输出已整体移除。
 */
class OpenAiCompatibleClient(
    private val client: OkHttpClient = defaultHttpClient(),
) {
    private val TAG = "AiClient"
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /** 组装请求体（兼容文本与图片分段 content、可选思考模式控制）。 */
    private fun buildRequestBody(
        config: AiEndpointConfig,
        messages: List<ChatMessage>,
        allowTools: Boolean,
        jsonOutput: Boolean,
        webSearch: Boolean,
    ): JsonObject = buildJsonObject {
        put("model", config.model)
        put("messages", buildJsonArray { messages.forEach { add(it.toJsonObject()) } })
        // 温度上限统一由 MAX_TEMPERATURE 约束（与 CLI 的 0.0..=2.0 对齐）；
        // 超过 2.0 不再往请求里发，避免 Invalid Request 与输出退化。
        put("temperature", config.temperature.coerceIn(0.0, MAX_TEMPERATURE))
        put("max_tokens", config.maxOutputTokens)
        // 轻微惩罚，抑制「同一动作/同一句话反复说」的复读机现象
        put("frequency_penalty", FREQUENCY_PENALTY)
        put("presence_penalty", PRESENCE_PENALTY)
        put("stream", false)
        // 联网搜索是 DeepSeek 的 server tool：模型自己决定搜不搜，客户端不执行工具。
        // 其他 OpenAI 兼容服务商不认这组工具，所以只在用户显式勾选时发送。
        if (allowTools && config.supportsWebSearch && webSearch) {
            put(
                "tools",
                buildJsonArray {
                    add(buildJsonObject { put("type", "deepseek_web_search") })
                    add(buildJsonObject { put("type", "deepseek_read_url") })
                },
            )
        }
        // JSON Output：主聊天请求统一声明；真正带联网工具时关闭（服务端只支持 text）。
        if (jsonModeEnabled(allowTools, jsonOutput, webSearch)) {
            put("response_format", buildJsonObject { put("type", "json_object") })
        }
        // 思考模式显式控制（DeepSeek V4 等支持；其他服务商未选择时不发送该字段）
        when (config.thinkingMode) {
            1 -> put("thinking", buildJsonObject { put("type", "disabled") })
            2 -> put("thinking", buildJsonObject { put("type", "enabled") })
        }
    }

    /** 非流式聊天，主聊天、测试连接、记忆提取、画像分析等场景统一走这里。 */
    suspend fun completeChat(
        config: AiEndpointConfig,
        messages: List<ChatMessage>,
        /** 只有主聊天请求才带 server tools；后台任务保持纯文本请求。 */
        allowTools: Boolean = false,
        jsonOutput: Boolean = true,
        webSearch: Boolean = false,
    ): String =
        withContext(Dispatchers.IO) { // 阻塞式 OkHttp 调用必须离开主线程
            val body = buildRequestBody(
                config, messages, allowTools = allowTools,
                jsonOutput = jsonOutput, webSearch = webSearch,
            ).toString()
            val toolsOn = allowTools && config.supportsWebSearch && webSearch
            logd(
                "非流式请求 model=${config.model} url=${normalizeUrl(config.baseUrl)} " +
                    "tools=${if (toolsOn) "web_search" else "none"} " +
                    "messages=${messages.size} bytes=${body.length}",
            )
            logd( "请求体: ${body.take(3000)}")
            val request = Request.Builder()
                .url(normalizeUrl(config.baseUrl))
                .header("Authorization", "Bearer ${config.apiKey}")
                .post(body.toRequestBody("application/json".toMediaType()))
                .build()
            val call = client.newCall(request)
            try {
                call.execute().use { response ->
                    val errBody = response.body?.string().orEmpty()
                    if (!response.isSuccessful) {
                        loge( "非流式 HTTP ${response.code} ${response.message}: ${errBody.take(1200)}")
                        throw classifyHttpError(response.code, errBody)
                    }
                    val parsed = json.decodeFromString(ChatCompletionResponse.serializer(), errBody)
                    val msg = parsed.choices.firstOrNull()?.message
                    // 思维链允许留在 JSON 的 reasoning_content 字段里，但无论远端还是本机模型，
                    // content 中残留的 <think>...</think> 一律剥离，绝不进入聊天气泡或历史正文。
                    val content = stripThinking(msg?.content.orEmpty())
                    logd( "非流式完成 chars=${content.length} think=${msg?.reasoningContent?.length ?: 0} body=${content.take(1000)}")
                    content
                }
            } catch (e: IOException) {
                if (call.isCanceled()) throw AiException.Cancelled
                throw AiException.Network("网络错误：${e.message}", e)
            }
        }

    /** 剥离正文里的 `<think>...</think>` 思考段；未闭合的 `<think>` 视为整段思考一并丢弃。 */
    internal fun stripThinking(raw: String): String {
        val out = StringBuilder(raw.length)
        var rest = raw
        while (true) {
            val start = rest.indexOf("<think>")
            if (start < 0) break
            out.append(rest, 0, start)
            val end = rest.indexOf("</think>", start + 7)
            if (end < 0) return out.toString().trim()
            rest = rest.substring(end + 8)
        }
        out.append(rest)
        return out.toString().trim()
    }

    /**
     * 主聊天统一走 JSON Output；后台任务保持普通文本请求。
     *
     * 联网 server tool 是例外：DeepSeek 明确返回
     * `response_format: only text is supported together with deepseek_web_search`，
     * 所以开启联网时只靠 prompt，不能同时声明 response_format。
     */
    private fun jsonModeEnabled(
        allowTools: Boolean,
        jsonOutput: Boolean,
        webSearch: Boolean,
    ): Boolean = allowTools && jsonOutput && !webSearch

    /** 单元测试里 android.util.Log 是 stub，包一层避免正常请求日志把测试打挂。 */
    private fun logd(message: String) {
        runCatching { Log.d(TAG, message) }
    }

    /**
     * 输出错误日志，包一层避免单测里 Log 是 stub 时抛异常。
     * @param message 错误文本
     */
    private fun loge(message: String) {
        runCatching { Log.e(TAG, message) }
    }

    companion object {
        /** 温度上限：与 CLI 的 `api.temperature` 区间一致，UI 滑杆 / 角色覆盖 / 导入导出都复用此值。 */
        const val MAX_TEMPERATURE = 2.0
        private const val FREQUENCY_PENALTY = 0.3
        private const val PRESENCE_PENALTY = 0.2

        /**
         * 构造默认 HTTP 客户端。
         * @return OkHttpClient
         */
        private fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build()

        /** 用户可填 `https://host/v1` 或 `https://host/v1/chat/completions`。 */
        fun normalizeUrl(baseUrl: String): String {
            val trimmed = baseUrl.trim().trimEnd('/')
            return if (trimmed.endsWith("/chat/completions")) trimmed else "$trimmed/chat/completions"
        }
    }
}

/** 发起一次请求所需的端点配置（由服务配置解密 Key 后组装）。 */
data class AiEndpointConfig(
    val baseUrl: String,
    val model: String,
    val temperature: Double,
    val maxOutputTokens: Int,
    val apiKey: String,
    /** 0=跟随默认（不发送字段），1=关闭思考，2=开启思考。 */
    val thinkingMode: Int = 0,
    /** 这个端点是否吃得下图片（服务配置里的「支持视觉」），据此决定塞图还是降级成文字。 */
    val supportsVision: Boolean = false,
    /** 是否声明服务端联网搜索工具（DeepSeek 原生的 deepseek_web_search / read_url）。 */
    val supportsWebSearch: Boolean = false,
    /** 是否把文件交给服务商解析；false = 本地抽文本（默认）。 */
    val supportsFileParsing: Boolean = false,
)
