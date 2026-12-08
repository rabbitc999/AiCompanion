package com.rabbitc.aicompanion.core.files

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * 文件抽取的单元测试。
 *
 * 全部跑在 JVM 上：`java.util.zip` + `javax.xml.parsers` 在两边行为一致，
 * 所以不需要真机也能验证「一份 docx 到底抽出什么字」。
 */
class FileTextExtractorTest {

    // ---------------------------------------------------------------- 文本

    @Test
    fun `utf8 文本按原样读出`() {
        val doc = FileTextExtractor.extract("日记.txt", "今天下雨了\n我不太开心".toByteArray())
        assertEquals(FileDoc.Kind.TEXT, doc.kind)
        assertEquals("今天下雨了\n我不太开心", doc.text)
        assertFalse(doc.truncated)
    }

    @Test
    fun `gbk 文件不会变成乱码`() {
        // 「早」的 GBK 编码（0xD4E7），按 UTF-8 严格解会失败，必须退回 GBK
        val gbk = byteArrayOf(0xD4.toByte(), 0xE7.toByte())
        assertEquals("早", FileTextExtractor.extract("老文件.txt", gbk).text)
    }

    @Test
    fun `带 BOM 的 utf8 不会多出怪字符`() {
        val bytes = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + "你好".toByteArray()
        assertEquals("你好", FileTextExtractor.extract("a.txt", bytes).text)
    }

    @Test
    fun `超过上限会截断并标记`() {
        val big = "字".repeat(FileTextExtractor.TEXT_LIMIT + 500)
        val doc = FileTextExtractor.extract("长文.txt", big.toByteArray())
        assertTrue(doc.truncated)
        assertTrue(doc.text.endsWith("（后文省略）"))
        assertTrue(doc.text.length <= FileTextExtractor.TEXT_LIMIT + 20)
        assertTrue(doc.header().contains("已截断"))
    }

    @Test
    fun `指定大上限不截断_供预览读全文`() {
        val big = "字".repeat(FileTextExtractor.TEXT_LIMIT + 500)
        val doc = FileTextExtractor.extract("长文.txt", big.toByteArray(), textLimit = Int.MAX_VALUE)
        assertTrue(!doc.truncated)
        assertEquals(big.length, doc.text.length)
    }

    @Test
    fun `控制字符和多余空行被清掉`() {
        val raw = "第一行\u0001\n\n\n\n第二行\r\n"
        assertEquals("第一行\n\n第二行", FileTextExtractor.clean(raw))
    }

    // ---------------------------------------------------------------- docx

    @Test
    fun `docx 抽出段落文字并按段换行`() {
        val xml = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:body>
                <w:p><w:r><w:t>第一段</w:t></w:r></w:p>
                <w:p><w:r><w:t xml:space="preserve">第二段</w:t></w:r><w:r><w:t>结尾</w:t></w:r></w:p>
              </w:body>
            </w:document>
        """.trimIndent()
        val docx = zip("word/document.xml" to xml)
        val doc = FileTextExtractor.extract("信.docx", docx)
        assertEquals(FileDoc.Kind.DOCX, doc.kind)
        assertEquals("第一段\n第二段结尾", doc.text)
    }

    @Test
    fun `docx 里没有正文时给出可读的说明`() {
        val doc = FileTextExtractor.extract("空.docx", zip("word/document.xml" to "<document/>"))
        assertTrue(doc.text.contains("没有可读的文字"))
    }

    // ---------------------------------------------------------------- xlsx

    @Test
    fun `xlsx 读第一张表并用 tab 分列`() {
        val shared = """
            <?xml version="1.0"?>
            <sst xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
              <si><t>姓名</t></si><si><t>年龄</t></si>
            </sst>
        """.trimIndent()
        val sheet = """
            <?xml version="1.0"?>
            <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
              <sheetData>
                <row r="1"><c r="A1" t="s"><v>0</v></c><c r="B1" t="s"><v>1</v></c></row>
                <row r="2"><c r="A2"><v>42</v></c><c r="C2" t="inlineStr"><is><t>内联</t></is></c></row>
              </sheetData>
            </worksheet>
        """.trimIndent()
        val xlsx = zip(
            "xl/sharedStrings.xml" to shared,
            "xl/worksheets/sheet1.xml" to sheet,
        )
        val doc = FileTextExtractor.extract("表.xlsx", xlsx)
        assertEquals(FileDoc.Kind.XLSX, doc.kind)
        assertEquals("姓名\t年龄\n42\t\t内联", doc.text)
    }

    // ---------------------------------------------------------------- 判定

    @Test
    fun `后缀判定与支持范围`() {
        assertEquals(FileDoc.Kind.PDF, FileTextExtractor.kindOf("报告.PDF"))
        assertEquals(FileDoc.Kind.DOCX, FileTextExtractor.kindOf("a.docx"))
        assertEquals(FileDoc.Kind.TEXT, FileTextExtractor.kindOf("main.kt"))
        assertTrue(FileTextExtractor.isSupported("main.kt"))
        assertTrue(FileTextExtractor.isSupported("报告.pdf"))
        assertFalse(FileTextExtractor.isSupported("照片.jpg"))
        assertFalse(FileTextExtractor.isSupported("安装包.apk"))
    }

    @Test
    fun `pdf 不抽文本而是给一句说明`() {
        val doc = FileTextExtractor.extract("报告.pdf", ByteArray(0))
        assertEquals(FileDoc.Kind.PDF, doc.kind)
        assertTrue(doc.text.contains("PDF"))
        assertEquals("[文件: 报告.pdf]", doc.placeholder())
    }

    // ---------------------------------------------------------------- 工具

    private fun zip(vararg entries: Pair<String, String>): ByteArray {
        val bos = ByteArrayOutputStream()
        ZipOutputStream(bos).use { z ->
            entries.forEach { (name, content) ->
                z.putNextEntry(ZipEntry(name))
                z.write(content.toByteArray(Charsets.UTF_8))
                z.closeEntry()
            }
        }
        return bos.toByteArray()
    }
}
