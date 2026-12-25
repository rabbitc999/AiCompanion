package com.rabbitc.aicompanion.core.mood

/**
 * AI 主动性的默认值：永远温柔是默认，冷处理必须用户自己打开。
 *
 * 哄好不再有独立开关：允许沉默开启即允许哄好（沉默闸门里统一判定），
 * 老版本遗留的 `proactive_comfort_enabled` 键不再读取，留着也不影响行为。
 */
object ProactivePolicy {
    const val KEY_MOOD_ENABLED = "mood_enabled"
    const val KEY_SILENCE_ENABLED = "proactive_silence_enabled"

    const val DEFAULT_MOOD = true
    const val DEFAULT_SILENCE = false
}
