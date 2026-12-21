package com.rabbitc.aicompanion.core.mood

import com.rabbitc.aicompanion.core.data.db.MoodEventEntity
import kotlin.math.abs

/** 情绪曲线上的一个点。只存 v；a 和标签在需要时由状态派生。 */
data class MoodPoint(
    val at: Long,
    val v: Double,
    val label: String,
    val why: String = "",
)

/**
 * 最近 24 小时的情绪曲线。
 *
 * UI 默认不给精确数值，所以 [label] 是档位描述；v 只用于绘制和保极值抽稀。
 * 曲线是读取时算出来的，表里没有「每轮快照」。
 */
data class MoodCurve(
    val points: List<MoodPoint> = emptyList(),
) {
    val isEmpty: Boolean get() = points.size < 2
    val last: MoodPoint? get() = points.lastOrNull()
    val peak: MoodPoint? get() = points.maxByOrNull { it.v }
    val trough: MoodPoint? get() = points.minByOrNull { it.v }

    /**
     * 保端点 + 每段取偏离基线最大的点：直接等分取峰会抹掉一次急跌，
     * 但「每段首尾都留」会让点数翻倍，所以这里严格卡在 [maxPoints] 以内。
     */
    fun downsampled(maxPoints: Int = 60): List<MoodPoint> {
        if (points.size <= maxPoints || maxPoints < 3) return points
        val out = mutableListOf(points.first())
        val interior = points.subList(1, points.size - 1)
        val interiorCount = maxPoints - 2
        if (interior.isNotEmpty() && interiorCount > 0) {
            val step = interior.size.toFloat() / interiorCount
            for (b in 0 until interiorCount) {
                val start = (b * step).toInt().coerceIn(0, interior.lastIndex)
                val end = ((b + 1) * step).toInt().coerceIn(start + 1, interior.size)
                val bucket = interior.subList(start, end)
                if (bucket.isEmpty()) continue
                val baseline = (bucket.first().v + bucket.last().v) / 2
                out += bucket.maxBy { abs(it.v - baseline) }
            }
        }
        out += points.last()
        return out.distinctBy { it.at }.sortedBy { it.at }
    }

    companion object {
        const val WINDOW_MS = 24L * 60 * 60 * 1000

        /** 从字符串构造。 */
        fun from(
            events: List<MoodEventEntity>,
            profile: MoodProfile,
            now: Long,
            windowMs: Long = WINDOW_MS,
        ): MoodCurve {
            val inWindow = events.filter { it.at >= now - windowMs }.sortedBy { it.at }
            if (inWindow.isEmpty()) return MoodCurve()
            val points = inWindow.map { e ->
                val upTo = inWindow.filter { it.at <= e.at }
                val state = MoodDynamics.at(upTo, profile, e.at)
                MoodPoint(at = e.at, v = state.v, label = state.label, why = state.why)
            }.toMutableList()
            val current = MoodDynamics.at(events, profile, now)
            points += MoodPoint(at = now, v = current.v, label = current.label, why = current.why)
            return MoodCurve(points)
        }
    }
}
