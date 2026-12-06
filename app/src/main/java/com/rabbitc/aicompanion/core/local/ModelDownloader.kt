package com.rabbitc.aicompanion.core.local

import android.os.StatFs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

/** 下载失败（空间不足 / 全部镜像都挂了 / 校验不过）。消息直接给 UI 显示。 */
class ModelDownloadException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * 把模型下到 `files/models/`。
 *
 * 三个必须做对的地方：
 * 1. **断点续传**：写到 `<文件名>.part`，重连时用 `Range: bytes=<已有长度>-`。
 *    注意 HuggingFace 的 resolve 地址是 302 到带签名的 CDN 链接，签名会过期，
 *    所以每次连接都从原始地址重新解析，不要把 302 之后的长 URL 存下来。
 * 2. **服务器忽略 Range**：有的 CDN 直接回 200 全量。这时必须从 0 重写，
 *    不能接着往 .part 后面追加，否则文件会变成「旧片段 + 全文」的垃圾。
 * 3. **落地前校验**：长度 → sha256 → GGUF 魔数，全过才 rename 成正式文件。
 *    任何一步不过都删掉 .part，避免下次续传继续拼一个坏文件。
 */
class ModelDownloader(
    private val modelsDir: File,
    private val client: OkHttpClient = defaultClient(),
) {

    data class Progress(val bytes: Long, val total: Long, val speedBps: Long, val stage: Stage)

    enum class Stage { DOWNLOADING, VERIFYING }

    /**
     * 下载并校验，返回最终文件。可重复调用：已完整的文件直接返回，不重新下载。
     *
     * @param onProgress 在 IO 线程回调，节流到约 200ms 一次。
     */
    suspend fun download(
        spec: LocalModelSpec,
        onProgress: (Progress) -> Unit = {},
    ): File = withContext(Dispatchers.IO) {
        modelsDir.mkdirs()
        val target = File(modelsDir, spec.fileName)
        val part = File(modelsDir, spec.fileName + PART_SUFFIX)
        if (target.length() == spec.sizeBytes) return@withContext target

        ensureSpace(spec, part.length())

        var lastError: IOException? = null
        for (url in spec.mirrors) {
            try {
                fetch(url, spec, part, onProgress)
                lastError = null
                break
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                // 换下一个镜像；.part 保留，下一个镜像能接着续
                lastError = e
            }
        }
        if (lastError != null) throw ModelDownloadException("下载失败：${lastError.message}", lastError)

        if (part.length() != spec.sizeBytes) {
            throw ModelDownloadException("下载不完整：${part.length()} / ${spec.sizeBytes} 字节")
        }

        val actual = verify(part, spec, onProgress)
        if (!actual.equals(spec.sha256, ignoreCase = true)) {
            part.delete()
            throw ModelDownloadException("校验失败：文件被截断或来源不一致，已删除，请重试")
        }
        if (!looksLikeGguf(part)) {
            part.delete()
            throw ModelDownloadException("不是有效的 GGUF 文件，已删除")
        }

        if (!part.renameTo(target)) {
            part.copyTo(target, overwrite = true)
            part.delete()
        }
        target
    }

    // ---------------------------------------------------------------- 传输

    private suspend fun fetch(
        url: String,
        spec: LocalModelSpec,
        part: File,
        onProgress: (Progress) -> Unit,
    ) {
        val existing = if (part.exists()) part.length() else 0L
        val request = Request.Builder().url(url).header("Range", "bytes=$existing-").build()
        // 读流的循环在普通 lambda 里，拿不到 suspend 的 coroutineContext，先存一份用于检查取消
        val context = coroutineContext

        client.newCall(request).execute().use { response ->
            if (response.code == 416) {
                // 请求的起点超过文件末尾：要么已经下完，要么 .part 比服务端还大（坏文件）
                if (part.length() == spec.sizeBytes) return
                part.delete()
                throw IOException("续传位置无效，已重置")
            }
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            val body = response.body ?: throw IOException("响应为空")

            val resuming = response.code == 206
            var written = if (resuming) existing else 0L
            var markBytes = written
            var markAt = System.currentTimeMillis()
            val source = body.source()

            // resuming=false 时以 truncate 模式打开：服务器没理 Range，必须从 0 重写
            FileOutputStream(part, resuming).use { out ->
                val buffer = ByteArray(BUFFER_SIZE)
                while (true) {
                    context.ensureActive()
                    val read = source.read(buffer)
                    if (read == -1) break
                    out.write(buffer, 0, read)
                    written += read

                    val now = System.currentTimeMillis()
                    if (now - markAt >= PROGRESS_INTERVAL_MS) {
                        val speed = (written - markBytes) * 1000L / (now - markAt).coerceAtLeast(1)
                        onProgress(Progress(written, spec.sizeBytes, speed, Stage.DOWNLOADING))
                        markBytes = written
                        markAt = now
                    }
                }
                out.flush()
            }
            onProgress(Progress(written, spec.sizeBytes, 0, Stage.DOWNLOADING))
        }
    }

    // ---------------------------------------------------------------- 校验

    private fun verify(part: File, spec: LocalModelSpec, onProgress: (Progress) -> Unit): String {
        val digest = MessageDigest.getInstance("SHA-256")
        var read = 0L
        var markAt = System.currentTimeMillis()
        part.inputStream().use { input ->
            val buffer = ByteArray(BUFFER_SIZE)
            while (true) {
                val n = input.read(buffer)
                if (n == -1) break
                digest.update(buffer, 0, n)
                read += n
                val now = System.currentTimeMillis()
                if (now - markAt >= PROGRESS_INTERVAL_MS) {
                    onProgress(Progress(read, spec.sizeBytes, 0, Stage.VERIFYING))
                    markAt = now
                }
            }
        }
        onProgress(Progress(read, spec.sizeBytes, 0, Stage.VERIFYING))
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun looksLikeGguf(file: File): Boolean = runCatching {
        val head = ByteArray(4)
        file.inputStream().use { it.read(head) }
        String(head, Charsets.US_ASCII) == "GGUF"
    }.getOrDefault(false)

    private fun ensureSpace(spec: LocalModelSpec, alreadyBytes: Long) {
        val needed = (spec.sizeBytes - alreadyBytes).coerceAtLeast(0L) + SPACE_BUFFER
        val free = runCatching { StatFs(modelsDir.absolutePath).availableBytes }.getOrDefault(Long.MAX_VALUE)
        if (free < needed) {
            throw ModelDownloadException(
                "空间不足：还需要 ${humanSize(needed)}，当前可用 ${humanSize(free)}",
            )
        }
    }

    companion object {
        /** 未完成文件的扩展名。UI 靠它区分「已就位」和「下了一半」。 */
        const val PART_SUFFIX = ".part"

        private const val BUFFER_SIZE = 64 * 1024
        private const val PROGRESS_INTERVAL_MS = 200L

        /** 预留一点缓冲，避免刚好写满把系统卡死。 */
        private const val SPACE_BUFFER = 64L * 1024 * 1024

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            // ModelScope / HF 都会 302 到 CDN，必须跟随
            .followRedirects(true)
            .followSslRedirects(true)
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }
}
