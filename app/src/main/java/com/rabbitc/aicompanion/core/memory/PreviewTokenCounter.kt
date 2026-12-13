package com.rabbitc.aicompanion.core.memory

import com.rabbitc.aicompanion.core.summary.TokenEstimator

/**
 * 发消息时随 prompt 一起带上的上下文 Token 预览：现在只剩聊天摘要。
 *
 * 长期记忆 / 灵魂画像已删除，不再有候选筛选，也不再传空列表占位；这里按整段摘要估算，
 * 和真正注入时的口径一致（说明头的量级很小，不计入避免虚高）。
 * 纯函数、不查库、不调模型，ViewModel 读库后可随时重算。
 */
object PreviewTokenCounter {

    data class Breakdown(val summary: Int = 0) {
        /** 本条消息额外附带的 Token 合计。 */
        val total: Int get() = summary
        val hasAny: Boolean get() = total > 0
    }

    /** 摘要开关关掉时调用方传空串。 */
    fun count(summary: String = ""): Breakdown =
        Breakdown(summary = if (summary.isBlank()) 0 else TokenEstimator.count(summary))
}
