package com.rabbitc.aicompanion.core.mood

import com.rabbitc.aicompanion.core.data.db.MoodEventEntity
import com.rabbitc.aicompanion.core.data.db.MoodEventKind
import com.rabbitc.aicompanion.core.intent.IntentAppraisal
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sqrt

/** 读取时算出来的当前情绪。数字只在代码里，不注入 prompt、不显示在 UI。 */
data class MoodState(
    val at: Long,
    val v: Double,
    val a: Double,
    val tension: Double,
    val why: String,
    val cause: String,
) {
    /** 强度是派生量，不落库。 */
    val intensity: Double get() = sqrt(v * v + a * a)

    val label: String get() = MoodLabels.label(v, a, tension)

    /** 给用户看的档位描述：不给小数，不让人开始优化数字。 */
    fun describe(): String {
        val base = if (tension >= 0.7 && v < 0) "有点闷，暂时不想提这件事" else label
        return if (why.isBlank()) base else "$base，因为$why"
    }
}

/** v 分五档、a 分三档，即 15 个可命名格子。离散标签一律派生，不存。 */
object MoodLabels {
    /**
     * 生成标签。
     * @param v 输入参数 v
     * @param a 输入参数 a
     * @param tension 输入参数 tension
     */
    fun label(v: Double, a: Double, tension: Double): String {
        if (tension >= 0.7 && v < 0) return "闷住了"
        val vLevel = when {
            v <= -0.6 -> 0
            v <= -0.2 -> 1
            v < 0.2 -> 2
            v < 0.6 -> 3
            else -> 4
        }
        val aLevel = if (a < 0.34) 0 else if (a < 0.67) 1 else 2
        return LABELS[vLevel][aLevel]
    }

    private val LABELS = listOf(
        listOf("低落", "委屈", "恼火"),
        listOf("闷", "不太舒服", "烦躁"),
        listOf("安静", "平静", "有点在意"),
        listOf("安心", "轻松", "雀跃"),
        listOf("满足", "高兴", "兴奋"),
    )
}

/**
 * 情绪动力学：衰减读取时惰性算，不写回库、不跑后台任务。
 *
 * 井内是指数衰减回角色基线；井间跃迁靠 tension 过阈值，不靠 v 自己跳。
 * tension 随时间缓慢回落，不依赖额外的冷处理状态机。
 */
object MoodDynamics {

    const val MIN_RECORDED_DELTA = 0.15
    const val MAX_STEP = 0.5
    const val REPEAT_WINDOW_MS = 6L * 60 * 60 * 1000

    /**
     * `why` 的过期时间 = τ × 此系数。中性 τ=90 分钟 → 3 小时后清空。
     *
     * 之前 `why` 跟着最新事件永久留着：「几小时前被偏心戳到了」会一直出现在
     * prompt 的「状态：安心，因为……」里，模型照着这条旧评价演，情绪就僵住了。
     * 过期后 [MoodState.describe] 只剩档位短句，不再带过期理由。
     */
    const val WHY_EXPIRE_TAU_MULTIPLIER = 2.0

    /**
     * tension 回落的 τ 倍数。张力是「还没消的气」，比 v/a 退得慢，
     * 所以要慢得多：中性 τ=90 → 张力 τ=270 分钟，几小时后自然降下来。
     */
    const val TENSION_TAU_MULTIPLIER = 3.0

    // ---- 状态读取 ----

    /**
     * 在指定时刻。
     * @param events 输入参数 events
     * @param profile 输入参数 profile
     * @param now 当前时间戳
     */
    fun at(events: List<MoodEventEntity>, profile: MoodProfile, now: Long): MoodState {
        val ordered = events.sortedBy { it.at }
        val latest = ordered.lastOrNull() ?: return MoodState(
            at = now, v = profile.homeV, a = profile.homeA,
            tension = 0.0, why = "", cause = "",
        )
        val minutes = ((now - latest.at).coerceAtLeast(0)) / 60000.0
        val factor = exp(-minutes / profile.tauMinutes)
        val v = profile.homeV + (latest.v - profile.homeV) * factor
        val a = profile.homeA + (latest.a - profile.homeA) * factor
        val tension = latest.tension.coerceIn(0.0, 1.0) *
            exp(-minutes / (profile.tauMinutes * TENSION_TAU_MULTIPLIER))
        val why = if (minutes > profile.tauMinutes * WHY_EXPIRE_TAU_MULTIPLIER) "" else stripEvidencePrefix(latest.why)
        return MoodState(
            at = now,
            v = v.coerceIn(-1.0, 1.0),
            a = a.coerceIn(0.0, 1.0),
            tension = tension.coerceIn(0.0, 1.0),
            why = why,
            cause = latest.cause,
        )
    }

    /** 剥离旧库事件里可能残留的内部证据前缀，绝不进 prompt。 */
    private fun stripEvidencePrefix(why: String): String {
        if (!why.startsWith("[INTENT:")) return why
        val closed = why.indexOf(']')
        return if (closed >= 0) why.substring(closed + 1).trim() else why
    }

