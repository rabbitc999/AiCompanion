package com.rabbitc.aicompanion.core.ai

/**
 * 联网搜索的显式触发词。
 *
 * 「支持联网搜索」只是允许能力；真正要不要把 `deepseek_web_search` 放进请求，
 * 由用户这一句里有没有**明确的联网意图**决定。这样做有两个原因：
 *
 * 1. DeepSeek 的服务端联网工具与 `response_format: json_object` 互斥，开启联网就必须
 *    关掉 JSON Output；而插件工具调用协议依赖 JSON。误触发一次，本地插件就全废了。
 * 2. 「查一下 / 帮我查」在中文里太宽泛——「查一下去松岗地铁站怎么走」是本地导航，
 *    根本不需要联网。因此只认「联网 / 上网 / 网上 / 网页 / 搜索」这类明确网络词，
 *    「查」字一律不触发，交给插件工具或普通聊天。
 */
object WebSearchTrigger {

    /** 明确要求联网/检索网页的说法。不含「查」，避免本地查询误触发。 */
    private val PHRASES = listOf(
        "联网", "上网搜", "网上搜", "网页搜索", "搜网页", "搜索网页", "互联网搜索",
        "帮我搜索", "帮忙搜索", "搜索一下", "搜一下", "搜搜看", "帮我搜", "帮忙搜",
    )

    /**
     * matches。
     * @param text 文本
     */
    fun matches(text: String): Boolean {
        val normalized = text.replace(Regex("\\s+"), "").lowercase()
        if (normalized.isBlank()) return false
        return PHRASES.any(normalized::contains)
    }
}
