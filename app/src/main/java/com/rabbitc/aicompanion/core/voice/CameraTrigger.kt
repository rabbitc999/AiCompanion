package com.rabbitc.aicompanion.core.voice

/**
 * 拍照发送只在用户明确说「帮我看看」这类话时触发。
 *
 * 不做「看到东西就自动拍」：通话里模型可能随口说「看看这个」，那不是用户的请求。
 * 这里只认主动请求，且和联网搜索一样先归一化空白，避免「帮我 看看」漏掉。
 */
object CameraTrigger {

    private val PHRASES = listOf(
        "帮我看看", "帮我看", "帮忙看看", "帮忙看",
        "你帮我看看", "你看一下", "帮我看一下", "给我看看", "看看我这边",
        "拍一张", "拍个照", "拍张照", "拍照看看", "拍给我看",
        "看我这儿", "看我这里", "看我现在",
    )

    fun matches(text: String): Boolean {
        val normalized = text.replace(Regex("\\s+"), "").lowercase()
        if (normalized.isBlank()) return false
        return PHRASES.any(normalized::contains)
    }
}
