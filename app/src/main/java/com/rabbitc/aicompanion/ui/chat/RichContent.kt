package com.rabbitc.aicompanion.ui.chat

import com.rabbitc.aicompanion.core.reply.BareFileJson
import com.rabbitc.aicompanion.core.reply.BareImageJson
import com.rabbitc.aicompanion.core.voice.SpeechText

/**
 * 把一条消息拆成「普通文字」和「代码块」两部分。
 *
 * AI 画图的方式是自己写一段 SVG 或 HTML，所以聊天里会混着 ```svg / ```html 围栏。
 * 气泡只显示文字，围栏里的内容交给 [HtmlPreview] 渲染成图——直接把源码摊在气泡里
 * 既看不懂也占地方。
 */
object RichContent {

    /**
     * Block 类。
     */
    data class Block(val lang: String, val code: String)

    /**
     * Parsed 类。
     */
    data class Parsed(val text: String, val blocks: List<Block>)

    /** 能渲染成图的语言标记；`xml` 也算（很多模型写 SVG 时标 xml）。 */
    private val RENDERABLE = setOf("svg", "html", "htm", "xml")

    /**
     * 解析相关处理。
     *
     * @param raw raw
     * @return Parsed 类型结果
     */
    fun parse(raw: String): Parsed {
        // 老消息里存过裸的 {"type":"svg","content":"..."}：渲染时同样当图，别把 JSON 摊出来
        BareImageJson.parse(raw)?.let {
            return Parsed("", listOf(Block(it.type, it.content)))
        }
        // 更早的脏消息存过裸的 {"name":"xx.md","content":"..."}：解析发生在生成时，
        // 装新包不会重刷历史库，所以显示层也要兜住——把文件内容还原成正文，别摊字段名
        BareFileJson.parse(raw)?.let {
            return Parsed(normalize(it.content), emptyList())
        }
        val blocks = mutableListOf<Block>()
        val text = StringBuilder()
        var cursor = 0
        while (cursor < raw.length) {
            val start = raw.indexOf(FENCE, cursor)
            if (start < 0) {
                text.append(raw, cursor, raw.length)
                break
            }
            text.append(raw, cursor, start)

            val lineEnd = raw.indexOf('\n', start)
            if (lineEnd < 0) {
                // 只有开头没有换行，说明还在流式输出中途，原样当文字
                text.append(raw, start, raw.length)
                break
            }
            val lang = raw.substring(start + FENCE.length, lineEnd).trim().lowercase()
            val end = raw.indexOf(FENCE, lineEnd + 1)
            if (end < 0) {
                // 围栏没闭合：可能是还在生成，先当普通文字，闭合后下一帧再渲染
                text.append(raw, start, raw.length)
                break
            }
            val code = raw.substring(lineEnd + 1, end).trim()
            val looksLikeMarkup = code.startsWith("<svg", true) || code.startsWith("<!doctype", true) ||
                code.startsWith("<html", true)
            if (lang in RENDERABLE || looksLikeMarkup) {
                blocks += Block(if (lang.isBlank()) "svg" else lang, code)
            } else {
                // 其它语言（kotlin / json 之类）原样留在文字里
                text.append(raw, start, end + FENCE.length)
            }
            cursor = end + FENCE.length
        }
        return Parsed(normalize(text.toString()), blocks)
    }

    /**
     * 显示前的空行归一化：连续 3 个以上换行压成一个空行（`\n\n`）。
     *
     * AI 回复里常夹着 `<<REL:...>>`、`<<MOOD:...>>` 和 ```svg 围栏，剥离后会在原位置留下
     * 一串换行；不处理的话气泡中间会出现一大段空白。只处理行尾空格和空行，不动正常分段。
     */
    fun normalize(raw: String): String =
        raw.replace("\r\n", "\n")
            .replace(TRAILING_SPACES, "\n")
            .replace(EXTRA_BLANK_LINES, "\n\n")
            .trim()

    /** 一段内容里是否带可渲染的图。 */
    fun hasBlocks(raw: String): Boolean = parse(raw).blocks.isNotEmpty()

    /**
     * 消息列表用的一行预览。
     *
     * 列表里绝不能直接摊 `content`：画图的 ```svg 源码会显示成一屏尖括号。
     * 实现统一放在 [SpeechText.preview]（通知栏、证据弹窗共用同一套规则）。
     */
    fun preview(raw: String, maxChars: Int = 60): String = SpeechText.preview(raw, maxChars)

    private const val FENCE = "```"

    /** 行尾空格：不先清掉的话，「空行 + 空格」会绕过空行合并。 */
    private val TRAILING_SPACES = Regex("""[ \t]+\n""")

    /** 3 个以上换行（中间允许夹空格）压成一个空行。 */
    private val EXTRA_BLANK_LINES = Regex("""(?:\n[ \t]*){3,}""")
}
