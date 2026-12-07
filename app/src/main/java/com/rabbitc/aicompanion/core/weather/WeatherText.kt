package com.rabbitc.aicompanion.core.weather

import kotlin.math.roundToInt

/**
 * 天气码 / 风向 / 风速的中文换算。
 *
 * 全部在客户端算好再给模型：WMO 天气码、角度、m/s 这些数字如果直接丢给模型，
 * 它很容易换算错或编一个说法，反而放大幻觉。
 */
object WeatherText {

    /** WMO 4677 天气码 → 中文。未知码不猜，统一写「未知天气」。 */
    fun describe(code: Int): String = when (code) {
        0 -> "晴"
        1 -> "大部晴朗"
        2 -> "多云"
        3 -> "阴"
        45, 48 -> "雾"
        51, 53, 55 -> "毛毛雨"
        56, 57 -> "冻毛毛雨"
        61 -> "小雨"
        63 -> "中雨"
        65 -> "大雨"
        66, 67 -> "冻雨"
        71 -> "小雪"
        73 -> "中雪"
        75 -> "大雪"
        77 -> "米雪"
        80 -> "小阵雨"
        81 -> "阵雨"
        82 -> "强阵雨"
        85 -> "小阵雪"
        86 -> "大阵雪"
        95 -> "雷阵雨"
        96, 99 -> "雷暴伴冰雹"
        else -> "未知天气"
    }

    /** 角度 → 「北风 / 东北风 …」。风的角度是「风从哪来」，和中文习惯一致。 */
    fun direction(degrees: Int?): String? {
        if (degrees == null) return null
        val names = listOf("北", "东北", "东", "东南", "南", "西南", "西", "西北")
        val normalized = ((degrees % 360) + 360) % 360
        val index = ((normalized + 22) / 45) % 8
        return names[index] + "风"
    }

    /** m/s → 蒲福风级 0..12。 */
    fun beaufort(metersPerSecond: Double?): Int? {
        if (metersPerSecond == null || metersPerSecond.isNaN()) return null
        val limits = doubleArrayOf(0.3, 1.6, 3.4, 5.5, 8.0, 10.8, 13.9, 17.2, 20.8, 24.5, 28.5, 32.7)
        var level = 0
        for (limit in limits) {
            if (metersPerSecond >= limit) level++ else break
        }
        return level
    }

    /** 「北风 3 级」；只有风速时写「风速 3 级」；都没有就返回 null，让调用方整段省略。 */
    fun wind(directionDegrees: Int?, metersPerSecond: Double?): String? {
        val dir = direction(directionDegrees)
        val level = beaufort(metersPerSecond)
        return when {
            dir != null && level != null -> "$dir $level 级"
            dir != null -> dir
            level != null -> "风速 $level 级"
            else -> null
        }
    }

    fun temperature(value: Double): String = "${value.roundToInt()}°C"

    fun range(min: Double, max: Double): String = "${min.roundToInt()}~${max.roundToInt()}°C"
}
