package com.rabbitc.aicompanion.core.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProviderPresetsTest {

    @Test
    fun `all presets are usable openai compatible endpoints`() {
        assertTrue(ProviderPresets.all.size >= 10)
        assertEquals("DeepSeek", ProviderPresets.all.first().name)

        val names = ProviderPresets.all.map { it.name }
        assertEquals(names.size, names.toSet().size)

        ProviderPresets.all.forEach { preset ->
            assertTrue("${preset.name}: baseUrl", preset.baseUrl.startsWith("https://"))
            assertTrue("${preset.name}: model", preset.defaultModel.isNotBlank())
            assertTrue(
                "${preset.name}: baseUrl 不应带完整端点",
                !preset.baseUrl.endsWith("/chat/completions"),
            )
        }
    }

    @Test
    fun `presets carry no secrets`() {
        ProviderPresets.all.forEach { preset ->
            assertTrue(
                "${preset.name}: 预设里不能带 Key",
                !preset.baseUrl.contains("sk-", ignoreCase = true),
            )
        }
    }
}
