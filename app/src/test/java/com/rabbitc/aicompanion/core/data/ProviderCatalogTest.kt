package com.rabbitc.aicompanion.core.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 充值入口与官方能力地址的匹配规则。 */
class ProviderCatalogTest {

    @Test
    fun `every preset has a secure recharge page`() {
        assertEquals(ProviderPresets.all.size, ProviderCatalog.size)
        ProviderPresets.all.forEach { preset ->
            val cap = ProviderCatalog.find(preset.name, preset.baseUrl)
            assertNotNull("${preset.name} 缺少能力配置", cap)
            val url = cap!!.rechargeUrl
            assertNotNull("${preset.name} 缺少充值入口", url)
            assertTrue("${preset.name} 充值地址必须是 https", url!!.startsWith("https://"))
        }
    }

    @Test
    fun `matches by base url host even when display name changed`() {
        val cap = ProviderCatalog.find("我的 Key", "https://api.moonshot.cn/v1")
        assertNotNull(cap)
        assertEquals("https://platform.kimi.com/console/account", cap!!.rechargeUrl)
        assertEquals("https://api.moonshot.cn/v1/users/me/balance", cap.balanceUrl)
        assertEquals("https://api.moonshot.cn/v1/tools/search", cap.webSearchApi)
        assertEquals("https://api.moonshot.cn/v1/files", cap.filesApi)
        assertFalse(cap.supportsVoiceCall)
    }

    @Test
    fun `only providers with official asr and tts expose voice call`() {
        val deepseek = ProviderCatalog.find("DeepSeek", "https://api.deepseek.com")
        assertNotNull(deepseek)
        assertTrue(deepseek!!.supportsVoiceCall)
        assertEquals("https://api.deepseek.com/v1/tools/asr", deepseek.asrApi)
        assertEquals("https://api.deepseek.com/v1/tools/tts", deepseek.ttsApi)

        val openai = ProviderCatalog.find("OpenAI", "https://api.openai.com/v1")
        assertFalse(openai!!.supportsVoiceCall)
    }

    @Test
    fun `falls back to preset name for custom proxy urls`() {
        val cap = ProviderCatalog.find("DeepSeek", "https://proxy.example.com/v1")
        assertNotNull(cap)
        assertEquals("https://api.deepseek.com/user/balance", cap!!.balanceUrl)
    }

    @Test
    fun `unknown providers have no recharge button`() {
        assertNull(ProviderCatalog.find("自建服务", "https://proxy.example.com/v1"))
        assertNull(ProviderCatalog.find("本机模型", ""))
    }

    @Test
    fun `documents capabilities that have no public balance api`() {
        val gemini = ProviderCatalog.find("Gemini", "https://generativelanguage.googleapis.com/v1beta/openai")
        assertNotNull(gemini)
        assertNull(gemini!!.balanceUrl)
        assertEquals("https://generativelanguage.googleapis.com/v1beta/files", gemini.filesApi)
        assertTrue(gemini.note.contains("Cloud Billing"))
    }
}
