package com.rabbitc.aicompanion.core.soul

import com.rabbitc.aicompanion.core.data.db.SoulInsightEntity

/**
 * 灵魂画像能不能进 prompt 的判定。
 *
 * 画像和长期记忆不同：画像写的是「倾向于 / 可能」，一旦置信度低或已经过期，
 * 模型会把概率性观察当成确定人设照着演，所以门槛要比记忆更严。
 */
object SoulFreshness {

    /** 进 prompt 的最低置信度；列表页仍展示全部，只是不喂给模型。 */
    const val MIN_CONFIDENCE = 0.85

    /** 时效维度：超过 24 小时不再当当前状态注入。 */
    const val RECENT_DIMENSION = "近期状态"
    const val RECENT_TTL_MS = 24L * 60 * 60 * 1000

    /** 近 24h 的过期阈值，DAO 查询也用同一口径。 */
    fun cutoff(now: Long = System.currentTimeMillis()): Long = now - RECENT_TTL_MS

    fun isStale(insight: SoulInsightEntity, now: Long = System.currentTimeMillis()): Boolean =
        insight.dimension == RECENT_DIMENSION && insight.updatedAt < cutoff(now)

    fun usableForPrompt(insight: SoulInsightEntity, now: Long = System.currentTimeMillis()): Boolean =
        insight.enabled &&
            insight.confidence >= MIN_CONFIDENCE &&
            !isStale(insight, now) &&
            insight.description.isNotBlank()
}
