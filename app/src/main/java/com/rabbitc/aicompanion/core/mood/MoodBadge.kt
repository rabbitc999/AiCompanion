package com.rabbitc.aicompanion.core.mood

/**
 * 心情档位：给 UI 卡片和提示词共用的三档口径（好 / 平静 / 差）。
 *
 * 之前只有曲线纵轴标「好 / 平 / 闷」，聊天设置里没有一眼可见的当前档位；
 * 这里把档位做成纯函数，UI 和提示词读同一份，避免两边算出不同的说法。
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
    val grade: MoodGrade,
    /** 更细的档位描述，来自 [MoodLabels]；没有状态时固定「平静」。 */
    val detail: String,
) {
    /** 档位短句：「此刻心情：平静」直接能用的那个词。 */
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
