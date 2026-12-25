package com.rabbitc.aicompanion.core.relation

import com.rabbitc.aicompanion.core.intent.IntentAppraisal

/**
 * 关系类型的「升格 / 降格」判定。
 *
 * 背景：AI 曾仅凭一句 reason 就把关系从朋友改到情侣、或情绪上头单方面降到仇人。
 * 用户要的是——**升格要有用户近期明确表态**，**降格也要用户明确说分手 / 绝交**。
 * 两者都只在「AI 主动改类型」时生效；用户自己明确说分手/绝交的，由 [userWantsBreakup]
 * 判定后照办。
 *
 * 全部是纯函数，不碰 Android、不落库，方便单测钉死边界。
 */
object RelationEscalation {

    /** 亲疏序：数值越大越亲近。用于判断一次 kind 变化是升格还是降格。 */
    private val CLOSENESS = mapOf(
        RelationKind.ENEMY to 0,
        RelationKind.STRANGER to 1,
        RelationKind.RIVAL to 2,
        RelationKind.MENTOR to 3,
        RelationKind.FRIEND to 4,
        RelationKind.BUDDY to 5,
        RelationKind.BRO to 6,
        RelationKind.BESTIE to 7,
        RelationKind.FAMILY to 8,
        RelationKind.LOVER to 9,
    )

    /**
     * 是否为升格。
     * @param from 起始 id 列表
     * @param to 目标 id
     */
    fun isEscalation(from: RelationKind, to: RelationKind): Boolean =
        (CLOSENESS[to] ?: 0) > (CLOSENESS[from] ?: 0)

    /**
     * 是否为降格。
     * @param from 起始 id 列表
     * @param to 目标 id
     */
    fun isDowngrade(from: RelationKind, to: RelationKind): Boolean =
        (CLOSENESS[to] ?: 0) < (CLOSENESS[from] ?: 0)

    /**
     * 四种亲近关系可以互相转换：情侣 / 闺蜜 / 死党 / 基友。
     * 它们之间是「关系形态」的切换，不是疏远的降格，也不要求用户逐次表态。
     */
    private val CLOSE_GROUP = setOf(
        RelationKind.LOVER, RelationKind.BESTIE, RelationKind.BRO, RelationKind.BUDDY,
    )

    /**
     * 是否为亲近组互转。
     * @param from 起始 id 列表
     * @param to 目标 id
     */
    fun isCloseGroupConversion(from: RelationKind, to: RelationKind): Boolean =
        from != to && from in CLOSE_GROUP && to in CLOSE_GROUP

    /**
     * 用户是否明确要求结束「当前」关系。
     *
     * 交给 [IntentAppraisal] 做指向性判定：「我和前女友分手了」「我兄弟分手了」这类
     * 第三人称 / 既往叙述不再放行降格，只有用户明确对当前角色表态才生效。
     *
     * @param text 用户消息
     */
    fun userWantsBreakup(text: String): Boolean =
        IntentAppraisal.evaluate(text).intent == IntentAppraisal.Intent.BREAKUP

    /** 用户明确表达想升级/确认关系。升格必须有这样的表态，否则不真改。 */
    private val COMMIT = listOf(
        Regex("在一起吧|我们在一起|做我(男|女)?朋友|当我(男|女)?朋友|交往吧|我们交往|确定关系"),
        Regex("我喜欢你|我爱你|爱你|喜欢你|想和你在一起|不想只做(朋友|闺蜜|兄弟)|不只是朋友"),
        Regex("做我对象|当我对象|当我(男|女)朋友|我们试试|处对象"),
    )
    /**
     * 用户近期是否有表态。
     * @param text 文本
     */
    fun hasUserCommitment(text: String): Boolean = COMMIT.any { it.containsMatchIn(text) }

    /** 近期用户消息里有没有明确表态（任一命中即可）。 */
    fun recentHasCommitment(recentUserTexts: List<String>): Boolean =
        recentUserTexts.any { hasUserCommitment(it) }

    /**
     * 近期用户消息里有没有明确结束关系（任一命中即可）。
     *
     * 只回看最近 [IntentAppraisal.RECENT_MAX] 条；调用方应把输入限制在最近
     * [IntentAppraisal.RECENT_WINDOW_MS] 内（见 [IntentAppraisal.recentHasBreakup]），
     * 避免几小时前一句气话长期放行 AI 降格。
     *
     * @param recentUserTexts 近期用户消息，按时间升序
     */
    fun recentWantsBreakup(recentUserTexts: List<String>): Boolean =
        recentUserTexts.takeLast(IntentAppraisal.RECENT_MAX).any { userWantsBreakup(it) }
}
