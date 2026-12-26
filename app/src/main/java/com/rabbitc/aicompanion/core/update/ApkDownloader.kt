package com.rabbitc.aicompanion.core.update

import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * 应用内下载新版本 APK：只往调用方给的私有目录写文件，不申请外部存储权限。
 *
 * 为什么不用浏览器：下载完还得用户自己去文件管理器找包，侧载链路太长。
 * 这里把「取包」与「拉起安装」拆开——本对象只负责纯下载与校验，不依赖任何 Android
 * Framework 类，便于用 MockWebServer 单测；安装由 [UpdateChecker] 通过 FileProvider 完成。
 *
 * 边界：
 * - 先写 `.part` 临时文件、验过 APK 魔数（`PK\x03\x04`）再原子改名，失败即删残留，
 *   避免把 GitHub 的错误页当成安装包交给系统；
 * - GitHub release 资产带 `digest: sha256:...` 时边下载边算 SHA-256，摘要不符一律拒装，
 *   防止传输损坏或资产被替换；
 * - 下载超时比检查接口宽松（APK 约 10 MB 级），且 OkHttp 默认跟随 GitHub 的重定向；
 * - 进度回调只在百分比变化时触发，避免每读一个 8 KB 块就刷一次 UI。
 */
object ApkDownloader {

    /** ZIP / APK 文件头：`PK\x03\x04`。 */
    private val APK_MAGIC = byteArrayOf(0x50, 0x4B, 0x03, 0x04)

    private const val BUFFER_SIZE = 8 * 1024

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    /** 下载结果；失败原因已是可直接展示给用户的短句。 */
    sealed class Outcome {
        data class Ok(val file: File) : Outcome()
        data class Failed(val reason: String) : Outcome()
    }

    /**
     * 下载 [url] 到 [target]，验过 APK 魔数与 [expectedSha256] 后返回 [Outcome.Ok]。
     *
     * @param url APK 直链（GitHub release 的 `browser_download_url`）
     * @param target 私有目录下的目标文件；同名旧文件会被覆盖
     * @param expectedSha256 期望的 SHA-256 十六进制串（来自 GitHub 资产 `digest`）；空 = 不校验
     * @param onProgress 下载百分比回调（0..100），只在整数百分比变化时调用
     */
    fun download(
        url: String,
        target: File,
        expectedSha256: String? = null,
        onProgress: (Int) -> Unit = {},
    ): Outcome {
        val dir = target.parentFile ?: return Outcome.Failed("下载目录不存在")
        val part = File(dir, target.name + ".part")
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "AiCompanion-UpdateChecker")
            .build()
        return try {
            if (!dir.exists() && !dir.mkdirs()) return Outcome.Failed("无法创建下载目录")
            val digest = MessageDigest.getInstance("SHA-256")
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return Outcome.Failed("HTTP ${response.code}")
                val body = response.body ?: return Outcome.Failed("响应为空")
                val total = response.header("Content-Length")?.toLongOrNull() ?: -1L
                var bytes = 0L
                var lastPercent = -1
                body.byteStream().use { input ->
                    part.outputStream().use { output ->
                        val buffer = ByteArray(BUFFER_SIZE)
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            digest.update(buffer, 0, read)
                            bytes += read
                            if (total > 0L) {
                                val percent = (bytes * 100 / total).toInt().coerceIn(0, 100)
                                if (percent != lastPercent) {
                                    lastPercent = percent
                                    onProgress(percent)
                                }
                            }
                        }
                    }
                }
                if (bytes <= 0L) return Outcome.Failed("下载内容为空")
                if (!isApk(part)) return Outcome.Failed("下载文件不是有效 APK")
                if (!expectedSha256.isNullOrBlank() &&
                    !digest.digest().toHex().equals(expectedSha256.trim(), ignoreCase = true)
                ) {
                    return Outcome.Failed("SHA256 校验失败，安装包可能损坏或被替换")
                }
            }
            if (target.exists() && !target.delete()) return Outcome.Failed("旧安装包无法覆盖")
            if (!part.renameTo(target)) return Outcome.Failed("安装包保存失败")
            onProgress(100)
            Outcome.Ok(target)
        } catch (error: IOException) {
            Outcome.Failed(error.javaClass.simpleName)
        } catch (error: Exception) {
            Outcome.Failed(error.javaClass.simpleName)
        } finally {
            part.delete()
        }
    }

    /** 文件头必须是 ZIP 魔数，且长度大于 4 字节；避免把错误页或空文件当 APK 装。 */
    internal fun isApk(file: File): Boolean = runCatching {
        if (file.length() <= APK_MAGIC.size) return false
        file.inputStream().use { input ->
            val head = ByteArray(APK_MAGIC.size)
            input.read(head) == APK_MAGIC.size && head.contentEquals(APK_MAGIC)
        }
    }.getOrDefault(false)

    /** 计算本地文件 SHA-256 十六进制串；用于复用已下载包前的完整性复核。 */
    internal fun sha256(file: File): String = runCatching {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(BUFFER_SIZE)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        digest.digest().toHex()
    }.getOrDefault("")

    /** 字节数组转小写十六进制。 */
    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }
}
