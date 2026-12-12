package com.rabbitc.aicompanion.core.reply

/**
 * 「附件占位符回显」检测。
 *
 * 历史消息里的图片/文件只留 `[图片]` / `[文件]` 占位（正文不进历史，省 token）。
 * 模型有时会把这个占位当成可模仿的正文格式，回一句光秃秃的 `[文件]` 或
 * `[某文件.md]`（实测：用户传过 .md 之后，模型下一轮就照着吐了一个 `[文件]`）。
 * 这种回复没有任何可上屏的信息，却又不是空串——不拦就会变成一条莫名的气泡。
 *
 * 这里是纯判定：只认「整段正文基本就是一个方括号占位」的情形，正常说话里
 * 偶尔提到 `[图片]` 不会被误伤（去掉占位后还有实词）。调用方命中后强制重生成。
 */
object PlaceholderEcho {

    /** 匹配一个方括号占位，内容最长 60 字，不跨行、不嵌套。 */
    private val BRACKET = Regex("\\[[^\\]\\[\\n]{1,60}\\]")

    /** 剥掉占位后剩下的空白与常见中英文标点——剩下的才算「真实说过的话」。 */
    private val PUNCT = Regex("[\\s，。！？、；：,.!?;:~·—…\\-'\"“”‘’（）()]")

    /**
     * 这段正文是否只是附件占位符的回显。
     *
     * 判定口径：至少含一个 `[...]`，且把所有占位连同标点空白剥掉后什么都不剩。
     * 因此 `[文件]`、`[图片]`、`[积分.md]`、`[文件][图片]` 都算；
     * 「我把 [文件] 发你了」这类有实词的正常句子不算。
     */
    fun isEcho(text: String): Boolean {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return false
        val brackets = BRACKET.findAll(trimmed).toList()
        if (brackets.isEmpty()) return false
        var rest = trimmed
        brackets.forEach { rest = rest.replace(it.value, "") }
        return rest.replace(PUNCT, "").isEmpty()
    }

    /**
     * 流式预览专用：除了完整回显，还认「刚冒出 `[`、尚未闭合」的半截占位。
     *
     * 流式是一个字一个字吐的，`[文件]` 会先经过 `[文`、`[文件`；若只认完整方括号，
     * 气泡会闪一帧占位文本再被重试覆盖。以 `[` 开头、剥掉完整与半截方括号后没有实词，
     * 就先不上屏，等最终回复或重试结果出来再显示。
     */
    fun isEchoOrPending(text: String): Boolean {
        val trimmed = text.trim()
        if (trimmed.isEmpty() || !trimmed.startsWith("[")) return false
        var rest = trimmed
        BRACKET.findAll(trimmed).toList().forEach { rest = rest.replace(it.value, "") }
        val lastOpen = rest.lastIndexOf('[')
        if (lastOpen >= 0) rest = rest.substring(0, lastOpen)
        return rest.replace(PUNCT, "").isEmpty()
    }
}
