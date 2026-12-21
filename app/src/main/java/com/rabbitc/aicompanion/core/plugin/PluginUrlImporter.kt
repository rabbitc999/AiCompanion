package com.rabbitc.aicompanion.core.plugin

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.URI
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * 从用户填写的下载地址拉取插件 zip，交给 [PluginInstaller] 做同一套解压 / manifest 校验。
 *
 * 拆出 [validateUrl] 与 [download] 两个无 Android 依赖的纯逻辑，便于 JVM 单测；
 * [import] 只负责把「下载」和「安装」串起来，并清理临时文件。
 */
object PluginUrlImporter {

    /** 插件包体积上限：插件是 Lua 脚本 + 资源，32MB 足够，避免误下大文件塞满缓存。 */
    const val MAX_ZIP_BYTES = 32L * 1024 * 1024

    private const val CONNECT_TIMEOUT_SECONDS = 10L

    /** 与插件运行时 HTTP 超时保持一致（能力上限表里的 20 秒）。 */
    private const val READ_TIMEOUT_SECONDS = 20L

    /**
     * 构造默认 HTTP 客户端。
     * @return OkHttpClient
     */
    private fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .readTimeout(READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    /**
     * 校验下载地址；返回 null 表示可用，否则返回给用户看的中文原因。
     * 用 java.net.URI 而不是 android.net.Uri，保证这一步能在 JVM 单测里跑。
     */
    fun validateUrl(raw: String): String? {
        val value = raw.trim()
        if (value.isEmpty()) return "请填写下载地址"
        val uri = runCatching { URI(value) }.getOrElse { return "地址格式不对，请检查后重试" }
        val scheme = uri.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") return "只支持 http / https 地址"
        if (uri.host.isNullOrBlank()) return "地址缺少域名"
        return null
    }

    /**
     * 下载 zip 到 [cacheDir] 并返回临时文件；非 2xx、空响应、超限都会抛 [IOException]。
     * [client] 可注入以便用 MockWebServer 测试。
     */
    suspend fun download(
        cacheDir: File,
        url: String,
        client: OkHttpClient = defaultClient(),
        maxBytes: Long = MAX_ZIP_BYTES,
    ): File = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(url).build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("服务器返回 ${response.code}")
            val body = response.body ?: throw IOException("服务器返回空内容")
            body.contentLength().takeIf { it > maxBytes }?.let { throw sizeError(maxBytes) }
            val file = File(cacheDir, "plugin-url-${System.currentTimeMillis()}-${UUID.randomUUID().toString().take(8)}.zip")
            runCatching {
                body.byteStream().use { input ->
                    FileOutputStream(file).use { output ->
                        val buffer = ByteArray(8 * 1024)
                        var total = 0L
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            total += count
                            if (total > maxBytes) throw sizeError(maxBytes)
                            output.write(buffer, 0, count)
                        }
                    }
                }
                file
            }.onFailure { file.delete() }.getOrThrow()
        }
    }

    /**
     * 大小错误。
     * @param maxBytes 输入参数 maxBytes
     */
    private fun sizeError(maxBytes: Long): IOException {
        val mb = maxBytes / 1024 / 1024
        return IOException(if (mb > 0) "插件包超过 ${mb}MB" else "插件包超过 $maxBytes 字节")
    }

    /**
     * 下载 + 安装一步到位，返回给用户的提示文案；任何失败都收敛成字符串，不抛到 UI 线程。
     */
    suspend fun import(context: Context, url: String): String = withContext(Dispatchers.IO) {
        validateUrl(url)?.let { return@withContext "导入失败：$it" }
        runCatching {
            val zip = download(context.cacheDir, url)
            try {
                PluginInstaller.import(context, Uri.fromFile(zip))
            } finally {
                zip.delete()
            }
        }.getOrElse { "导入失败：下载出错（${it.message ?: "未知错误"}）" }
    }
}
