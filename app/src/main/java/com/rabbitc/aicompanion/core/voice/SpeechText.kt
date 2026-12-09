package com.rabbitc.aicompanion.core.voice

import com.rabbitc.aicompanion.core.forward.ForwardSnapshot
import com.rabbitc.aicompanion.core.mood.MoodDirective
import com.rabbitc.aicompanion.core.reply.BareFileJson
import com.rabbitc.aicompanion.core.reply.BareImageJson

/**
 * 把一条 AI 回复压成「能读出来的文字」。
 *
 * 消息里除了正文还混着画图的源码：`ChatReply.displayText` 会把 `image` 数组还原成
 * ```svg / ```html 围栏一起存进 `content`（气泡渲染时由 `RichContent` 剥掉）。
 * TTS 如果直接读 `content`，就会把 `<path d="M3,9v6...">` 一个字符一个字符念出来，
 * 所以朗读前必须过这里。
 *
 * 这里只做「去掉不能读的东西」，不做排版：围栏代码块、裸的 `<svg>`/`<html>`、
 * 纯标签行、以及旧的 `<<REL:...>>` 标记，剩下的空白收一收。
 */
object SpeechText {

    /** ```svg ... ``` / ```html ... ``` 等围栏块（含语言标记）。 */
    private val FENCED = Regex("```[a-zA-Z0-9]*[\\s\\S]*?```")

    /** 没套围栏、直接写进正文的 SVG / HTML。 */
    private val SVG = Regex("<svg[\\s\\S]*?</svg>", RegexOption.IGNORE_CASE)
    private val HTML = Regex("<(?:!doctype[^>]*|html[\\s\\S]*?</html)>", RegexOption.IGNORE_CASE)

    /** 整行只有一个标签的残留（`<br>`、`</g>` 之类）。 */
    private val TAG_LINE = Regex("(?m)^[ \\t]*<[^>]+>[ \\t]*$")

    /** 旧版本的 `<<REL:...>>` / `<<MOOD:...>>` 标记。 */
    private val SENTINEL = Regex("<<[A-Za-z]+:[\\s\\S]*?>>")

    /** 沉默占位的协议标记；只剥标记，保留它带的说明文字（如「她现在不想说话」）。 */
    private val SILENCE = Regex("""\[\[SILENCE\]\]\|?""")

    private val SPACES = Regex("[ \\t]{2,}")
    private val BLANK_LINES = Regex("(?:\\n[ \\t]*){2,}")

    /** 围栏里写 svg / html，说明这条消息带图。 */
    private val IMAGE_FENCE = Regex("```\\s*(?:svg|html|htm|xml)\\b[\\s\\S]*?```", RegexOption.IGNORE_CASE)

    /** 没套围栏的图。 */
    private val IMAGE_TAG = Regex("<svg|<!doctype|<html", RegexOption.IGNORE_CASE)

    private val WHITESPACE = Regex("\\s+")

    /** 洗成能朗读的纯文字；没有可读内容时返回空串（调用方据此不播报）。 */
    fun clean(raw: String): String {
        if (raw.isBlank()) return ""
        ForwardSnapshot.decode(raw)?.let { return "[记录] ${it.title}" }
        // 裸图片 JSON 没有可读正文，别让 TTS 把字段名念出来
        if (BareImageJson.parse(raw) != null) return ""
        // 裸文件 JSON（历史脏消息）：朗读里面的文件内容，别把字段名念出来
        val source = BareFileJson.parse(raw)?.content ?: raw
        var s = source
        s = FENCED.replace(s, "\n")
        s = SVG.replace(s, "\n")
        s = HTML.replace(s, "\n")
        s = SENTINEL.replace(s, " ")
        s = SILENCE.replace(s, "")
        s = TAG_LINE.replace(s, "")
        s = SPACES.replace(s, " ")
        s = BLANK_LINES.replace(s, "\n")
        return s.trim()
    }

    /** 这条消息里有没有图（决定预览要不要挂 `[图片]`）。 */
    fun hasImage(raw: String): Boolean =
        BareImageJson.parse(raw) != null ||
            IMAGE_FENCE.containsMatchIn(raw) || IMAGE_TAG.containsMatchIn(raw)

    /**
     * 一行预览：消息列表、通知栏、证据弹窗都用它。
     *
     * 有图就用 `[图片]` 占位（有正文时保留正文），**绝不**把 ```svg 源码摊出来；
     * 换行与连续空白压成一个空格，最后按字数截断。
     */
    fun preview(raw: String, maxChars: Int = 60): String {
        // 沉默占位是客户端协议：列表只显示它带的说明（「她现在不想说话」），
        // 绝不能把 [[SILENCE]] 标记摊出来；没写说明时用默认文案。
        val note = MoodDirective.silenceNote(raw)
        val source = note ?: MoodDirective.stripAll(raw)
        // 转发快照是一条内联 JSON，绝不能把字段名 / 括号摊在会话列表里
        ForwardSnapshot.decode(source)?.let { return "[记录] ${it.title}" }
        val image = hasImage(source)
        val text = clean(source).replace(WHITESPACE, " ").trim()
        val body = when {
            text.isBlank() && image -> "[图片]"
            image -> "$text [图片]"
            else -> text
        }
        return if (body.length > maxChars) body.take(maxChars).trimEnd() + "…" else body
    }
}
