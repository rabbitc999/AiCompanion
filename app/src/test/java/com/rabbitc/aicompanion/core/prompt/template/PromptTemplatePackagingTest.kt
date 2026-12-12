package com.rabbitc.aicompanion.core.prompt.template

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 确认随 APK 打包的提示词模板在 classpath 上可读。
 * 新增模板（尤其重试时动态读取的那些）必须在这里挂个测试，
 * 否则拼错名字要到线上重试那一刻才会崩。
 */
class PromptTemplatePackagingTest {

    @Test
    fun `占位回显重试模板可读且含禁令`() {
        val text = PromptTemplates.snippet("placeholder_retry")
        assertTrue(text.contains("text"))
        assertTrue(text.contains("file"))
        assertTrue(text.contains("重新生成"))
    }
}
