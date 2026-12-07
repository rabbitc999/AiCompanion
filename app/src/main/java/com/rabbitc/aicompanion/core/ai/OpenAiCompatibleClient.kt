package com.rabbitc.aicompanion.core.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import android.util.Log
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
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
 * OpenAI Compatible 协议客户端。
 *
 * 支持流式（SSE）与非流式输出、超时、取消与可配置重试；
 * 支持文本与图片（vision）消息；错误按 [AiException] 分类，API Key 仅在请求头中使用，不写日志。
 */
class OpenAiCompatibleClient(
    private val client: OkHttpClient = defaultHttpClient(),
) {
    private val TAG = "AiClient"
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    sealed class StreamEvent {
        data class Delta(val text: String) : StreamEvent()
        /** 思考模式思维链增量（仅用于展示「思考中」，不落库）。 */
        data class ReasoningDelta(val text: String) : StreamEvent()
        data class Completed(val fullText: String, val finishReason: String?) : StreamEvent()
    }

    /** 组装请求体（兼容文本与图片分段 content、可选思考模式控制）。 */
    private fun buildRequestBody(
        config: AiEndpointConfig,
        messages: List<ChatMessage>,
        stream: Boolean,
        allowTools: Boolean,
        jsonOutput: Boolean,
        webSearch: Boolean,
    ): JsonObject = buildJsonObject {
        put("model", config.model)
        put("messages", buildJsonArray { messages.forEach { add(it.toJsonObject()) } })
        // 温度上限写死在客户端：实测超过 1.2 后模型容易整段「词语乱序」退化，
        // 而且一旦历史里出现一条这种内容，后面的回复会不断模仿它。
        put("temperature", config.temperature.coerceIn(0.0, MAX_TEMPERATURE))
        put("max_tokens", config.maxOutputTokens)
        // 轻微惩罚，抑制「同一动作/同一句话反复说」的复读机现象
        put("frequency_penalty", FREQUENCY_PENALTY)
        put("presence_penalty", PRESENCE_PENALTY)
        put("stream", stream)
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

    /** 流式聊天。返回增量文本事件流；调用方取消协程即取消请求。 */
    fun streamChat(
        config: AiEndpointConfig,
        messages: List<ChatMessage>,
        maxRetries: Int = 1,
        /** 只有主聊天请求才带 server tools；记忆 / 画像 / 转发等后台任务不带。 */
        allowTools: Boolean = false,
        /** JSON 模式返回空内容时，调用方可以用 false 重试。 */
        jsonOutput: Boolean = true,
        /** 只有用户明确说「帮我搜索」时才声明联网工具。 */
        webSearch: Boolean = false,
    ): Flow<StreamEvent> = flow {
        val body = buildRequestBody(
            config, messages, stream = true, allowTools = allowTools,
            jsonOutput = jsonOutput, webSearch = webSearch,
        ).toString()
        val toolsOn = allowTools && config.supportsWebSearch && webSearch
        logd(
            "流式请求 model=${config.model} url=${normalizeUrl(config.baseUrl)} " +
                "tools=${if (toolsOn) "web_search" else "none"} " +
                "json=${if (jsonModeEnabled(allowTools, jsonOutput, webSearch)) "on" else "off"} " +
                "messages=${messages.size} bytes=${body.length}",
        )
        logd( "请求体: ${body.take(3000)}")
        val sb = StringBuilder()
        var finishReason: String? = null
        var attempt = 0
        while (true) {
            sb.setLength(0)
            val request = Request.Builder()
                .url(normalizeUrl(config.baseUrl))
                .header("Authorization", "Bearer ${config.apiKey}")
                .header("Accept", "text/event-stream")
                .post(body.toRequestBody("application/json".toMediaType()))
                .build()
            val call = client.newCall(request)
            var retried = false
            var skipped = 0
            var okChunks = 0
            try {
                call.execute().use { response ->
                    if (!response.isSuccessful) {
                        val errBody = response.body?.string().orEmpty()
                        loge( "流式 HTTP ${response.code} ${response.message}: ${errBody.take(1200)}")
                        val ex = classifyHttpError(response.code, errBody)
                        if (ex is AiException.Network || ex is AiException.RateLimit || ex is AiException.Server) {
                            if (attempt < maxRetries) { attempt++; retried = true; return@use }
                        }
                        throw ex
                    }
                    val source = response.body?.source() ?: throw AiException.Parse("响应体为空")
                    while (true) {
                        val line = source.readUtf8Line() ?: break
                        if (call.isCanceled()) throw AiException.Cancelled
                        // 只处理 data 行；: 开头的是心跳注释，event/id/retry 与我们无关
                        if (!line.startsWith("data:")) continue
                        val payload = line.removePrefix("data:").trim()
                        if (payload == "[DONE]") break
                        if (payload.isEmpty()) continue

                        // 单个分片解析失败**不能整条流中断**。
                        // 中转站会往流里塞非标准的玩意儿：纯文本报错、keep-alive 空对象、
                        // 被截断的半截 JSON、非 OpenAI 的 delta 结构。以前这里直接 throw，
                        // 表现就是「手机上一聊就 SSE 解析失败」，而正文其实已经正常收了一半。
                        // 现在的策略：跳过这一片、记下来，流继续；只有在「一片都没成功」且
                        // 有解析失败时，才把失败报给用户（那才是真的协议不对）。
                        val parsed = parseChunk(payload)
                        if (parsed == null) {
                            skipped++
                            if (skipped <= 3) {
                                Log.w(TAG, "SSE 分片解析失败（已跳过 #$skipped）: ${payload.take(200)}")
                            }
                            continue
                        }
                        okChunks++
                        val choice = parsed.choices.firstOrNull()
                        choice?.delta?.reasoningContent?.takeIf { it.isNotEmpty() }?.let {
                            emit(StreamEvent.ReasoningDelta(it))
                        }
                        val deltaText = choice?.delta?.content.orEmpty()
                        if (deltaText.isNotEmpty()) {
                            sb.append(deltaText)
                            emit(StreamEvent.Delta(deltaText))
                        }
                        if (choice?.finishReason != null) finishReason = choice.finishReason
                    }
                    // 一片都没解析成功、又有跳过：这才是真的协议不兼容
                    if (okChunks == 0 && skipped > 0) {
                        throw AiException.Parse("流式响应无法解析（$skipped 个分片全部失败），请检查服务地址与模型名")
                    }
                    if (skipped > 0) {
                        Log.i(TAG, "本次流式共跳过 $skipped 个无法解析的分片，成功 $okChunks 个")
                    }
                }
                // 可重试的 HTTP 错误在此处回到外层循环重新发起请求，而不是直接结束流。
                if (retried) { delay(backoff(attempt)); continue }
                logd( "流式完成 finish=$finishReason chars=${sb.length}")
                emit(StreamEvent.Completed(sb.toString(), finishReason))
                return@flow
            } catch (e: IOException) {
                if (call.isCanceled()) throw AiException.Cancelled
                // 已经向前端吐过增量就不要再重试：第二次生成会接在第一次后面，
                // 用户看到的会是两段话缝在一起的「乱码」。
                if (attempt < maxRetries && sb.isEmpty() && currentCoroutineContext().isActive) {
                    attempt++
                    delay(backoff(attempt))
                    continue
                }
                throw AiException.Network("网络错误：${e.message}", e)
            }
        }
    }.flowOn(Dispatchers.IO) // 阻塞式 OkHttp 调用必须离开主线程，避免 NetworkOnMainThreadException

    /** 非流式聊天，用于测试连接、记忆提取、画像分析等场景。 */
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
                config, messages, stream = false, allowTools = allowTools,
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
                    val content = parsed.choices.firstOrNull()?.message?.content.orEmpty()
                    logd( "非流式完成 chars=${content.length} body=${content.take(1000)}")
                    content
                }
            } catch (e: IOException) {
                if (call.isCanceled()) throw AiException.Cancelled
                throw AiException.Network("网络错误：${e.message}", e)
            }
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

    private fun backoff(attempt: Int) = (500L shl attempt).coerceAtMost(4000L)

    /**
     * 宽容地解析一个 SSE 分片。
     *
     * 常见的非标准形态（都必须能吃下，不能因为一个分片就让整条流失败）：
     * 1. `data: {"error":{...}}` —— 流中途报错；
     * 2. `data: {}` / `data: {"choices":[]}` —— keep-alive 心跳；
     * 3. 中转站直接吐纯文本（`data: 系统繁忙`）；
     * 4. 被网络截断的半截 JSON；
     * 5. `delta` 结构不标准，但 content 字段本身可信。
     *
     * 返回 null 表示「这一片没东西可用」，调用方跳过继续读。
     */
    private fun parseChunk(payload: String): ChatCompletionResponse? {
        val trimmed = payload.trim()
        // 纯文本 / 截断的 JSON 直接放弃（截断的 JSON 也以 { 开头但解析会失败）
        if (!trimmed.startsWith("{")) return null

        val obj = runCatching { json.parseToJsonElement(trimmed) }.getOrNull() as? JsonObject
            ?: return null

        // 流中途的服务端错误：记日志，这一片当空的
        obj["error"]?.let {
            Log.w(TAG, "流式响应里夹带了 error 字段: ${it.toString().take(300)}")
            return null
        }

        // 正常路径：严格模型能解就直接用
        runCatching { json.decodeFromString(ChatCompletionResponse.serializer(), trimmed) }
            .getOrNull()
            ?.let { return it }

        // 兜底：很多中转站的 delta 结构不标准，但 content 本身可信，手工抠出来。
        val choices = obj["choices"] as? JsonArray ?: return null
        val first = choices.firstOrNull() as? JsonObject ?: return null
        val delta = first["delta"] as? JsonObject
        val content = delta?.get("content")?.let { (it as? JsonPrimitive)?.contentOrNull }
        val reasoning = delta?.get("reasoning_content")?.let { (it as? JsonPrimitive)?.contentOrNull }
        val finish = first["finish_reason"]?.let { (it as? JsonPrimitive)?.contentOrNull }
        if (content == null && reasoning == null && finish == null) return null

        logd( "分片结构不标准，已按 content 字段兜底解析")
        return ChatCompletionResponse(
            choices = listOf(
                ChatCompletionChoice(
                    delta = ChoiceMessage(content = content.orEmpty(), reasoningContent = reasoning),
                    finishReason = finish,
                ),
            ),
        )
    }

    /** 单元测试里 android.util.Log 是 stub，包一层避免正常请求日志把测试打挂。 */
    private fun logd(message: String) {
        runCatching { Log.d(TAG, message) }
    }

    private fun loge(message: String) {
        runCatching { Log.e(TAG, message) }
    }

    companion object {
        /** 超过这个温度，模型很容易开始「语义乱序」式的退化输出。 */
        const val MAX_TEMPERATURE = 1.2
        private const val FREQUENCY_PENALTY = 0.3
        private const val PRESENCE_PENALTY = 0.2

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

/** 端点协议。决定 [AiClient] 把请求交给远端 HTTP 还是本机引擎。 */
object AiProtocol {
    const val OPENAI_COMPATIBLE = "OPENAI_COMPATIBLE"
    const val LOCAL_LLAMA = "LOCAL_LLAMA"
}

/** 发起一次请求所需的端点配置（由服务配置解密 Key 后组装）。 */
data class AiEndpointConfig(
    val baseUrl: String,
    val model: String,
    val temperature: Double,
    val maxOutputTokens: Int,
    val streaming: Boolean,
    val apiKey: String,
    /** 0=跟随默认（不发送字段），1=关闭思考，2=开启思考。 */
    val thinkingMode: Int = 0,
    /** 这个端点是否吃得下图片（服务配置里的「支持视觉」）。群聊发图前据此决定塞图还是降级成文字。 */
    val supportsVision: Boolean = false,
    /** 是否声明服务端联网搜索工具（DeepSeek 原生的 deepseek_web_search / read_url）。 */
    val supportsWebSearch: Boolean = false,
    /** 是否把文件交给服务商解析；false = 本地抽文本（默认）。 */
    val supportsFileParsing: Boolean = false,
    /** 见 [AiProtocol]。本机端点不需要 Key，也不发 HTTP。 */
    val protocol: String = AiProtocol.OPENAI_COMPATIBLE,
    /** 本机模型的上下文窗口（tokens），远端端点忽略。 */
    val contextSize: Int = 4096,
) {
    val isLocal: Boolean get() = protocol == AiProtocol.LOCAL_LLAMA
}
