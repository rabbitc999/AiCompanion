package com.rabbitc.aicompanion.core.summary

/**
 * 单聊滚动摘要的辅助设置。
 *
 * 摘要是 20 轮窗口之外内容的浓缩，能显著改善长聊的连续性：系统固定全局启用、不可关闭，
 * 自动更新与 prompt 注入都不再读开关。老版本遗留的 `chat_summary_enabled` 键不再读取，
 * 留着也不影响行为。
 */
object ChatSummarySettings {

    /**
     * 摘要压缩时是否开思考模式。默认关闭：摘要是把旧事压短，不需要思维链，
     * 开着只会更慢更贵。用户想要更细腻的归纳时可以自己打开。
     */
    const val KEY_THINKING = "chat_summary_thinking"
    const val DEFAULT_THINKING = false

    /** 把开关翻译成服务端的 thinkingMode：1 = 显式关闭，2 = 开启。 */
    fun thinkingMode(enabled: Boolean): Int = if (enabled) 2 else 1
}
