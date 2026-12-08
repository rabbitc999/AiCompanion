package com.rabbitc.aicompanion.core.summary

/**
 * 单聊滚动摘要的开关。
 *
 * 摘要是 20 轮窗口之外内容的浓缩，能显著改善长聊的连续性，但每次更新会多一次模型调用，
 * 所以给用户一个开关；默认开启。关闭后既不更新也不注入，已生成的摘要保留在本机，
 * 重新打开时继续使用。
 */
object ChatSummarySettings {

    const val KEY_ENABLED = "chat_summary_enabled"
    const val DEFAULT_ENABLED = true

    /**
     * 摘要压缩时是否开思考模式。默认关闭：摘要是把旧事压短，不需要思维链，
     * 开着只会更慢更贵。用户想要更细腻的归纳时可以自己打开。
     */
    const val KEY_THINKING = "chat_summary_thinking"
    const val DEFAULT_THINKING = false

    /** 把开关翻译成服务端的 thinkingMode：1 = 显式关闭，2 = 开启。 */
    fun thinkingMode(enabled: Boolean): Int = if (enabled) 2 else 1
}
