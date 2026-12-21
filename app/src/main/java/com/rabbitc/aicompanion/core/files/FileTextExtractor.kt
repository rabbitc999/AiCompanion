package com.rabbitc.aicompanion.core.files

import java.io.ByteArrayInputStream
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/**
 * 一份「能进 prompt 的文件」：抽出来的纯文本 + 够用的元信息。
 *
 * 为什么抽成纯文本而不是保留原格式：目标是「读到内容」，不是「解析文档结构」。
 * OOXML 本质是 zip 里的 XML，PDF 没有文本层就只能渲染成图——所以这里只负责能抽的那部分，
 * PDF 交给 [PdfRasterizer]（Android 专有）。
 */
data class FileDoc(
    val name: String,
    val text: String,
    val kind: Kind,
    /** PDF 才有意义；其他格式是 0。 */
    val pages: Int = 0,
    /** 超过 [FileTextExtractor.TEXT_LIMIT] 被截断过。 */
    val truncated: Boolean = false,
    /** 服务商 Files API 的 file_id；非空表示「模型文件解析」，正文不再走本地抽取。 */
    val remoteFileId: String = "",
) {
    enum class Kind { TEXT, DOCX, XLSX, PDF }

    /** 历史里留的占位。只标记「当时有文件」，不带名字，免得模型照着方括号格式回一段假文件。 */
    fun placeholder(): String = "[文件]"

    /** 注入当前轮的块头。给「多少字 / 多少页」，让模型知道自己看到的是全貌还是残篇。 */
    fun header(): String {
        val size = when {
            kind == Kind.PDF && pages > 0 -> "$pages 页"
            text.length >= 1000 -> "约 ${text.length / 1000} 千字"
            else -> "${text.length} 字"
        }
        return "【文件: $name（$size${if (truncated) "，已截断" else ""}）】"
    }
}

/**
 * 文件 → 纯文本。
 *
 * **零依赖**是硬约束：POI 那 3–5MB 是为了读写样式和格式，而这里只要内容。
 * 所以 docx / xlsx 都是「解 zip + SAX 扫 XML」，PDF 走另一条路（渲染成图）。
 *
 * 所有方法都是纯 JVM 实现（`java.util.zip` + `javax.xml.parsers`），可以在 JVM 单测里直接跑，
 * 不需要真机。
 */
object FileTextExtractor {

    /**
     * 单个文件最多注入多少字。
     *
     * 复用长文本人设的 6000 字口径：中文大约 1 字 ≈ 1 token，6000 已经能吃掉小模型半个上下文，
     * 再长就不是「读到了」，而是「把这一轮挤爆」。超了就截断并在块头标出来。
     */
    const val TEXT_LIMIT = 6000

    /** 能直接当文本读的后缀（含代码文件——用户经常想给角色看自己写的 bug）。 */
    private val TEXT_EXTS = setOf(
        "txt", "md", "markdown", "csv", "tsv", "json", "log", "xml", "yaml", "yml", "ini",
        "kt", "java", "py", "js", "ts", "c", "h", "cpp", "cs", "go", "rs", "swift", "sh",
        "html", "htm", "css", "sql", "gradle", "properties", "toml",
    )

    /**
     * 判定类型。
     * @param name 名称
     */
    fun kindOf(name: String): FileDoc.Kind = when (name.substringAfterLast('.', "").lowercase()) {
        "docx" -> FileDoc.Kind.DOCX
        "xlsx" -> FileDoc.Kind.XLSX
        "pdf" -> FileDoc.Kind.PDF
        else -> FileDoc.Kind.TEXT
    }

    /** 后缀是不是我们能读的（PDF 也算，只是走渲染）。 */
    fun isSupported(name: String): Boolean {
        val ext = name.substringAfterLast('.', "").lowercase()
        return ext in TEXT_EXTS || ext == "docx" || ext == "xlsx" || ext == "pdf"
    }

    /**
     * 抽取。**失败不抛**：返回一段说明性文本，让模型知道「这份文件我读不了」，
     * 总比整条消息发不出去好。
     */
    fun extract(name: String, bytes: ByteArray, textLimit: Int = TEXT_LIMIT): FileDoc {
        val kind = kindOf(name)
        val raw = when (kind) {
            FileDoc.Kind.DOCX -> runCatching { docxText(bytes) }.getOrElse { "" }
            FileDoc.Kind.XLSX -> runCatching { xlsxText(bytes) }.getOrElse { "" }
            // PDF 的文本层不抽（Android 没有内置抽取器，自研收益太低），由调用方渲染成图
            FileDoc.Kind.PDF -> ""
            FileDoc.Kind.TEXT -> decodeText(bytes)
        }
        val cleaned = clean(raw)
        val body = when {
            kind == FileDoc.Kind.PDF ->
                "（这是一份 PDF：Android 没有内置文本层抽取，已按页渲染成图片随消息一起发出。）"
            cleaned.isBlank() ->
                "（这份文件里没有可读的文字，可能是扫描件或空文档。）"
            else -> cleaned
        }
        val truncated = body.length > textLimit
        return FileDoc(
            name = name,
            text = if (truncated) body.take(textLimit) + "\n…（后文省略）" else body,
            kind = kind,
            truncated = truncated,
        )
    }

