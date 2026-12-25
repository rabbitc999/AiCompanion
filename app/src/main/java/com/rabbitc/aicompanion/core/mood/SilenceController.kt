package com.rabbitc.aicompanion.core.mood

import com.rabbitc.aicompanion.core.data.db.MoodEventEntity
import com.rabbitc.aicompanion.core.data.db.MoodEventKind
import com.rabbitc.aicompanion.core.intent.IntentAppraisal
import kotlin.math.max

/**
 * AI 主动性的「沉默」那一档：默认关，且四条硬约束全在这里。
 *
 * 1. 单会话一次，冷却 24 小时；
 * 2. 只能由用户先做了伤害性的事触发——表现为模型把责任归给「对方」且评价明显负面；
 * 3. 3–15 分钟封顶，到点自动软化；
 * 4. 不发任何推送「她生气了，快去哄」。
 */
object SilenceController {

    const val COOLDOWN_MS = 24L * 60 * 60 * 1000

    /**
     * 是否可启动。
     * @param companionId 角色 id
     * @param events 输入参数 events
     * @param now 当前时间戳
     */
    fun canStart(companionId: Long, events: List<MoodEventEntity>, now: Long): Boolean {
        val last = events.filter {
            it.companionId == companionId && it.kind == MoodEventKind.SILENCE
        }.maxByOrNull { it.at } ?: return true
        return now - last.at >= COOLDOWN_MS
    }

    /**
     * 是否在这次回复后开始沉默。
     *
     * 只认「责任在对方 + 明显负向 + 有评价理由 + 张力过阈值」这一组条件，
     * 随机心情不好不触发。
     */
    fun shouldStart(
        state: MoodState,
        directive: MoodDirective,
        profile: MoodProfile,
        companionId: Long,
        events: List<MoodEventEntity>,
        now: Long,
        enabled: Boolean,
    ): Boolean {
        if (!enabled) return false
        if (directive.cause != "对方" || directive.why.isBlank()) return false
        if (directive.v > -0.3) return false
        if (state.tension < profile.tensionThreshold) return false
        return canStart(companionId, events, now)
    }

    /** 当前是否处在沉默中。已读状态位就是从这里推导的，不落库。 */
    fun isSilent(state: MoodState, enabled: Boolean): Boolean {
        if (!enabled) return false
        val silence = state.silence ?: return false
        return silence.active && silence.severity >= 0.35
    }

    /** 由确定性种子扰动算出的本轮修复门槛：轮次、跨度、内容类别与强修复最小等待。 */
    data class RecoveryThreshold(
        val needRounds: Int,
        val needSpreadMinutes: Long,
        val needCategories: Int,
        val strongMinGapMs: Long,
    )

    /**
     * 计算本轮修复门槛，用 [IntentAppraisal.jitter] 代替固定次数。
     *
     * 扰动幅度由 [MoodProfile.variability] 调制，门槛夹在 2..5 轮 / 1..4 分钟，
     * 保证「认真靠近终会被接住」，但用户摸不出「发满 N 条」的固定配方。
     * 相同种子必得相同门槛，与 CLI `mood::recovery_threshold` 对齐。
     *
     * @param profile 角色情绪档案
     * @param seed 确定性种子
     * @return 本轮门槛
     */
    fun recoveryThreshold(profile: MoodProfile, seed: String): RecoveryThreshold {
        val j = IntentAppraisal.jitter(seed)
        val amp = 0.35 + 0.65 * profile.variability
        val shift = (j - 0.5) * 2.0 * amp
        val (baseRounds, baseSpread) = when (profile.attachment) {
            AttachmentStyle.AVOIDANT -> 4 to 3L
            AttachmentStyle.ANXIOUS -> 2 to 1L
            else -> 3 to 2L
        }
        return RecoveryThreshold(
            needRounds = (baseRounds + shift).toInt().coerceIn(2, 5),
            needSpreadMinutes = (baseSpread + shift * 2.0).toLong().coerceIn(1, 4),
            needCategories = if (profile.attachment == AttachmentStyle.AVOIDANT) 3 else 2,
            strongMinGapMs = (IntentAppraisal.MIN_REPAIR_AFTER_SILENCE_MS * (1.0 + shift * 0.4))
                .toLong().coerceIn(30_000L, 120_000L),
        )
    }

    /**
     * 沉默是否可以被修复行为提前结束。
     *
     * 门槛不再固定次数，而是由 [recoveryThreshold] 按确定性种子扰动得出；
     * 中途出现明确伤害一票否决，到点自动软化由 [MoodDynamics.at] 兜底。
     *
     * @param evidence 从事件流推导的修复证据
     * @param profile 角色情绪档案（决定依恋调制与扰动幅度）
     * @param silenceStartedAt 本段沉默开始时间
     * @param now 当前时间
     * @param seed 确定性种子（角色 id + 沉默起点 + 轮次 + 输入）
     * @return 是否允许提前结束沉默
     */
    fun canRecover(
        evidence: RepairEvidence,
        profile: MoodProfile,
        silenceStartedAt: Long,
        now: Long,
        seed: String,
    ): Boolean {
        if (evidence.hasHurtful) return false
        val threshold = recoveryThreshold(profile, seed)
        if (evidence.hasStrongRepair && now - silenceStartedAt >= threshold.strongMinGapMs) return true
        return evidence.rounds >= threshold.needRounds &&
            evidence.spreadMinutes >= threshold.needSpreadMinutes &&
            evidence.categories >= threshold.needCategories
    }

    /** 沉默严重度：负向情绪和张力谁高取谁。 */
    fun severity(state: MoodState): Double = max(-state.v, state.tension).coerceIn(0.0, 1.0)
}
