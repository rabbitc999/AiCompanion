package com.rabbitc.aicompanion.core.voice

import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/** DeepSeek ASR / TTS 官方地址与请求格式。 */
class DeepSeekVoiceClientTest {

    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `voice urls normalize both base forms`() {
        assertEquals(
            "https://api.deepseek.com/v1/tools/asr",
            DeepSeekVoiceClient.voiceUrl("https://api.deepseek.com", "asr"),
        )
        assertEquals(
            "https://api.deepseek.com/v1/tools/tts",
            DeepSeekVoiceClient.voiceUrl("https://api.deepseek.com/v1/", "tts"),
        )
    }

    @Test
    fun `posts wav file to asr`() = runBlocking {
        server.enqueue(
            MockResponse().setBody(
                """{"request_id":"r1","text":"上海今天天气怎么样？","duration_ms":3200}""",
            ),
        )
        val wav = File.createTempFile("asr", ".wav").apply { writeBytes(ByteArray(64) { 1 }) }

        val text = DeepSeekVoiceClient.transcribe(
            server.url("/").toString(), "sk-test", wav,
        )

        assertEquals("上海今天天气怎么样？", text)
        val request = server.takeRequest()
        assertEquals("/v1/tools/asr", request.path)
        assertTrue(request.body.readUtf8().contains("file"))
        wav.delete()
        Unit
    }

    @Test
    fun `saves wav returned by tts`() = runBlocking {
        val bytes = ByteArray(64) { it.toByte() }
        server.enqueue(MockResponse().setHeader("Content-Type", "audio/wav").setBody(Buffer().write(bytes)))
        val out = File.createTempFile("tts_out", ".wav")

        val saved = DeepSeekVoiceClient.synthesize(
            server.url("/").toString(), "sk-test", "你好，我是 DeepSeek。", out,
        )

        assertTrue(saved.readBytes().contentEquals(bytes))
        val request = server.takeRequest()
        assertEquals("/v1/tools/tts", request.path)
        val body = request.body.readUtf8()
        assertTrue(body.contains("\"text\":"))
        assertTrue(body.contains("\"voice_id\":\"stella\""))
        out.delete()
        Unit
    }
}
