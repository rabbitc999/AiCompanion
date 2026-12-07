package com.rabbitc.aicompanion.core.ai

import com.rabbitc.aicompanion.core.files.FileDoc
import com.rabbitc.aicompanion.core.files.FileTextExtractor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * 服务商 Files API 的上传与解析。
 *
 * 走「模型文件解析」时，原始文件交给服务商解析，客户端**不再**抽文本 / 渲染 PDF；
 * 上传成功拿到 `file_id`，之后在对话消息里用 `{"type":"file","file_id":...}` 引用。
 *
 * 目前只实现了 DeepSeek 的 `/files`（purpose 支持 text_recognition / user_data）。
 * 其他 OpenAI 兼容服务商如果没有这个接口，会在这里报错，用户关掉开关即可回退本地解析。
 */
object DocumentUploader {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /** 解析最多 120 秒，上传本身也要留时间；比聊天请求宽松。 */
    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .build()

    /**
     * 纯文本 / 表格 / 电子书用 `user_data`（服务商只转换格式，不计解析费）；
     * PDF / Word 用 `text_recognition`（服务商做 OCR / 版面解析）。
     */
    fun purposeFor(name: String): String = when (FileTextExtractor.kindOf(name)) {
        FileDoc.Kind.PDF, FileDoc.Kind.DOCX -> "text_recognition"
        FileDoc.Kind.XLSX, FileDoc.Kind.TEXT -> "user_data"
    }

    /** 上传并等待解析完成，返回 file_id。 */
    suspend fun upload(endpoint: AiEndpointConfig, file: File, name: String): String =
        withContext(Dispatchers.IO) {
            val mime = when (FileTextExtractor.kindOf(name)) {
                FileDoc.Kind.PDF -> "application/pdf"
                FileDoc.Kind.DOCX ->
                    "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
                FileDoc.Kind.XLSX ->
                    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
                FileDoc.Kind.TEXT -> "text/plain"
            }
            // purpose 必须在 file 之前：DeepSeek 的表单解析依赖这个顺序
            val body = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart("purpose", purposeFor(name))
                .addFormDataPart("file", name, file.asRequestBody(mime.toMediaTypeOrNull()))
                .build()
            val request = Request.Builder()
                .url(filesUrl(endpoint.baseUrl))
                .header("Authorization", "Bearer ${endpoint.apiKey}")
                .post(body)
                .build()

            client.newCall(request).execute().use { response ->
                val text = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    throw classifyHttpError(response.code, text)
                }
                val obj = runCatching { json.parseToJsonElement(text) as? JsonObject }
                    .getOrNull()
                    ?: throw AiException.Parse("文件解析响应不是 JSON")
                obj["id"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                    ?: throw AiException.Parse("文件解析成功但没返回 file_id")
            }
        }

    /** 由聊天 Base URL 推导 Files API 地址；`.../chat/completions` 也能处理。 */
    fun filesUrl(baseUrl: String): String {
        val trimmed = baseUrl.trim().trimEnd('/')
        if (trimmed.endsWith("/files")) return trimmed
        val base = trimmed.removeSuffix("/chat/completions")
        // DeepSeek 的 Files API 在根路径：/v1 是给 chat 用的，上传要去掉
        val root = if (base.contains("api.deepseek.com") && base.endsWith("/v1")) {
            base.removeSuffix("/v1")
        } else {
            base
        }
        return "$root/files"
    }
}
