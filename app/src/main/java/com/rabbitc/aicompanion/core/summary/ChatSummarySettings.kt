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
}
