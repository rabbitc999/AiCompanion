package com.rabbitc.aicompanion.core.backup

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread

/**
 * 电脑备份协议的本机回环测试。
 *
 * 不起 Android、不连真机，用 [ServerSocket] 模拟 Rust 服务端，锁住两件事：
 * 1. 上传头发的是 `UPLOAD\t<size>\t<name>`，文件字节原样到达；
 * 2. 下载按 `OK\t<size>\t<name>` 后完整收字节，并落到指定临时文件。
 */
class PcBackupClientTest {

    @Test
    fun `upload sends line header and exact bytes`() {
        val source = File.createTempFile("pc-backup-", ".aibackup")
        source.writeBytes(ByteArray(4096) { (it * 31).toByte() })
        val received = AtomicReference<ByteArray>()
        val header = AtomicReference<String>()
        val server = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
        val worker = thread(isDaemon = true) {
            server.accept().use { socket ->
                val input = socket.getInputStream()
                val line = readLine(input)
                header.set(line)
                val size = line.split('\t')[1].toLong()
                received.set(readExactly(input, size))
                socket.getOutputStream().apply {
                    write("OK\t${source.name}\n".toByteArray())
                    flush()
                }
            }
        }

        try {
            val result = PcBackupClient.upload("127.0.0.1", server.localPort, source)
            worker.join(5_000)
            assertTrue(result.ok)
            assertEquals(source.name, result.fileName)
            assertTrue(header.get().startsWith("UPLOAD\t${source.length()}\t"))
            assertArrayEquals(source.readBytes(), received.get())
        } finally {
            server.close()
            source.delete()
        }
    }

    @Test
    fun `download reads announced size and writes destination`() {
        val payload = ByteArray(8192) { (it * 17).toByte() }
        val server = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
        val destination = File.createTempFile("pc-load-", ".aibackup")
        destination.delete()
        val worker = thread(isDaemon = true) {
            server.accept().use { socket ->
                val input = socket.getInputStream()
                assertEquals("DOWNLOAD", readLine(input))
                socket.getOutputStream().apply {
                    write("OK\t${payload.size}\tremote.aibackup\n".toByteArray())
                    write(payload)
                    flush()
                }
            }
        }

        try {
            val result = PcBackupClient.download("127.0.0.1", server.localPort, destination)
            worker.join(5_000)
            assertTrue(result.ok)
            assertEquals("remote.aibackup", result.fileName)
            assertNotNull(result.file)
            assertArrayEquals(payload, destination.readBytes())
        } finally {
            server.close()
            destination.delete()
        }
    }

    private fun readLine(input: InputStream): String {
        val bytes = java.io.ByteArrayOutputStream()
        while (true) {
            val value = input.read()
            if (value < 0) error("server closed")
            if (value == '\n'.code) return bytes.toString("UTF-8")
            if (value != '\r'.code) bytes.write(value)
        }
    }

    private fun readExactly(input: InputStream, size: Long): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(4096)
        var remaining = size
        while (remaining > 0) {
            val read = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
            if (read < 0) error("short read")
            out.write(buffer, 0, read)
            remaining -= read
        }
        return out.toByteArray()
    }
}
