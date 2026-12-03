package com.rabbitc.aicompanion.core.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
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
    ): Flow<StreamEvent> = flow {
        val body = buildRequestBody(config, messages, stream = true).toString()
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
            try {
                call.execute().use { response ->
                    if (!response.isSuccessful) {
                        val errBody = response.body?.string().orEmpty()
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
                        if (!line.startsWith("data:")) continue
                        val payload = line.removePrefix("data:").trim()
                        if (payload == "[DONE]") break
                        val chunk = runCatching { json.decodeFromString(ChatCompletionResponse.serializer(), payload) }
                            .getOrElse { throw AiException.Parse("SSE 解析失败: ${it.message}", it) }
                        val choice = chunk.choices.firstOrNull()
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
                }
                // 可重试的 HTTP 错误在此处回到外层循环重新发起请求，而不是直接结束流。
                if (retried) { delay(backoff(attempt)); continue }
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
    suspend fun completeChat(config: AiEndpointConfig, messages: List<ChatMessage>): String =
        withContext(Dispatchers.IO) { // 阻塞式 OkHttp 调用必须离开主线程
            val body = buildRequestBody(config, messages, stream = false).toString()
            val request = Request.Builder()
                .url(normalizeUrl(config.baseUrl))
                .header("Authorization", "Bearer ${config.apiKey}")
                .post(body.toRequestBody("application/json".toMediaType()))
                .build()
            val call = client.newCall(request)
            try {
                call.execute().use { response ->
                    val errBody = response.body?.string().orEmpty()
                    if (!response.isSuccessful) throw classifyHttpError(response.code, errBody)
                    val parsed = json.decodeFromString(ChatCompletionResponse.serializer(), errBody)
                    parsed.choices.firstOrNull()?.message?.content.orEmpty()
                }
            } catch (e: IOException) {
                if (call.isCanceled()) throw AiException.Cancelled
                throw AiException.Network("网络错误：${e.message}", e)
            }
        }

    private fun backoff(attempt: Int) = (500L shl attempt).coerceAtMost(4000L)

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
)
