package com.rabbitc.aicompanion.core.mood

import com.rabbitc.aicompanion.core.data.db.MoodEventEntity
import com.rabbitc.aicompanion.core.data.db.MoodEventKind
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

    /** 轻度一次哄好；重度要两次，或者等时间到。 */
    fun sootheBreaks(silence: SilenceState): Boolean =
        silence.severity < 0.5 || silence.sootheCount >= 2

    /** 沉默严重度：负向情绪和张力谁高取谁。 */
    fun severity(state: MoodState): Double = max(-state.v, state.tension).coerceIn(0.0, 1.0)
}
