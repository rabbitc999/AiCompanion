package com.rabbitc.aicompanion.core.backup

import java.io.BufferedOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.ConnectException
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/**
 * 「备份到电脑 / 从电脑加载」的局域网客户端。
 *
 * 电脑端是 CLI 的 `reply-cli --sync` 服务（cli/src/backup.rs）；协议刻意做成一行文本头 + 原始字节，
 * 而不是 JSON 帧——备份文件可能有几百 MB，不能整个塞进一帧。
 *
 * 手机上只发/收已经由 [BackupManager] 加密好的 `.bak`：
 * 密码不上网，电脑端也不需要理解聊天数据。
 */
object PcBackupClient {

    /** 与 Rust 服务默认端口保持一致。 */
    const val DEFAULT_PORT = 28302
    private const val CONNECT_TIMEOUT_MS = 5_000
    private const val IO_TIMEOUT_MS = 120_000
    private const val MAX_STATUS_CHARS = 8_192
    private const val MAX_FILE_BYTES = 4L * 1024 * 1024 * 1024

    data class Result(
        val ok: Boolean,
        val message: String,
        val fileName: String = "",
        /** 下载成功时指向手机上的临时文件；上传成功时为 null。 */
        val file: File? = null,
    )

    /**
     * 上传一份加密备份。
     *
     * 成功时 [Result.fileName] 是电脑端实际保存的文件名（可能因重名加了序号）。
     * 网络/IO 异常收敛成 `ok=false`，UI 只负责展示 [Result.message]。
     */
    fun upload(host: String, port: Int, file: File, timeoutMs: Int = IO_TIMEOUT_MS): Result {
        if (host.isBlank()) return Result(false, "先填电脑 IP")
        if (port !in 1..65535) return Result(false, "端口不对")
        if (!file.isFile) return Result(false, "备份文件不存在")
        if (file.length() <= 0L) return Result(false, "备份文件是空的")
        if (file.length() > MAX_FILE_BYTES) return Result(false, "备份文件超过 4 GB")

        return runCatching {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(host.trim(), port), CONNECT_TIMEOUT_MS)
                socket.soTimeout = timeoutMs

                val out = BufferedOutputStream(socket.getOutputStream(), BUFFER_SIZE)
                val name = safeUploadName(file.name)
                out.write("UPLOAD\t${file.length()}\t$name\n".toByteArray(Charsets.UTF_8))
                file.inputStream().use { input -> input.copyTo(out, BUFFER_SIZE) }
                out.flush()

                val status = readLine(socket.getInputStream())
                if (status.startsWith("OK\t")) {
                    Result(true, "已备份到电脑", status.removePrefix("OK\t").ifBlank { name })
                } else {
                    throw IOException(status.removePrefix("ERR\t").ifBlank { "电脑返回了未知结果" })
                }
            }
        }.getOrElse { Result(false, "备份到电脑失败：${friendly(it)}") }
    }

    /**
     * 下载电脑上最新的一份 `.bak`。
     *
     * 先写 `.part`，完整收到后再改名，避免把半截文件交给解密器。
     */
    fun download(
        host: String,
        port: Int,
        destination: File,
        timeoutMs: Int = IO_TIMEOUT_MS,
    ): Result {
        if (host.isBlank()) return Result(false, "先填电脑 IP")
        if (port !in 1..65535) return Result(false, "端口不对")

        return runCatching {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(host.trim(), port), CONNECT_TIMEOUT_MS)
                socket.soTimeout = timeoutMs

                val out = BufferedOutputStream(socket.getOutputStream(), BUFFER_SIZE)
                out.write("DOWNLOAD\n".toByteArray(Charsets.UTF_8))
                out.flush()

                val header = readLine(socket.getInputStream())
                if (!header.startsWith("OK\t")) {
                    throw IOException(header.removePrefix("ERR\t").ifBlank { "电脑没有可加载的备份" })
                }
                val parts = header.split('\t')
                val size = parts.getOrNull(1)?.toLongOrNull()
                    ?: throw IOException("电脑返回的文件大小不可用")
                if (size <= 0L || size > MAX_FILE_BYTES) {
                    throw IOException("备份文件大小超出范围")
                }
                val name = parts.getOrNull(2).orEmpty().ifBlank { "backup.bak" }
                val target = destination
                target.parentFile?.mkdirs()
                val part = File(target.path + ".part")
                part.delete()

                try {
                    part.outputStream().use { output ->
                        copyExactly(socket.getInputStream(), output, size)
                    }
                    if (part.length() != size) throw IOException("备份文件不完整")
                    if (target.exists()) target.delete()
                    if (!part.renameTo(target)) throw IOException("无法保存到手机缓存")
                    Result(true, "已从电脑加载", safeDownloadName(name), target)
                } catch (e: Exception) {
                    part.delete()
                    throw e
                }
            }
        }.getOrElse { Result(false, "从电脑加载失败：${friendly(it)}") }
    }

    /**
     * 按字节数精确复制。
     * @param input 输入
     * @param output 输出
     * @param size 输入参数 size
     */
    private fun copyExactly(input: InputStream, output: java.io.OutputStream, size: Long) {
        val buffer = ByteArray(BUFFER_SIZE)
        var remaining = size
        while (remaining > 0) {
            val want = minOf(buffer.size.toLong(), remaining).toInt()
            val read = input.read(buffer, 0, want)
            if (read < 0) throw IOException("电脑提前断开了连接")
            if (read == 0) continue
            output.write(buffer, 0, read)
            remaining -= read
        }
    }

    /** 按字节读到换行；不能用 BufferedReader，否则会把后面的文件内容一起读走。 */
    private fun readLine(input: InputStream): String {
        val bytes = java.io.ByteArrayOutputStream()
        while (bytes.size() < MAX_STATUS_CHARS) {
            val value = input.read()
            if (value < 0) throw IOException("电脑提前断开了连接")
            if (value == '\n'.code) return bytes.toString("UTF-8")
            if (value != '\r'.code) bytes.write(value)
        }
        throw IOException("电脑返回的响应过长")
    }

    /**
     * 生成安全的上传文件名。
     * @param raw 原始输入
     */
    private fun safeUploadName(raw: String): String {
        val cleaned = raw.map { ch ->
            if (ch.isLetterOrDigit() || ch == '.' || ch == '_' || ch == '-') ch else '_'
        }.joinToString("")
        val name = cleaned.ifBlank { "backup.bak" }
        return if (name.endsWith(".bak", ignoreCase = true)) name else "$name.bak"
    }

    /**
     * 生成安全的下载文件名。
     * @param raw 原始输入
     */
    private fun safeDownloadName(raw: String): String {
        val name = File(raw).name.map { ch ->
            if (ch.isLetterOrDigit() || ch == '.' || ch == '_' || ch == '-') ch else '_'
        }.joinToString("")
        return name.ifBlank { "backup.bak" }
    }

    /**
     * 生成可读的友好名称。
     * @param error 输入参数 error
     */
    private fun friendly(error: Throwable): String = when (error) {
        is SocketTimeoutException -> "连接电脑超时，检查 IP、端口和防火墙"
        is ConnectException -> "连不上电脑，确认服务已启动且在同一 Wi-Fi"
        is UnknownHostException -> "找不到这个电脑地址"
        else -> error.message?.takeIf { it.isNotBlank() } ?: error.javaClass.simpleName
    }

    private const val BUFFER_SIZE = 64 * 1024
}
