package com.rabbitc.aicompanion.core.plugin

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit

/** 纯 JVM 单测：地址校验 + 下载落盘，不打外网。 */
class PluginUrlImporterTest {

    @Test
    fun `validate url accepts http and https`() {
        assertNull(PluginUrlImporter.validateUrl("https://example.com/plugin.zip"))
        assertNull(PluginUrlImporter.validateUrl(" http://127.0.0.1:8080/p.zip "))
    }

    @Test
    fun `validate url rejects blank non http and hostless`() {
        assertNotNull(PluginUrlImporter.validateUrl(""))
        assertNotNull(PluginUrlImporter.validateUrl("ftp://example.com/p.zip"))
        assertNotNull(PluginUrlImporter.validateUrl("file:///sdcard/p.zip"))
        assertNotNull(PluginUrlImporter.validateUrl("https:///p.zip"))
        assertNotNull(PluginUrlImporter.validateUrl("not a url"))
    }

    @Test
    fun `download writes body to cache file`() = runBlocking {
        val server = MockWebServer().apply {
            enqueue(MockResponse().setBody("zip-bytes"))
            start()
        }
        val dir = tempDir()
        try {
            val client = OkHttpClient.Builder()
                .connectTimeout(2, TimeUnit.SECONDS).readTimeout(2, TimeUnit.SECONDS).build()
            val file = PluginUrlImporter.download(dir, server.url("/p.zip").toString(), client)
            assertEquals("zip-bytes", file.readText())
            assertTrue(file.name.startsWith("plugin-url-"))
        } finally {
            server.shutdown()
            dir.deleteRecursively()
        }
    }

    @Test
    fun `download rejects http error and cleans up`() = runBlocking {
        val server = MockWebServer().apply {
            enqueue(MockResponse().setResponseCode(404).setBody("nope"))
            start()
        }
        val dir = tempDir()
        try {
            val client = OkHttpClient.Builder()
                .connectTimeout(2, TimeUnit.SECONDS).readTimeout(2, TimeUnit.SECONDS).build()
            try {
                PluginUrlImporter.download(dir, server.url("/missing.zip").toString(), client)
                fail("404 应抛错")
            } catch (e: java.io.IOException) {
                assertTrue(e.message!!.contains("404"))
            }
            assertEquals(0, dir.listFiles()?.size ?: 0)
        } finally {
            server.shutdown()
            dir.deleteRecursively()
        }
    }

    @Test
    fun `download rejects oversized body and cleans up`() = runBlocking {
        val server = MockWebServer().apply {
            enqueue(MockResponse().setBody("x".repeat(64)))
            start()
        }
        val dir = tempDir()
        try {
            val client = OkHttpClient.Builder()
                .connectTimeout(2, TimeUnit.SECONDS).readTimeout(2, TimeUnit.SECONDS).build()
            try {
                PluginUrlImporter.download(dir, server.url("/big.zip").toString(), client, maxBytes = 16)
                fail("超限应抛错")
            } catch (e: java.io.IOException) {
                assertTrue(e.message!!.contains("字节"))
            }
            assertEquals(0, dir.listFiles()?.size ?: 0)
        } finally {
            server.shutdown()
            dir.deleteRecursively()
        }
    }

    private fun tempDir(): File = Files.createTempDirectory("plugin-url-test").toFile()
}
