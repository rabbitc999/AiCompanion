package com.rabbitc.aicompanion.core.group

/**
 * 群聊的花钱预估与预算上限（纯计算，可单测）。
 *
 * 为什么需要这个：
 * 群聊每发一条消息会开一轮编排，一轮最多调用 `成员数 × callsPerMember` 次模型。
 * 3 人 × 3 = 9 次调用，这是**一轮**的上限，但用户完全没概念——
 * 以为「发一句话」跟私聊一样只花一次调用。实际是 9 倍的量。
 *
 * 所以在**开跑之前**就把「这一轮大概会调几次、大概多少钱」讲清楚，
 * 再给一个跨轮次的「本群累计上限」，避免用户连发几句把额度跑掉。
 */
object GroupBudget {

    /**
     * 一次群聊调用的粗估 token 数。
     *
     * 来自真实账单：平均每次请求 46,123(命中) + 2,211(未命中) + 270(输出) ≈ 4.9 万。
     * 这里取 5 万做估算基数——**只是给用户一个量级感，不追求精确**。
     */
    const val EST_TOKENS_PER_CALL = 50_000

    /**
     * 估算一轮的开销（按调用次数）。
     *
     * @param memberCount 在场成员数（不含人类）
     * @param callsPerMember 每个成员的调用预算倍数（GroupLimits.callsPerMember）
     * @param maxRounds 本群轮数上限——真正的上限是两者取小
     */
    fun estimateCalls(
        memberCount: Int,
        callsPerMember: Int = GroupLimits().callsPerMember,
        maxRounds: Int = 12,
    ): CallEstimate {
        val members = memberCount.coerceAtLeast(1)
        val budgetByMembers = (members * callsPerMember).coerceAtLeast(2)
        // 轮数闸与预算闸同时生效：实际最多只会跑较小那个
        val effective = minOf(budgetByMembers, maxRounds)
        return CallEstimate(
            memberCount = members,
            budgetLimit = budgetByMembers,
            maxRounds = maxRounds,
            effectiveCalls = effective,
            estimatedTokens = effective.toLong() * EST_TOKENS_PER_CALL,
        )
    }

    /**
     * 按「每次调用的平均花费」换算成人民币。
     *
     * 默认 0.0042 元/次，来自优化后的真实数据（缓存前缀修完之后）。
     * 只是个量级参考，实际会随对话长度变化。
     */
    fun estimateCost(
        calls: Int,
        costPerCall: Double = DEFAULT_COST_PER_CALL,
    ): Double = calls * costPerCall

    /** 优化后的真实均值：¥0.0042 / 次。 */
    const val DEFAULT_COST_PER_CALL = 0.0042

    data class CallEstimate(
        val memberCount: Int,
        val budgetLimit: Int,
        val maxRounds: Int,
        val effectiveCalls: Int,
        val estimatedTokens: Long,
    ) {
        val estimatedCost: Double get() = estimateCost(effectiveCalls)
    }

    /**
     * 跨轮次的累计用量。
     *
     * 一轮的预算闸管不住「用户连发十句」，那会是十轮。所以额外记一个
     * **本群累计调用数**，超过上限就不再自动开跑，交给用户确认。
     */
    data class Usage(
        val callsUsed: Int = 0,
        val callLimit: Int = DEFAULT_CALL_LIMIT,
    ) {
        val remaining: Int get() = (callLimit - callsUsed).coerceAtLeast(0)
        val exhausted: Boolean get() = callsUsed >= callLimit

        /** 用了多少比例（0..1），给进度条用。 */
        val ratio: Float
            get() = if (callLimit <= 0) 1f else (callsUsed.toFloat() / callLimit).coerceIn(0f, 1f)

        fun spend(n: Int): Usage = copy(callsUsed = callsUsed + n.coerceAtLeast(0))

        fun reset(): Usage = copy(callsUsed = 0)
    }

    /**
     * 每个群聊的累计调用上限（默认 300 次 ≈ ¥1.26）。
     *
     * 为什么是 300：
     * - 一轮典型 9 次，300 次够聊 30 多轮，正常使用不会撞到；
     * - 撞到时提示一次，用户点「继续」即可重置，不会真的锁死。
     */
    const val DEFAULT_CALL_LIMIT = 300
}
