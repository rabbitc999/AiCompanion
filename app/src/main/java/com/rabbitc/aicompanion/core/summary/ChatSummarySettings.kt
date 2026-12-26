package com.rabbitc.aicompanion.core.summary

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/**
 * 单聊滚动摘要的辅助设置。
 *
 * 摘要是 20 轮窗口之外内容的浓缩，能显著改善长聊的连续性：系统固定全局启用、不可关闭，
 * 自动更新与 prompt 注入都不再读开关。老版本遗留的 `chat_summary_enabled` 键不再读取，
 * 留着也不影响行为。
 *
 * 「压缩时开启思考」是**角色级专属设置**，存在各角色 `personalityJson` 的 [JSON_KEY_THINKING]
 * 字段里，不读全局 `app_settings`：不同角色可以各选各的，复制 / 导出角色时自然带走。
 */
object ChatSummarySettings {

    /** 角色档案 `personalityJson` 里的压缩思考键；老角色没有该键按 [DEFAULT_THINKING] 处理。 */
    const val JSON_KEY_THINKING = "summaryThinking"
    const val DEFAULT_THINKING = false

    /** 把开关翻译成服务端的 thinkingMode：1 = 显式关闭，2 = 开启。 */
    fun thinkingMode(enabled: Boolean): Int = if (enabled) 2 else 1

    /**
     * 从角色档案读取「压缩时开启思考」。
     *
     * 坏 JSON / 旧角色缺键都按默认关闭兜底，不阻塞启动；
     * 旧版存在 `app_settings` 里的 `chat_summary_thinking` 已不再读取。
     *
     * @param personalityJson 角色档案 JSON
     * @return 该角色的压缩思考开关
     */
    fun thinkingOf(personalityJson: String): Boolean {
        val obj = runCatching { Json.parseToJsonElement(personalityJson) as JsonObject }.getOrNull()
            ?: return DEFAULT_THINKING
        // 只认 JSON 布尔字面量：JsonElement.toString() 对字符串会带引号，因此能挡住 "true" / 1
        return when (obj[JSON_KEY_THINKING]?.toString()) {
            "true" -> true
            "false" -> false
            else -> DEFAULT_THINKING
        }
    }
}
