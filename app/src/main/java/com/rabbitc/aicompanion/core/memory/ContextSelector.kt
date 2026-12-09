package com.rabbitc.aicompanion.core.memory

import com.rabbitc.aicompanion.core.common.TextBigrams
import com.rabbitc.aicompanion.core.data.db.MemoryEntity
import com.rabbitc.aicompanion.core.data.db.SoulInsightEntity
import com.rabbitc.aicompanion.core.soul.SoulFreshness
import com.rabbitc.aicompanion.core.summary.TokenEstimator

/**
 * 进 prompt 前的上下文筛选：记忆 / 灵魂画像只留「现在还成立且跟这一轮有关」的部分。
 *
 * 之前是全部启用条目无条件注入——20 条记忆 + 7 个维度画像每轮都塞，旧事和无关事
 * 既占预算又干扰当下话题。这里做纯本地、确定性的筛选，不额外调模型：
 * - 「基本信息 / 关系」是常驻事实，永远保留；
 * - 其余按和当前输入/最近两轮的二元组重合度排序，近期条目加权；
 * - 「事件」类超过 [EVENT_TTL_MS] 视为已发生完，不再注入；
 * - 画像按 [SoulFreshness] 过滤低置信度与过期的「近期状态」；
 * - 记忆与画像分别设预算，总量不超 [MAX_CONTEXT_TOKENS]。
 */
object ContextSelector {

    const val EVENT_TTL_MS = 30L * 24 * 60 * 60 * 1000
    const val MAX_CONTEXT_TOKENS = 1200

    private const val CATEGORY_BASIC = "基本信息"
    private const val CATEGORY_RELATION = "关系"
    private const val CATEGORY_EVENT = "事件"

    private const val CORE_MEMORIES = 8
    private const val MAX_MEMORIES = 20
    private const val MAX_INSIGHTS = 4

    /** 每条记忆的标签开销（[分类] 几个字），估算预算时算进去。 */
    private const val MEMORY_OVERHEAD_TOKENS = 8

    data class Selection(
        val memories: List<MemoryEntity> = emptyList(),
        val insights: List<SoulInsightEntity> = emptyList(),
    )

    /** 事件类记忆过期后不再当「当前事实」注入，不需要改表结构。 */
    fun memoryFresh(memory: MemoryEntity, now: Long = System.currentTimeMillis()): Boolean {
        if (memory.category != CATEGORY_EVENT) return true
        return now - memory.createdAt <= EVENT_TTL_MS
    }

    fun select(
        memories: List<MemoryEntity>,
        insights: List<SoulInsightEntity>,
        currentText: String = "",
        recentTexts: List<String> = emptyList(),
        now: Long = System.currentTimeMillis(),
        maxTokens: Int = MAX_CONTEXT_TOKENS,
    ): Selection {
        if (maxTokens <= 0) return Selection()
        val query = TextBigrams.of((recentTexts.takeLast(2) + currentText).joinToString(" "))

        val usable = memories.filter {
            it.enabled && it.confirmed && it.supersededBy == 0L &&
                it.confidence >= MemoryExtractor.MIN_CONFIDENCE && memoryFresh(it, now)
        }
        val core = usable.filter { it.category in setOf(CATEGORY_BASIC, CATEGORY_RELATION) }
            .sortedByDescending { it.createdAt }
            .take(CORE_MEMORIES)
        val related = usable.filterNot { it.category in setOf(CATEGORY_BASIC, CATEGORY_RELATION) }
            .map { it to score(it.content, query, now - it.createdAt, it.confidence) }
            .sortedWith(compareByDescending<Pair<MemoryEntity, Double>> { it.second }
                .thenByDescending { it.first.createdAt })
            .map { it.first }
            .take((MAX_MEMORIES - core.size).coerceAtLeast(0))

        val pickedInsights = insights.filter { SoulFreshness.usableForPrompt(it, now) }
            .map { it to score(it.description, query, now - it.updatedAt, it.confidence) }
            .sortedWith(compareByDescending<Pair<SoulInsightEntity, Double>> { it.second }
                .thenByDescending { it.first.confidence })
            .map { it.first }
            .take(MAX_INSIGHTS)

        val memoryBudget = maxTokens * 3 / 4
        val insightBudget = maxTokens - memoryBudget
        return Selection(
            memories = takeWithinBudget(core + related, memoryBudget) { it.content },
            insights = takeWithinBudget(pickedInsights, insightBudget) { it.description },
        )
    }

    private fun score(text: String, query: Set<String>, ageMs: Long, confidence: Double): Double {
        val recency = when {
            ageMs <= 7L * 24 * 60 * 60 * 1000 -> 0.12
            ageMs <= EVENT_TTL_MS -> 0.05
            else -> 0.0
        }
        return TextBigrams.jaccard(TextBigrams.of(text), query) + recency + confidence * 0.05
    }

    private fun <T> takeWithinBudget(items: List<T>, budget: Int, textOf: (T) -> String): List<T> {
        val out = mutableListOf<T>()
        var used = 0
        for (item in items) {
            val cost = TokenEstimator.count(textOf(item)) + MEMORY_OVERHEAD_TOKENS
            if (used + cost > budget) continue
            out += item
            used += cost
        }
        return out
    }
}
