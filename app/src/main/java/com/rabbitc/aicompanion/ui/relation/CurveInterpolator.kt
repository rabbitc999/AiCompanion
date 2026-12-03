package com.rabbitc.aicompanion.ui.relation

import com.rabbitc.aicompanion.core.relation.AffinityPoint

/**
 * 好感度曲线的**平滑插值**（纯计算，可单测）。
 *
 * 用 Catmull-Rom 样条把散点连成连续曲线：
 * - 它**经过每一个数据点**（不像 B 样条会偏离实际值）——曲线必须读得出「那一刻是多少分」；
 * - 相邻段在节点处一阶连续（切线一致），看起来是顺滑的一笔，而不是折线的尖角；
 * - 不需要额外依赖，几十行就能写对。
 *
 * 几个刻意的约束：
 * 1. **不越界**：Catmull-Rom 在急转处会冲过头（overshoot），把「-95 分」画到 -105 去。
 *    这里逐点夹回 [-100, 100]，保证曲线永远在语义范围内。
 * 2. **不做过度平滑**：每个原始点都保留，只在两点之间补采样。平滑是为了好看，
 *    不能把「一次吵架的急跌」拉成缓坡。
 * 3. 点太少时直接返回原点（1~2 个点连不成曲线）。
 */
object CurveInterpolator {

    /** 每两个原始点之间补几个采样点。8 个在 1080p 宽度上已经看不出折角。 */
    const val SAMPLES_PER_SEGMENT = 8

    /**
     * 返回 (x, y) 采样序列，x 已经归一化到 0..1。
     *
     * [values] 是按时间顺序的值（-100..100）。
     */
    fun interpolate(values: List<Int>, samplesPerSegment: Int = SAMPLES_PER_SEGMENT): List<FloatArray> {
        val n = values.size
        if (n == 0) return emptyList()
        if (n == 1) return listOf(floatArrayOf(0f, values[0].toFloat()))

        val pts = values.map { it.toFloat().coerceIn(-100f, 100f) }
        val out = mutableListOf<FloatArray>()

        for (i in 0 until n - 1) {
            // Catmull-Rom 需要前后各一个控制点；端点用自身复制（等价于自然边界）
            val p0 = pts[(i - 1).coerceAtLeast(0)]
            val p1 = pts[i]
            val p2 = pts[i + 1]
            val p3 = pts[(i + 2).coerceAtMost(n - 1)]

            for (s in 0 until samplesPerSegment) {
                val t = s.toFloat() / samplesPerSegment
                val y = catmullRom(p0, p1, p2, p3, t)
                val x = (i + t) / (n - 1).toFloat()
                out += floatArrayOf(x, y.coerceIn(-100f, 100f))
            }
        }
        // 补上最后一个点，保证曲线收在真实值上
        out += floatArrayOf(1f, pts.last())
        return out
    }

    /**
     * Catmull-Rom 基数样条，张力 0.5（标准值）。
     *
     * p(t) = 0.5 * [ 2p1 + (-p0 + p2)t + (2p0 - 5p1 + 4p2 - p3)t² + (-p0 + 3p1 - 3p2 + p3)t³ ]
     */
    private fun catmullRom(p0: Float, p1: Float, p2: Float, p3: Float, t: Float): Float {
        val t2 = t * t
        val t3 = t2 * t
        return 0.5f * (
            2f * p1 +
                (-p0 + p2) * t +
                (2f * p0 - 5f * p1 + 4f * p2 - p3) * t2 +
                (-p0 + 3f * p1 - 3f * p2 + p3) * t3
            )
    }

    /** 从 [AffinityPoint] 列表取值的便捷入口。 */
    fun interpolatePoints(points: List<AffinityPoint>, samplesPerSegment: Int = SAMPLES_PER_SEGMENT) =
        interpolate(points.map { it.value }, samplesPerSegment)
}
