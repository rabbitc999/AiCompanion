package com.rabbitc.aicompanion.core.local

import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.security.MessageDigest

/**
 * 下载链路的回归。
 *
 * 重点不是「能不能下完」，而是三件容易写错的事：
 * 断点续传能不能拼对、服务器忽略 Range 时会不会把文件写坏、校验失败后有没有留下垃圾。
 */
class ModelDownloaderTest {

    @get:Rule
    val temp = TemporaryFolder()

    private lateinit var server: MockWebServer
    private lateinit var modelsDir: File

    private val payload: ByteArray = buildPayload(200 * 1024)

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        modelsDir = temp.newFolder("models")
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `完整下载_落地为正式文件且不留part`() = runBlocking {
        server.enqueue(MockResponse().setBody(Buffer().write(payload)))
        val spec = specFor(payload)

        val file = ModelDownloader(modelsDir).download(spec)

        assertTrue(file.isFile)
        assertEquals(payload.size.toLong(), file.length())
        assertFalse(File(modelsDir, spec.fileName + ModelDownloader.PART_SUFFIX).exists())
        assertTrue(spec.sha256.equals(sha256(payload), ignoreCase = true))
    }

    @Test
    fun `已有部分文件_用Range续传拼成完整文件`() = runBlocking {
        val half = payload.size / 2
        File(modelsDir, specFor(payload).fileName + ModelDownloader.PART_SUFFIX)
            .writeBytes(payload.copyOfRange(0, half))

        var ranged = false
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val range = request.getHeader("Range")
                ranged = range == "bytes=$half-"
                return MockResponse().setResponseCode(206)
                    .setBody(Buffer().write(payload, half, payload.size - half))
            }
        }
        val spec = specFor(payload)

        val file = ModelDownloader(modelsDir).download(spec)

        assertTrue("续传必须带 Range 头", ranged)
        assertEquals(payload.size.toLong(), file.length())
        assertTrue(file.readBytes().contentEquals(payload))
    }

    @Test
    fun `服务器忽略Range返回全文_不能把旧片段和新全文叠在一起`() = runBlocking {
        val spec = specFor(payload)
        val part = File(modelsDir, spec.fileName + ModelDownloader.PART_SUFFIX)
        part.writeBytes(ByteArray(1024) { 0x7F })

        // 服务器无视 Range，直接回 200 全文
        server.enqueue(MockResponse().setBody(Buffer().write(payload)))

        val file = ModelDownloader(modelsDir).download(spec)

        assertEquals(payload.size.toLong(), file.length())
        assertTrue(file.readBytes().contentEquals(payload))
    }

    @Test
    fun `sha256不符_删掉半成品并报错`() = runBlocking {
        server.enqueue(MockResponse().setBody(Buffer().write(payload)))
        val spec = specFor(payload).copy(sha256 = "0".repeat(64))

        try {
            ModelDownloader(modelsDir).download(spec)
            fail("校验失败必须抛错")
        } catch (e: ModelDownloadException) {
            assertTrue(e.message!!.contains("校验失败"))
        }

        assertFalse(File(modelsDir, spec.fileName).exists())
        assertFalse(File(modelsDir, spec.fileName + ModelDownloader.PART_SUFFIX).exists())
    }

    @Test
    fun `不是GGUF的文件_拒绝落地`() = runBlocking {
        val fake = buildPayload(64 * 1024, magic = "NOPE")
        server.enqueue(MockResponse().setBody(Buffer().write(fake)))
        val spec = specFor(fake)

        try {
            ModelDownloader(modelsDir).download(spec)
            fail("非 GGUF 必须抛错")
        } catch (e: ModelDownloadException) {
            assertTrue(e.message!!.contains("GGUF"))
        }
        assertFalse(File(modelsDir, spec.fileName).exists())
    }

    // ---------------------------------------------------------------- 工具

    private fun specFor(bytes: ByteArray) = LocalModelSpec(
        id = "test",
        displayName = "test",
        fileName = "test.gguf",
        sizeBytes = bytes.size.toLong(),
        sha256 = sha256(bytes),
        mirrors = listOf(server.url("/test.gguf").toString()),
        minRamGb = 1,
        recommendedContext = 2048,
        note = "",
    )

    private fun buildPayload(size: Int, magic: String = "GGUF"): ByteArray {
        val bytes = ByteArray(size) { (it % 251).toByte() }
        magic.toByteArray(Charsets.US_ASCII).copyInto(bytes, 0)
        return bytes
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}
