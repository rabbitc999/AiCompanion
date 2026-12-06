package com.rabbitc.aicompanion.ui.memory

/**
 * 「记忆画像」在长期记忆页的预览文案。
 *
 * 画像描述是模型按维度分别写的，直接拼会出现「。；」；截断时还可能停在「并且 / 但是」上。
 * 这里统一去掉句尾标点和悬空连接词，再拼成一段话。
 */
object MemoryPortraitText {

    private val TRAILING_PUNCT = charArrayOf('。', '！', '？', '；', '，', '、', '…', '：', ' ')

    /** 长词在前，避免「但是」先被「但」截断。 */
    private val TRAILING_CONJUNCTIONS = listOf(
        "并且", "而且", "但是", "不过", "所以", "因为", "然后", "以及", "还有", "同时", "但", "而",
    )

    fun clean(raw: String): String {
        var text = raw.trim().trimEnd(*TRAILING_PUNCT)
        while (true) {
            val hit = TRAILING_CONJUNCTIONS.firstOrNull { text.endsWith(it) } ?: break
            text = text.dropLast(hit.length).trimEnd(*TRAILING_PUNCT)
        }
        return text
    }

    /** 取前 [limit] 条描述拼成一段；全都为空时返回空串。 */
    fun summary(descriptions: List<String>, limit: Int = 3): String {
        val parts = descriptions.take(limit).map { clean(it) }.filter { it.isNotBlank() }
        return if (parts.isEmpty()) "" else parts.joinToString("；") + "。"
    }
}
