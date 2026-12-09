package com.rabbitc.aicompanion.core.memory

import com.rabbitc.aicompanion.core.data.db.MemoryEntity
import com.rabbitc.aicompanion.core.data.db.SoulInsightEntity
import com.rabbitc.aicompanion.core.summary.TokenEstimator

/**
 * 发一条消息时「随消息一起塞进 prompt」的上下文 Token 预览。
 *
 * 口径和真正发消息时的 [ContextSelector.select] 完全一致——先按同一套门槛 / TTL /
 * 相关性 / 预算筛一遍，再数筛出来那些行的 Token。这样预览不会比实际多报或少报：
 * - 记忆、画像：按 `volatile_single.tmpl` 的 `- [分类/维度] 正文` 逐行数；
 * - 会话摘要：整段计入（真实注入时还有一层固定说明头，量级很小，不计入避免虚高）；
 * - 只算「记忆相关」的三块。角色资料、位置天气、关系语气不随开关变化，另在各自页面显示。
 *
 * 这是纯函数、不查库、不调模型：ViewModel 把已读到的候选传进来，输入变化时可随时重算。
 */
object PreviewTokenCounter {

    data class Breakdown(
        val memories: Int = 0,
        val insights: Int = 0,
        val summary: Int = 0,
        val memoryCount: Int = 0,
        val insightCount: Int = 0,
    ) {
        /** 本条消息额外附带的 Token 合计。 */
        val total: Int get() = memories + insights + summary
        val hasAny: Boolean get() = total > 0
    }

    /**
     * @param memories 已启用的候选记忆（未筛选，函数内部按实际口径筛）
     * @param insights 已启用且过门槛的候选画像
     * @param summary  当前会话的滚动摘要；摘要开关关掉时调用方传空串
     * @param currentText 用户正在输入的内容（影响相关性排序）
     * @param recentTexts 最近两轮原文（同上）
     */
    fun count(
        memories: List<MemoryEntity>,
        insights: List<SoulInsightEntity>,
        summary: String = "",
        currentText: String = "",
        recentTexts: List<String> = emptyList(),
        now: Long = System.currentTimeMillis(),
        maxTokens: Int = ContextSelector.MAX_CONTEXT_TOKENS,
    ): Breakdown {
        val selected = ContextSelector.select(
            memories = memories,
            insights = insights,
            currentText = currentText,
            recentTexts = recentTexts,
            now = now,
            maxTokens = maxTokens,
        )
        // 模板里每条是 "- [分类] 内容"，标签也占 Token，按真实行数
        val memoryTokens = selected.memories.sumOf {
            TokenEstimator.count("- [${it.category}] ${it.content}")
        }
        val insightTokens = selected.insights.sumOf {
            TokenEstimator.count("- [${it.dimension}] ${it.description}")
        }
        val summaryTokens = if (summary.isBlank()) 0 else TokenEstimator.count(summary)
        return Breakdown(
            memories = memoryTokens,
            insights = insightTokens,
            summary = summaryTokens,
            memoryCount = selected.memories.size,
            insightCount = selected.insights.size,
        )
    }
}
