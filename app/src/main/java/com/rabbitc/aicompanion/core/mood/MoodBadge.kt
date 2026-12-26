package com.rabbitc.aicompanion.core.mood

/**
 * 心情档位：三档口径（好 / 平静 / 差），给圆脸表情和提示词共用。
 *
 * 之前只有曲线纵轴标「好 / 平 / 闷」，聊天设置里没有一眼可见的当前档位；
 * 这里把档位做成纯函数，表情和提示词读同一份，避免两边算出不同的说法。
 * 聊天设置卡片的**文字**不读这三档，改用 [MoodBadge.detail] 的具体心情词。
 *
 * **没有状态（今天还没有心情事件、或情绪系统刚开启）也算「平」**——
 * 用户要求这个 UI 一定给出来，否则人和 AI 都不知道此刻的心情。
 */
enum class MoodGrade(val label: String) {
    GOOD("好"),
    CALM("平静"),
    BAD("差"),
}

data class MoodBadge(
    /** 三档口径，供表情与提示词使用。 */
    val grade: MoodGrade,
    /** 15 格具体心情词（来自 [MoodLabels]），供聊天设置卡片文字展示；没有状态时固定「平静」。 */
    val detail: String,
) {
    /** 三档短句，提示词 `mood_volatile` 的 `{{badge}}` 用它，与 CLI `badge()` 对齐。 */
    val label: String get() = grade.label

    companion object {
        /** 阈值和曲线纵轴一致：±0.2 是「平」的边界；张力顶住又偏负算「差」。 */
        const val GOOD_MIN = 0.2
        const val BAD_MAX = -0.2

        /**
         * 构造实例。
         * @param state 状态
         */
        fun of(state: MoodState?): MoodBadge {
            if (state == null) return MoodBadge(MoodGrade.CALM, "平静")
            val grade = when {
                state.tension >= 0.7 && state.v < 0 -> MoodGrade.BAD
                state.v >= GOOD_MIN -> MoodGrade.GOOD
                state.v <= BAD_MAX -> MoodGrade.BAD
                else -> MoodGrade.CALM
            }
            return MoodBadge(grade, state.label)
        }
    }
}
