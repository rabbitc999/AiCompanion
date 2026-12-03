package com.rabbitc.aicompanion.core.relation

/**
 * 好感度曲线：从认识到现在，数值怎么走的。
 *
 * 数据来源是 `relation_history` 表（每次 AI 调整或用户手调都记一条）。
 * 这里只做**纯计算**——采样、压缩、峰值谷值、分段——不碰 Android，方便单测。
 */
data class AffinityPoint(
    val at: Long,
    val value: Int,
    /** 这次变化的原因，展示在点旁边。 */
    val note: String = "",
    /** 变化量，用于判断是涨还是跌。 */
    val delta: Int = 0,
)

data class AffinityCurve(
    val points: List<AffinityPoint> = emptyList(),
) {
    val isEmpty: Boolean get() = points.size < 2
    val first: AffinityPoint? get() = points.firstOrNull()
    val last: AffinityPoint? get() = points.lastOrNull()

    /** 从认识到现在净变化。 */
    val netChange: Int get() = if (points.size >= 2) points.last().value - points.first().value else 0

    val peak: AffinityPoint? get() = points.maxByOrNull { it.value }
    val trough: AffinityPoint? get() = points.minByOrNull { it.value }

    /**
     * 把点压缩到最多 [maxPoints] 个，供窄屏绘制。
     *
     * 直接按时间等分取点会丢掉尖峰（一次吵架 = 一个急跌，采样可能正好跳过它），
     * 所以这里用「保端点 + 保极值」的抽稀：分段后每段保留首尾和这一段的最大最小值。
     */
    fun downsampled(maxPoints: Int = 60): List<AffinityPoint> {
        if (points.size <= maxPoints) return points
        val result = mutableListOf<AffinityPoint>()
        val bucketSize = points.size.toFloat() / maxPoints
        var i = 0
        while (i < points.size) {
            val end = ((i + bucketSize).toInt()).coerceAtMost(points.size)
            val bucket = points.subList(i, end)
            if (bucket.isEmpty()) break
            result += bucket.first()
            val maxP = bucket.maxByOrNull { it.value }
            val minP = bucket.minByOrNull { it.value }
            // 中段保留极值，避免尖峰被抹平
            if (bucket.size > 2) {
                listOfNotNull(maxP, minP).distinct().sortedBy { p -> points.indexOf(p) }.forEach {
                    if (it != bucket.first() && it != bucket.last()) result += it
                }
            }
            result += bucket.last()
            i = end
        }
        return result.distinct().sortedBy { it.at }
    }

    /**
     * 把一条曲线切成若干段（用于给不同档位染不同的底色）。
     * 返回 (起始值, 结束值) 的区间，按 [AffinityTier] 归类。
     */
    fun tiers(): List<AffinityTier> = points.map { AffinityTier.of(it.value) }.distinct()

    companion object {
        /**
         * 从历史记录还原曲线。
         *
         * **必须补一个起点**：表里只存「变化」，若第一条记录是 +3（从 30 到 33），
         * 曲线直接从 33 开始画，看起来像「天生 33」，实际起点是 30。
         *
         * [history] 是**新到旧或旧到新都行**，这里自己排序；[current] 表示当前实际值，
         * 用来兜住「手调了但没来得及记」的偏差。
         */
        fun from(history: List<AffinityPoint>, current: Int): AffinityCurve {
            if (history.isEmpty()) {
                return AffinityCurve(listOf(AffinityPoint(at = 0, value = Affinity.clamp(current))))
            }
            val sorted = history.sortedBy { it.at }

            val result = mutableListOf<AffinityPoint>()
            // 起点 = 第一条记录的值 - 它的变化量
            val startValue = Affinity.clamp(sorted.first().value - sorted.first().delta)
            result += AffinityPoint(at = sorted.first().at - 1, value = startValue, note = "认识")
            result += sorted

            // 末端对齐当前值
            if (result.last().value != current) {
                result += AffinityPoint(
                    at = result.last().at + 1,
                    value = Affinity.clamp(current),
                    note = "当前",
                    delta = current - result.last().value,
                )
            }
            return AffinityCurve(result)
        }
    }
}
