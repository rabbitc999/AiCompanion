package com.rabbitc.aicompanion.core.relation

/**
 * 关系类型与好感度。
 *
 * 两件事分开建模，合成一个「关系档案」：
 * - **类型**（[RelationKind]）：你和 Ta 是什么关系——情侣、闺蜜、死党、基友……
 *   这是**称谓**，决定说话的分寸和边界（能开什么玩笑、能不能黏）。
 * - **好感度**（[Affinity]）：此刻有多亲近，-100 ~ +100 的数值，聊天会增减。
 *   这是**温度**，会浮动。
 *
 * 为什么要分开：用户既要能说「我们是闺蜜（不是情侣）」，也要能感觉「今天她好像有点生气」。
 * 只用一个数值表达不了称谓，只用称谓表达不了温度变化。
 *
 * **关系不看性别**：基友不一定是男生，闺蜜不一定是女生——类型和角色性别是两条独立的轴。
 * 用户自己选什么性别、角色是什么性别，都不影响能选哪些关系类型。
 */
enum class RelationKind(
    val label: String,
    /** 列表里显示的简称。 */
    val short: String,
    /** 一句话说明，编辑页用作提示。 */
    val hint: String,
) {
    LOVER("情侣", "情侣", "在一起的恋人，可以亲密、可以说想对方"),
    BESTIE("闺蜜", "闺蜜", "无话不谈的密友，分享八卦和心事，不带暧昧"),
    BRO("死党", "死党", "一起扛过事的老铁，说话随意、互相拆台"),
    BUDDY("基友", "基友", "同好搭档，靠共同爱好维系，损友式相处"),
    FRIEND("朋友", "朋友", "关系不错的普通朋友，客气但有温度"),
    FAMILY("家人", "家人", "像家人一样的照顾与牵挂"),
    MENTOR("师长", "师长", "指导与被指导，有分寸感，不越界"),
    RIVAL("对手", "对手", "互相较劲但也互相认可，嘴上不饶人"),
    ENEMY("仇人", "仇人", "互相看不顺眼，说话带刺，针锋相对"),
    STRANGER("陌生人", "陌生人", "刚认识，客气、保持距离、不打听私事"),
    ;

    companion object {
        const val KEY = "relationKind"
        fun fromKey(raw: String?): RelationKind =
            entries.firstOrNull { it.name.equals(raw, true) } ?: STRANGER
    }
}

/**
 * 好感度分档。数值是连续的，档位只是给用户和模型一个**说法**。
 *
 * | 区间 | 档位 | 说话方式 |
 * |------|------|----------|
 * | -100..-60 | 仇人 | 撕破脸、带刺、不掩饰厌恶 |
 * | -59..-1  | 冷淡 | 敷衍、保持距离 |
 * | 0..19    | 陌生人 | 客气、试探 |
 * | 20..44   | 眼熟 | 放松一点，愿意多说两句 |
 * | 45..69   | 亲近 | 主动关心、开玩笑 |
 * | 70..89   | 亲密 | 依赖、撒娇、袒露心事 |
 * | 90..100  | 挚爱 | 毫无保留 |
 */
enum class AffinityTier(val label: String, val from: Int, val to: Int) {
    HOSTILE("仇人", -100, -60),
    COLD("冷淡", -59, -1),
    STRANGER("陌生人", 0, 19),
    ACQUAINTED("眼熟", 20, 44),
    CLOSE("亲近", 45, 69),
    INTIMATE("亲密", 70, 89),
    DEVOTED("挚爱", 90, 100),
    ;

    companion object {
        fun of(value: Int): AffinityTier {
            val v = value.coerceIn(Affinity.MIN, Affinity.MAX)
            return entries.last { v >= it.from }
        }
    }
}

object Affinity {
    const val MIN = -100
    const val MAX = 100

    /** 新建角色时的默认好感度。 */
    const val DEFAULT = 30

    fun clamp(value: Int): Int = value.coerceIn(MIN, MAX)

    /**
     * 一次聊天的最大涨落。
     *
     * 别设太大：一轮 +20 会让六轮就满，失去「慢慢处」的感觉；
     * 也别太小：用户看不到变化。5 是「认真聊能看出来、但不会刷」的量级。
     */
    const val MAX_STEP = 5

    /**
     * AI 单轮表态允许的最大好感度变化。
     *
     * 比 [MAX_STEP]（手动 +/- 按钮的步长）大得多：关系存在突然升温或急转直下，
     * 硬夹在 ±5 会让「对方表白」「彻底闹掰」这类转折显得不真实。
     * 仍然保留一个上限而不是完全放开，避免一轮从 -100 直接跳到 +100 的荒谬值；
     * 什么时候该跳这么大由 prompt 的软约束（关系成熟 + 用户承诺）决定。
     */
    const val AI_MAX_STEP = 25
}

/**
 * 关系档案 = 类型 + 好感度 + 文字扮演资料。
 *
 * 存在 `CompanionEntity.personalityJson` 里（不改表），键见 [KEY_*]。
 * 为什么不加列：personalityJson 本来就是「设定」的集合，关系档案也是设定的一部分，
 * 放一起能让分享 / 备份 / 编辑器复用同一条路径，也省一次 schema 迁移。
 */
data class RelationProfile(
    val kind: RelationKind = RelationKind.STRANGER,
    val affinity: Int = Affinity.DEFAULT,
    /** 用户自己写的「扮演资料」：背景、口吻约定、世界观，整段注入 system。 */
    val roleplay: String = "",
    /** 角色性别。只是一条设定——**不影响能选哪些关系类型**。 */
    val companionGender: String = "",
    /** 用户性别。同上；角色叫对方时可以据此选「他/她/TA」。 */
    val userGender: String = "",
) {
    val tier: AffinityTier get() = AffinityTier.of(affinity)

    /** 给界面用的一行摘要：「闺蜜 · 亲近 58」。 */
    fun summary(): String = "${kind.label} · ${tier.label} $affinity"

    fun withAffinity(value: Int): RelationProfile = copy(affinity = Affinity.clamp(value))

    companion object {
        const val KEY_KIND = "relationKind"
        const val KEY_AFFINITY = "affinity"
        const val KEY_ROLEPLAY = "roleplay"
        const val KEY_COMPANION_GENDER = "companionGender"
        const val KEY_USER_GENDER = "userGender"

    }
}
