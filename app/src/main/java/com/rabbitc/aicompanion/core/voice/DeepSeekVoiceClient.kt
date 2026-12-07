package com.rabbitc.aicompanion.core.voice

import com.rabbitc.aicompanion.core.ai.AiException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.util.concurrent.TimeUnit

/** DeepSeek 官方 ASR / TTS：只在服务商能力表声明支持时调用。 */
object DeepSeekVoiceClient {

    private val json = Json { ignoreUnknownKeys = true }
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .build()

    /** POST /v1/tools/asr，整段 WAV 换文字。 */
    suspend fun transcribe(baseUrl: String, apiKey: String, file: File): String = withContext(Dispatchers.IO) {
        val body = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart(
                "file", file.name,
                file.asRequestBody("audio/wav".toMediaType()),
            )
            .build()
        val request = Request.Builder()
            .url(voiceUrl(baseUrl, "asr"))
            .header("Authorization", "Bearer $apiKey")
            .post(body)
            .build()
        val text = client.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw voiceError(response.code, raw)
            runCatching { json.decodeFromString(AsrResponse.serializer(), raw).text }
                .getOrElse { throw AiException.Parse("语音识别结果解析失败") }
        }
        text.trim().takeIf { it.isNotBlank() }
            ?: throw AiException.BadRequest("没识别到文字，再说一次")
    }

    /** POST /v1/tools/tts，整段 JSON 换 WAV 文件。 */
    suspend fun synthesize(
        baseUrl: String,
        apiKey: String,
        text: String,
        outFile: File,
    ): File = withContext(Dispatchers.IO) {
        val clean = text.trim().take(10_000)
        if (clean.isBlank()) throw AiException.BadRequest("没有可朗读的文字")
        val escaped = jsonString(clean)
        val payload = """{"text":$escaped,"voice_id":"stella","format":"wav"}"""
            .toRequestBody("application/json".toMediaType())
        val request = Request.Builder()
            .url(voiceUrl(baseUrl, "tts"))
            .header("Authorization", "Bearer $apiKey")
            .post(payload)
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw voiceError(response.code, response.body?.string().orEmpty())
            }
            val bytes = response.body?.bytes()
                ?: throw AiException.Parse("语音合成返回为空")
            if (bytes.size <= 44) throw AiException.Parse("语音合成音频不完整")
            outFile.parentFile?.mkdirs()
            outFile.writeBytes(bytes)
            outFile
        }
    }

    /** Base URL 可能带 /v1，也可能不带，统一收敛到 /v1/tools/xxx。 */
    internal fun voiceUrl(baseUrl: String, tool: String): String {
        val base = baseUrl.trim().trimEnd('/')
        val root = if (base.endsWith("/v1")) base else "$base/v1"
        return "$root/tools/$tool"
    }

    private fun voiceError(code: Int, body: String): AiException = when (code) {
        401 -> AiException.Auth("API Key 无效，语音功能不可用")
        402 -> AiException.Balance("余额不足，语音功能不可用")
        413 -> AiException.BadRequest("音频超过 8 MiB，说短一点")
        429 -> AiException.BadRequest("语音服务正忙，稍等一下")
        else -> AiException.BadRequest("语音服务失败（$code）：${body.take(120)}")
    }

    /** 手写转义，避免依赖 org.json 的 Android stub（本地单测里会返回 null）。 */
    private fun jsonString(value: String): String = buildString {
        append('"')
        for (ch in value) {
            when (ch) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (ch.code < 0x20) {
                    append("\\u").append("%04x".format(ch.code))
                } else {
                    append(ch)
                }
            }
        }
        append('"')
    }

    @Serializable
    private data class AsrResponse(val text: String = "")
}
