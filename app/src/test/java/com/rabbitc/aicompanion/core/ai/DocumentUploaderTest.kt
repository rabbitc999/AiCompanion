package com.rabbitc.aicompanion.core.ai

import org.junit.Assert.assertEquals
import org.junit.Test

/** 文件解析上传的纯逻辑：URL 推导与 purpose 选择。 */
class DocumentUploaderTest {

    @Test
    fun `files url handles bare host and chat endpoint`() {
        assertEquals(
            "https://api.deepseek.com/files",
            DocumentUploader.filesUrl("https://api.deepseek.com"),
        )
        assertEquals(
            "https://api.deepseek.com/files",
            DocumentUploader.filesUrl("https://api.deepseek.com/"),
        )
        assertEquals(
            "https://api.deepseek.com/files",
            DocumentUploader.filesUrl("https://api.deepseek.com/chat/completions"),
        )
        assertEquals(
            "https://api.deepseek.com/files",
            DocumentUploader.filesUrl("https://api.deepseek.com/v1"),
        )
        assertEquals(
            "https://proxy.example.com/v1/files",
            DocumentUploader.filesUrl("https://proxy.example.com/v1"),
        )
    }

    @Test
    fun `purpose uses parsing for pdf and word`() {
        assertEquals("text_recognition", DocumentUploader.purposeFor("报告.pdf"))
        assertEquals("text_recognition", DocumentUploader.purposeFor("合同.docx"))
    }

    @Test
    fun `purpose uses user_data for text and tables`() {
        assertEquals("user_data", DocumentUploader.purposeFor("笔记.txt"))
        assertEquals("user_data", DocumentUploader.purposeFor("数据.xlsx"))
    }
}