    // ---------------------------------------------------------------- 文本

    /**
     * 解码。UTF-8 严格解一遍，失败再退回 GBK。
     *
     * 中文用户的老文件大量是 GBK（记事本另存的 .txt、从 Word 粘出来的日志），
     * 直接按 UTF-8 硬解会得到成片乱码——而乱码一旦进 prompt，模型会开始模仿那种乱码。
     */
    internal fun decodeText(bytes: ByteArray): String {
        if (bytes.isEmpty()) return ""
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
            return String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
        }
        runCatching {
            return Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes))
                .toString()
        }
        return runCatching { String(bytes, Charset.forName("GBK")) }
            .getOrElse { String(bytes, Charsets.ISO_8859_1) }
    }

    /** 去掉控制字符、压掉多余空行。表格 XML 抽出来常常带着成片的空行。 */
    internal fun clean(raw: String): String = raw
        .replace("\r\n", "\n")
        .replace('\r', '\n')
        .replace(Regex("[\\u0000-\\u0008\\u000B\\u000C\\u000E-\\u001F]"), "")
        .replace(Regex("\n{3,}"), "\n\n")
        .lines()
        .joinToString("\n") { it.trimEnd() }
        .trim()

    // ---------------------------------------------------------------- docx

    /**
     * docx：`word/document.xml` 里所有 `<w:t>` 的文字拼起来，`</w:p>` 当换行。
     *
     * 不解析样式、不解析表格结构——那些是「渲染」的事。这里只要文字顺序对。
     */
    internal fun docxText(bytes: ByteArray): String {
        val xml = zipEntry(bytes, "word/document.xml") ?: return ""
        val sb = StringBuilder()
        scanXml(xml) { name, text, _, isEnd ->
            when {
                name == "t" && isEnd -> sb.append(text)
                name == "tab" && isEnd -> sb.append('\t')
                name == "br" && isEnd -> sb.append('\n')
                name == "p" && isEnd -> sb.append('\n')
            }
        }
        return sb.toString()
    }

    // ---------------------------------------------------------------- xlsx

    /**
     * xlsx：共享字符串表 + 第一张工作表，单元格用 tab 分隔、行用换行。
     *
     * 只读第一张表：用户发来「一个 Excel」时，九成情况他想说的是第一页的内容；
     * 全读会把上下文塞满，多表时顺序对模型也没意义。
     */
    internal fun xlsxText(bytes: ByteArray): String {
        val shared = zipEntry(bytes, "xl/sharedStrings.xml")?.let { xml ->
            val list = ArrayList<String>()
            val cur = StringBuilder()
            var inItem = false
            scanXml(xml) { name, text, _, isEnd ->
                when {
                    name == "si" && !isEnd -> { inItem = true; cur.setLength(0) }
                    name == "si" && isEnd -> { list.add(cur.toString()); inItem = false }
                    name == "t" && isEnd && inItem -> cur.append(text)
                }
            }
            list
        } ?: emptyList()

        val sheet = zipEntry(bytes, "xl/worksheets/sheet1.xml")
            ?: firstZipEntry(bytes, Regex("xl/worksheets/sheet\\d+\\.xml"))
            ?: return ""

        val sb = StringBuilder()
        // 上一格所在列（-1 = 还没写过）。用来算「中间缺了几列」
        var lastCol = -1
        var firstInRow = true
        var ref = ""
        var cellType = ""
        var value = StringBuilder()
        var inline = StringBuilder()

        scanXml(sheet) { name, text, attrs, isEnd ->
            when {
                name == "row" && !isEnd -> { lastCol = -1; firstInRow = true }
                name == "row" && isEnd -> sb.append('\n')
                name == "c" && !isEnd -> {
                    ref = attrs["r"].orEmpty()
                    cellType = attrs["t"].orEmpty()
                    value = StringBuilder()
                    inline = StringBuilder()
                }
                name == "c" && isEnd -> {
                    val col = columnIndex(ref)
                    // 分隔符和「缺列补位」是同一件事：col - lastCol 个 tab。
                    // 行首不补（不然每行都会前导一个 tab）。
                    if (!firstInRow) sb.append("\t".repeat((col - lastCol).coerceAtLeast(1)))
                    sb.append(
                        when {
                            inline.isNotEmpty() -> inline.toString()
                            cellType == "s" -> {
                                val idx = value.toString().trim().toIntOrNull() ?: -1
                                shared.getOrElse(idx) { value.toString() }
                            }
                            else -> value.toString()
                        },
                    )
                    lastCol = col
                    firstInRow = false
                }
                name == "v" && isEnd -> value.append(text)
                name == "t" && isEnd -> inline.append(text)
            }
        }
        return sb.toString()
    }

    /** `B12` → 1（0 基）。解析不出来就当第 0 列。 */
    private fun columnIndex(cellRef: String): Int {
        val letters = cellRef.takeWhile { it.isLetter() }
        if (letters.isEmpty()) return 0
        var n = 0
        letters.uppercase().forEach { n = n * 26 + (it - 'A' + 1) }
        return (n - 1).coerceAtLeast(0)
    }

    // ---------------------------------------------------------------- zip / xml

    /**
     * 读取条目。
     * @param bytes 字节数组
     * @param wanted 输入参数 wanted
     */
    private fun zipEntry(bytes: ByteArray, wanted: String): ByteArray? = runCatching {
        java.util.zip.ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                if (entry.name == wanted) return@use zip.readBytes()
                entry = zip.nextEntry
            }
            null
        }
    }.getOrNull()

    /**
     * 首个条目。
     * @param bytes 字节数组
     * @param pattern 输入参数 pattern
     */
    private fun firstZipEntry(bytes: ByteArray, pattern: Regex): ByteArray? = runCatching {
        java.util.zip.ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                if (pattern.matches(entry.name)) return@use zip.readBytes()
                entry = zip.nextEntry
            }
            null
        }
    }.getOrNull()

    /**
     * 扫一段 XML，把「本地名 + 这一段文本 + 属性 + 是否结束标签」喂给回调。
     *
     * 为什么用 SAX 而不是正则：OOXML 的 `<w:t xml:space="preserve">` 和嵌套 run 会让正则
     * 在真实文档上碎掉；SAX 只多几十行，但不会因为一个属性就全篇失败。
     * 命名空间前缀一律剥掉（`w:t` → `t`），属性只保留原样的 key（`r` / `t`）。
     */
    private fun scanXml(
        bytes: ByteArray,
        onEvent: (name: String, text: String, attrs: Map<String, String>, isEnd: Boolean) -> Unit,
    ) {
        val factory = javax.xml.parsers.SAXParserFactory.newInstance()
        factory.isNamespaceAware = true
        val parser = factory.newSAXParser()
        val handler = object : org.xml.sax.helpers.DefaultHandler() {
            private val buffer = StringBuilder()
            private var capturing = false

            /** XML 元素开始回调。 */
            override fun startElement(
                uri: String?,
                localName: String?,
                qName: String?,
                attributes: org.xml.sax.Attributes?,
            ) {
                val name = localName ?: qName ?: return
                val attrs = buildMap {
                    if (attributes != null) {
                        for (i in 0 until attributes.length) {
                            // namespaceAware 下，无前缀属性的 getLocalName 是**空串**而不是 null，
                            // 直接用它当 key 会得到 "" → 单元格引用（r="B2"）就永远读不到，
                            // 表现是整行挤成第一列。空串时必须退回 QName。
                            val key = attributes.getLocalName(i).ifEmpty { attributes.getQName(i) }
                            put(key, attributes.getValue(i))
                        }
                    }
                }
                onEvent(name, "", attrs, false)
                capturing = true
                buffer.setLength(0)
            }

            /**
             * XML 文本回调。
             * @param ch 输入参数 ch
             * @param start 启动
             * @param length 输入参数 length
             */
            override fun characters(ch: CharArray, start: Int, length: Int) {
                if (capturing) buffer.append(ch, start, length)
            }

            /**
             * XML 元素结束回调。
             * @param uri 输入参数 uri
             * @param localName 输入参数 localName
             * @param qName 输入参数 qName
             */
            override fun endElement(uri: String?, localName: String?, qName: String?) {
                val name = localName ?: qName ?: return
                onEvent(name, buffer.toString(), emptyMap(), true)
                capturing = false
                buffer.setLength(0)
            }
        }
        parser.parse(ByteArrayInputStream(bytes), handler)
    }
}
