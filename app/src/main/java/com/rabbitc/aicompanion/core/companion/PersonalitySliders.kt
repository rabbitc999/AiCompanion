package com.rabbitc.aicompanion.core.companion

/**
 * 人格滑块的兼容层。
 *
 * 旧版本有「支配倾向 x」和「服从倾向 y」两个滑块；现在只保留一个「服从倾向」，
 * 新值按 `max(y - x, 0)` 合并。读取旧 JSON 时在这里一次性算掉，
 * 编辑器、prompt、情绪画像都只看到合并后的单值。
 */
object PersonalitySliders {

    const val OBEDIENCE = "服从倾向"
    const val DOMINANCE = "支配倾向"
    const val LEGACY_CONTROL = "掌控感"

    /**
     * 归一化处理。
     * @param raw 原始输入
     * @param Int>) 输入参数 Int>)
     */
    fun normalize(raw: Map<String, Int>): Map<String, Int> {
        if (DOMINANCE !in raw) return raw
        val dominance = (raw[DOMINANCE] ?: 0).coerceIn(0, 100)
        val obedience = (raw[OBEDIENCE] ?: 0).coerceIn(0, 100)
        return raw.filterKeys { it != DOMINANCE } +
            (OBEDIENCE to maxOf(obedience - dominance, 0))
    }
}
