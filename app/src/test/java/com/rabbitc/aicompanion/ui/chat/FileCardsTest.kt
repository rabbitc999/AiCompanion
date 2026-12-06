package com.rabbitc.aicompanion.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FileCardsTest {

    @Test
    fun `代码文件用代码卡片`() {
        assertEquals(FileCards.Kind.CODE, FileCards.kindOf("probe_poison.py"))
        assertEquals(FileCards.Kind.CODE, FileCards.kindOf("Main.kt"))
    }

    @Test
    fun `常见文档各用各的卡片`() {
        assertEquals(FileCards.Kind.PDF, FileCards.kindOf("报告.pdf"))
        assertEquals(FileCards.Kind.DOC, FileCards.kindOf("周报.docx"))
        assertEquals(FileCards.Kind.SHEET, FileCards.kindOf("数据.xlsx"))
        assertEquals(FileCards.Kind.TEXT, FileCards.kindOf("README.txt"))
    }

    @Test
    fun `图片继续走图片网格不算文件卡片`() {
        assertTrue(FileCards.isImage("photo.JPG"))
        assertTrue(FileCards.isImage("截图.webp"))
        assertFalse(FileCards.isImage("报告.pdf"))
        assertFalse(FileCards.isImage("probe_poison.py"))
    }

    @Test
    fun `文件大小按二进制单位显示两位小数`() {
        assertEquals("2.00 KB", FileCards.formatSize(2048L))
        assertEquals("1.00 MB", FileCards.formatSize(1024L * 1024L))
        assertEquals("512 B", FileCards.formatSize(512L))
    }
}
