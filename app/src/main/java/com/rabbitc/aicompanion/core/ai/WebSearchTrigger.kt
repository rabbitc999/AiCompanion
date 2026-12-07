package com.rabbitc.aicompanion.core.ai

/**
 * 联网搜索的显式触发词。
 *
 * 「支持联网搜索」只是允许能力；真正要不要把 `deepseek_web_search` 放进请求，
 * 由用户这一句里有没有明确的搜索请求决定。这样普通聊天不会因为模型决定搜索而突然变慢 / 变贵，
 * 也避免和 JSON Output 的 `response_format` 撞车（两者同时出现服务端会返回 400）。
 */
object WebSearchTrigger {

    private val PHRASES = listOf(
        "帮我搜索", "帮我搜", "帮我查", "帮我找", "帮我查询",
        "帮忙搜索", "帮忙搜", "帮忙查", "帮忙找",
        "搜索一下", "搜一下", "查一下", "搜下", "查下", "搜搜看",
        "联网搜", "上网搜", "网上搜", "搜索资料", "查资料",
    )

    fun matches(text: String): Boolean {
        val normalized = text.replace(Regex("\\s+"), "").lowercase()
        if (normalized.isBlank()) return false
        return PHRASES.any(normalized::contains)
    }
}