    // ---- 事件写入 ----

    /**
     * 把模型声明的情绪变成一条事件；变化太小就不记。
     * 同一评价在 6 小时内重复出现，第二次起减半，避免反复同类评价把情绪推满。
     */
    fun applyDirective(
        current: MoodState,
        directive: MoodDirective,
        profile: MoodProfile,
        now: Long,
        history: List<MoodEventEntity>,
    ): MoodEventEntity? {
        val rawDelta = directive.v - current.v
        if (abs(rawDelta) < MIN_RECORDED_DELTA) return null

        val repeated = history.any {
            it.kind == MoodEventKind.APPRAISAL &&
                now - it.at in 0..REPEAT_WINDOW_MS &&
                similarWhy(it.why, directive.why)
        }
        val delta = rawDelta.coerceIn(-MAX_STEP, MAX_STEP) * if (repeated) 0.5 else 1.0
        val v = (current.v + delta).coerceIn(-1.0, 1.0)
        var tension = maxOf(current.tension, directive.tension ?: 0.0)
        if (delta < 0) {
            val weight = if (directive.cause == "对方") 1.2 else 0.6
            tension += abs(delta) * 0.9 * profile.variability * weight
        }
        return MoodEventEntity(
            companionId = 0, // 调用方填真实 id；这里保持纯计算
            at = now,
            v = v,
            a = directive.a,
            tension = tension.coerceIn(0.0, 1.0),
            why = directive.why,
            cause = directive.cause,
        )
    }

    /**
     * 客户端对**用户这句话**的评价事件，不依赖模型自愿填 mood 协议。
     *
     * 明确伤害记负向评价，强修复或主动靠近记一条缓和事件；模糊输入返回 null
     * （[IntentAppraisal] 已是保守判定）。[current] 是这一轮开始前的状态。
     */
    fun appraiseInput(
        current: MoodState,
        userInput: String,
        profile: MoodProfile,
        now: Long,
        /** 确定性扰动种子；缺省时由输入与时间派生，保证同一调用可复现。 */
        seed: String = "",
    ): MoodEventEntity? {
        val verdict = IntentAppraisal.evaluate(userInput)
        return when (verdict.intent) {
            IntentAppraisal.Intent.HURTFUL -> MoodEventEntity(
                companionId = 0,
                at = now,
                v = (current.v - 0.35 * profile.variability - 0.1).coerceIn(-1.0, 1.0),
                a = (current.a + 0.15).coerceIn(0.0, 1.0),
                tension = (current.tension + 0.35 * profile.variability + 0.2).coerceIn(0.0, 1.0),
                why = "对方刚才的话让我难受",
                cause = "对方",
            )
            IntentAppraisal.Intent.REPAIR, IntentAppraisal.Intent.APPROACH -> MoodEventEntity(
                companionId = 0,
                at = now,
                v = (current.v + 0.2).coerceIn(-1.0, 1.0),
                a = (current.a * 0.85).coerceIn(0.0, 1.0),
                // 渐进软化：单轮回落系数带确定性种子扰动，不靠固定次数一键清零
                tension = (current.tension * approachTensionFactor(profile, seed.ifBlank { "$userInput|$now" }))
                    .coerceIn(0.0, 1.0),
                why = "对方在主动靠近，我愿意缓下来",
                cause = "对方",
            )
            else -> null
        }
    }

    /** 单轮有效主动靠近对张力的基准回落系数。 */
    const val APPROACH_TENSION_FACTOR = 0.88

    /**
     * 带确定性种子扰动的单轮张力回落系数。
     *
     * 扰动幅度由角色 [MoodProfile.variability] 调制（敏感型波动更明显），
     * 结果夹在 0.78..0.96：既能磨平「固定第 N 次哄好」的配方，又保证张力单调下降、
     * 不会因扰动卡住。种子相同必得同一系数，与 CLI `mood::approach_tension_factor` 对齐。
     *
     * @param profile 角色情绪档案
     * @param seed 确定性种子
     * @return 本轮张力乘数
     */
    fun approachTensionFactor(profile: MoodProfile, seed: String): Double {
        val j = IntentAppraisal.jitter(seed)
        val amp = 0.02 + 0.05 * profile.variability
        return (APPROACH_TENSION_FACTOR + (j - 0.5) * 2.0 * amp).coerceIn(0.78, 0.96)
    }

    /** 重复评价判定：字符二元组 Jaccard，和记忆去重用同一套。 */
    fun similarWhy(a: String, b: String): Boolean {
        val sa = a.filterNot { it.isWhitespace() }
        val sb = b.filterNot { it.isWhitespace() }
        if (sa == sb) return true
        if (sa.length < 2 || sb.length < 2) return false
        val ga = sa.windowed(2).toSet()
        val gb = sb.windowed(2).toSet()
        val inter = ga.count { it in gb }
        val union = ga.size + gb.size - inter
        return union > 0 && inter.toDouble() / union >= 0.55
    }
}
