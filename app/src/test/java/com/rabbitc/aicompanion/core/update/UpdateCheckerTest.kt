package com.rabbitc.aicompanion.core.update

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.security.MessageDigest

/** 更新检查与下载：纯函数口径 + 应用内取包的失败兜底。 */
class UpdateCheckerTest {

    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun `version comparison ignores prefix and trailing parts`() {
        assertTrue(UpdateChecker.isNewer("v1.9.4", "1.9.3"))
        assertTrue(UpdateChecker.isNewer("1.9.4", "1.9.3"))
        assertTrue(UpdateChecker.isNewer("v1.10.0", "v1.9.9"))
        assertFalse(UpdateChecker.isNewer("v1.9.3", "v1.9.3"))
        assertFalse(UpdateChecker.isNewer("v1.9.3", "v1.9.4"))
        assertFalse(UpdateChecker.isNewer("abc", "1.0.0"))
        assertFalse(UpdateChecker.isNewer(null, "1.0.0"))
    }

    @Test
    fun `launch prompt depends on switch and skipped version only`() {
        // 开关关：永远不弹
        assertFalse(UpdateChecker.shouldPromptOnLaunch(false, null, "v1.9.5"))
        // 开关开、没跳过：每次启动都弹
        assertTrue(UpdateChecker.shouldPromptOnLaunch(true, null, "v1.9.5"))
        assertTrue(UpdateChecker.shouldPromptOnLaunch(true, "v1.9.4", "v1.9.5"))
        // 跳过只屏蔽同一版本，出现更高版本仍提醒
        assertFalse(UpdateChecker.shouldPromptOnLaunch(true, "v1.9.5", "v1.9.5"))
        assertTrue(UpdateChecker.shouldPromptOnLaunch(true, "v1.9.5", "v1.9.6"))
    }

    @Test
    fun `pickApk picks first apk asset and ignores others`() {
        val root = Json.parseToJsonElement(
            """
            {
              "tag_name": "v1.9.4",
              "assets": [
                {"name": "notes.md", "browser_download_url": "https://example.com/notes.md"},
                {"name": "AiCompanion-1.9.4.apk", "browser_download_url": "https://example.com/app.apk"},
                {"name": "other.APK", "browser_download_url": "https://example.com/other.apk"}
              ]
            }
            """.trimIndent(),
        ).jsonObject
        assertEquals("https://example.com/app.apk", UpdateChecker.pickApk(root))
        val noApk = Json.parseToJsonElement("""{"assets":[{"name":"notes.md"}]}""").jsonObject
        assertNull(UpdateChecker.pickApk(noApk))
    }

    /** 造一个带 APK 魔数的假包，并返回它的 SHA-256。 */
    private fun fakeApk(): Pair<ByteArray, String> {
        val payload = ByteArray(64 * 1024) { (it % 251).toByte() }
        payload[0] = 'P'.code.toByte()
        payload[1] = 'K'.code.toByte()
        payload[2] = 3
        payload[3] = 4
        val sha256 = MessageDigest.getInstance("SHA-256").digest(payload)
            .joinToString("") { "%02x".format(it) }
        return payload to sha256
    }

    @Test
    fun `pickApkAsset reads digest sha256`() {
        val sha = "a".repeat(64)
        val root = Json.parseToJsonElement(
            """
            {
              "tag_name": "v1.9.4",
              "assets": [
                {"name": "AiCompanion-1.9.4.apk",
                 "browser_download_url": "https://example.com/app.apk",
                 "digest": "sha256:$sha"}
              ]
            }
            """.trimIndent(),
        ).jsonObject
        val asset = UpdateChecker.pickApkAsset(root)
        assertEquals("https://example.com/app.apk", asset?.url)
        assertEquals(sha, asset?.sha256)
    }

    @Test
    fun `downloader saves valid apk and reports progress`() {
        val (payload, sha256) = fakeApk()
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(200).setBody(Buffer().write(payload)))
        server.start()
        try {
            val target = File(folder.newFolder("updates"), "AiCompanion-1.9.4.apk")
            val progress = mutableListOf<Int>()
            val outcome = ApkDownloader.download(
                server.url("/app.apk").toString(), target, sha256,
            ) { progress.add(it) }
            assertTrue(outcome is ApkDownloader.Outcome.Ok)
            assertEquals(payload.size.toLong(), target.length())
            assertEquals(sha256, ApkDownloader.sha256(target))
            assertEquals(100, progress.last())
            assertFalse(File(target.parentFile, target.name + ".part").exists())
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `downloader rejects mismatched sha256 and cleans part file`() {
        val (payload, _) = fakeApk()
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(200).setBody(Buffer().write(payload)))
        server.start()
        try {
            val target = File(folder.newFolder("updates"), "AiCompanion-1.9.4.apk")
            val outcome = ApkDownloader.download(
                server.url("/app.apk").toString(), target, "b".repeat(64),
            )
            assertTrue(outcome is ApkDownloader.Outcome.Failed)
            assertTrue((outcome as ApkDownloader.Outcome.Failed).reason.startsWith("SHA256 校验失败"))
            assertFalse(target.exists())
            assertFalse(File(target.parentFile, target.name + ".part").exists())
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `downloader rejects html error page and cleans part file`() {
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(200).setBody("<html>Not Found</html>"))
        server.start()
        try {
            val target = File(folder.newFolder("updates"), "AiCompanion-1.9.4.apk")
            val outcome = ApkDownloader.download(server.url("/app.apk").toString(), target)
            assertTrue(outcome is ApkDownloader.Outcome.Failed)
            assertEquals("下载文件不是有效 APK", (outcome as ApkDownloader.Outcome.Failed).reason)
            assertFalse(target.exists())
            assertFalse(File(target.parentFile, target.name + ".part").exists())
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `downloader reports http failure without leaving temp file`() {
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(404))
        server.start()
        try {
            val target = File(folder.newFolder("updates"), "AiCompanion-1.9.4.apk")
            val outcome = ApkDownloader.download(server.url("/app.apk").toString(), target)
            assertEquals("HTTP 404", (outcome as ApkDownloader.Outcome.Failed).reason)
            assertFalse(File(target.parentFile, target.name + ".part").exists())
        } finally {
            server.shutdown()
        }
    }
}
