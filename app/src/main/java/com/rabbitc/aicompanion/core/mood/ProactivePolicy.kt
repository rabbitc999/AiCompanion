package com.rabbitc.aicompanion.core.mood

/** AI 主动性的默认值：永远温柔是默认，冷处理必须用户自己打开。 */
object ProactivePolicy {
    const val KEY_MOOD_ENABLED = "mood_enabled"
    const val KEY_SPLIT_ENABLED = "proactive_split_enabled"
    const val KEY_SILENCE_ENABLED = "proactive_silence_enabled"
    const val KEY_COMFORT_ENABLED = "proactive_comfort_enabled"

    const val DEFAULT_MOOD = true
    const val DEFAULT_SPLIT = true
    const val DEFAULT_SILENCE = false
    const val DEFAULT_COMFORT = true
}
