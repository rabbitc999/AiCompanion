package com.rabbitc.aicompanion.core.mood

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** 依恋风格是角色的一根轴，不是全局参数：同样三小时没回，焦虑型抗议，回避型装没事。 */
enum class AttachmentStyle { ANXIOUS, AVOIDANT, SECURE }

/** 情绪动力学的角色参数。时间尺度差两个数量级，所以 τ 不能做成全局常量。 */
enum class MoodTemperament { COLD, NEUTRAL, SENSITIVE }

data class MoodProfile(
    val homeV: Double,
    val homeA: Double,
    /** 0..1，多容易被点着。 */
    val variability: Double,
    /** 回弹时间常数（分钟）。 */
    val tauMinutes: Double,
    /** 过此值发生井间跃迁。 */
    val tensionThreshold: Double,
    /** 角色常量：掌控感。高频采它会给曲线加噪声，所以只放这里。 */
    val dominance: Double,
    val temperament: MoodTemperament,
    val attachment: AttachmentStyle,
) {
    companion object {
        const val DEFAULT_HOME_V = 0.15
        const val DEFAULT_HOME_A = 0.35
        const val DEFAULT_TENSION_THRESHOLD = 0.7

        private val json = Json { ignoreUnknownKeys = true }

        @Serializable
        private data class RawPersonality(
            val styles: List<String> = emptyList(),
            val emotions: List<String> = emptyList(),
            val expressions: List<String> = emptyList(),
            val customNote: String = "",
            val sliders: Map<String, Int> = emptyMap(),
        )

        /** 从角色已有的人格 JSON 推导，不新增表、不需要用户再填一套参数。 */
        fun from(personalityJson: String): MoodProfile {
            val raw = runCatching {
                json.decodeFromString(RawPersonality.serializer(), personalityJson)
            }.getOrDefault(RawPersonality())
            val text = (raw.styles + raw.emotions + raw.expressions + raw.customNote).joinToString(" ")
            val temperament = when {
                hasAny(text, "冷淡", "冷静", "疏离", "淡漠", "克制") -> MoodTemperament.COLD
                hasAny(text, "敏感", "细腻", "情绪化", "玻璃心", "多愁") -> MoodTemperament.SENSITIVE
                else -> MoodTemperament.NEUTRAL
            }
            val attachment = when {
                hasAny(text, "焦虑", "黏人", "患得患失", "缺安全感", "占有") -> AttachmentStyle.ANXIOUS
                hasAny(text, "回避", "独立", "不喜欢被追问", "慢热") -> AttachmentStyle.AVOIDANT
                else -> AttachmentStyle.SECURE
            }
            val dominanceSlider = raw.sliders["支配倾向"] ?: raw.sliders["掌控感"]
            val obedience = raw.sliders["服从倾向"] ?: 0
            val dominance = when {
                dominanceSlider != null -> dominanceSlider / 100.0
                obedience > 0 -> (100 - obedience) / 100.0
                else -> 0.5
            }.coerceIn(0.0, 1.0)

            return when (temperament) {
                MoodTemperament.COLD -> MoodProfile(
                    homeV = 0.05, homeA = 0.30, variability = 0.3, tauMinutes = 45.0,
                    tensionThreshold = DEFAULT_TENSION_THRESHOLD,
                    dominance = dominance.coerceAtLeast(0.6),
                    temperament = temperament, attachment = attachment,
                )
                MoodTemperament.SENSITIVE -> MoodProfile(
                    homeV = 0.20, homeA = 0.40, variability = 0.8, tauMinutes = 150.0,
                    tensionThreshold = DEFAULT_TENSION_THRESHOLD - 0.1,
                    dominance = dominance.coerceAtMost(0.4),
                    temperament = temperament, attachment = attachment,
                )
                MoodTemperament.NEUTRAL -> MoodProfile(
                    homeV = DEFAULT_HOME_V, homeA = DEFAULT_HOME_A, variability = 0.5,
                    tauMinutes = 90.0, tensionThreshold = DEFAULT_TENSION_THRESHOLD,
                    dominance = dominance, temperament = temperament, attachment = attachment,
                )
            }
        }

        private fun hasAny(text: String, vararg words: String): Boolean = words.any { it in text }
    }
}
