package com.rabbitc.aicompanion.core.soul

/**
 * 「这一轮值不值得更新画像」的纯判断逻辑。
 *
 * 抽出来是为了能单测：真的每次回复都跑一次画像分析，Token 会翻几倍，
 * 所以必须先由这里决定「重要不重要」，再决定「现在能不能跑」。
 */
object SoulUpdatePolicy {

    /** 同一角色两次自动更新之间至少隔 10 分钟。 */
    const val COOLDOWN_MS = 10 * 60 * 1000L

    /** 每天最多自动更新 20 次，防止连续长聊把额度吃光。 */
    const val MAX_PER_DAY = 20

    /** 没有任何明显信号时，连续聊满 6 轮也更新一次，避免画像长期停更。 */
    const val FALLBACK_TURNS = 6

    /**
     * 重要信号：出现新长期记忆、关系变了、情绪明显变化，或聊够 6 轮。
     *
     * 不把「用户消息很长」单独当信号——长消息不代表有值得记住的新信息。
     */
    fun isImportant(
        newMemoryCount: Int,
        relationChanged: Boolean,
        moodChanged: Boolean,
        turnsSinceUpdate: Int,
    ): Boolean =
        newMemoryCount > 0 || relationChanged || moodChanged || turnsSinceUpdate >= FALLBACK_TURNS

    /** 总开关、重要信号、冷却和每日上限都过了才允许调用模型。 */
    fun canRun(
        autoEnabled: Boolean,
        soulEnabled: Boolean,
        important: Boolean,
        now: Long,
        lastAt: Long,
        todayCount: Int,
        cooldownMs: Long = COOLDOWN_MS,
        maxPerDay: Int = MAX_PER_DAY,
    ): Boolean =
        autoEnabled &&
            soulEnabled &&
            important &&
            todayCount < maxPerDay &&
            (lastAt <= 0L || now - lastAt >= cooldownMs)
}
