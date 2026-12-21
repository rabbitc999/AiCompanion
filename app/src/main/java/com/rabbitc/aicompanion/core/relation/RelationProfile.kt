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
    CUSTOM("自定义", "自定义", "你自己设定的关系，说话的分寸和边界按你写的来"),
    ;

    companion object {
        const val KEY = "relationKind"
        /** 自定义关系在 kind 存储值里的前缀：`CUSTOM:师徒`。 */
        const val CUSTOM_PREFIX = "CUSTOM:"
        /** 自定义关系最多几个字——这段要进 prompt 按 token 计费，不让它变成长句子。 */
        const val CUSTOM_MAX = 10

        /**
         * 按键解析。
         * @param raw 原始输入
         */
        fun fromKey(raw: String?): RelationKind {
            val value = raw.orEmpty().trim()
            if (value.startsWith(CUSTOM_PREFIX)) return CUSTOM
            return entries.firstOrNull { it.name.equals(value, true) } ?: STRANGER
        }

        /** 自定义关系的文字；非自定义返回空串。 */
        fun customText(raw: String?): String =
            raw.orEmpty().trim()
                .takeIf { it.startsWith(CUSTOM_PREFIX) }
                ?.removePrefix(CUSTOM_PREFIX)
                ?.trim()
                .orEmpty()

        /** 写进档案的 kind 值：自定义时用 `CUSTOM:文字`，其余用枚举名。 */
        fun encode(kind: RelationKind, customLabel: String): String =
            if (kind == CUSTOM) CUSTOM_PREFIX + customLabel.trim().take(CUSTOM_MAX) else kind.name

        /** 展示文案：自定义显示用户填的字（空则退回「自定义」）。 */
        fun labelOf(raw: String?): String = customText(raw).ifEmpty { fromKey(raw).label }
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
        /**
         * 构造实例。
         * @param value 值
         */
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

    /**
     * 夹取到范围。
     * @param value 值
     */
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

    /** 从这一档（亲近，45）起，关系进入「稳不稳」的阶段，提示词改用稳定度口径。 */
    const val STABILITY_START = 45

    /** 稳定度上限。 */
    const val STABILITY_MAX = 100
}

/**
 * 隐藏的「冷静期」状态：AI 情绪上头想降格时，先进入这里而不是真改 [kind]。
 *
 * **只可意会，不可言传**：用户看不到、UI 不显示「冷静期」，关系类型不变；
 * 它只通过 prompt 的冷淡语气让角色「冷一点」，连续两轮仍负向才真的降格。
 */
data class CooldownState(
    /** 想降到哪个类型；null = 不在冷静期。 */
    val target: RelationKind? = null,
    /** 连续负向轮数；达到 [RelationRules.COOLDOWN_TURNS] 才真降。 */
    val turns: Int = 0,
) {
    val active: Boolean get() = target != null
}

/**
 * 关系档案 = 类型 + 好感度 + 稳定度 + 文字扮演资料 + 隐藏冷静期。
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
    /**
     * 关系稳定度 0..100：好感度到顶后的二级维度，衡量「处得稳不稳」。
     * 从 [Affinity.STABILITY_START] 起启用；好感满 100 后正向增量转到这里，
     * 避免模型填正数被 clamp 白填、还以为「可以突然升温」。
     * 新字段一律放最后，保持前 5 个位置参数不变（老代码大量用位置参数构造）。
     */
    val stability: Int = 0,
    /** 隐藏冷静期；默认空。不进 UI、不写 relationshipStage。 */
    val cooldown: CooldownState = CooldownState(),
    /** 自定义关系的文字（kind=CUSTOM 时才有值），随 kind 一起存进 KEY_KIND。 */
    val customLabel: String = "",
) {
    val tier: AffinityTier get() = AffinityTier.of(affinity)

    /** 展示用的关系称谓：自定义显示用户填的字，否则用枚举 label。 */
    val displayKindLabel: String get() =
        if (kind == RelationKind.CUSTOM) customLabel.ifBlank { RelationKind.CUSTOM.label } else kind.label

    /**
     * 满档（90+）的称呼按关系类型走：情侣才叫「挚爱」，
     * 闺蜜 / 死党 / 基友等其他亲近关系叫「至交」，别把柏拉图式亲密写成爱情。
     */
    val displayTierLabel: String get() =
        if (tier == AffinityTier.DEVOTED && kind != RelationKind.LOVER) "至交" else tier.label

    /** 给界面用的一行摘要：「闺蜜 · 亲近 58」。 */
    fun summary(): String = "$displayKindLabel · $displayTierLabel $affinity"

    /**
     * 附加好感度。
     * @param value 值
     */
    fun withAffinity(value: Int): RelationProfile = copy(affinity = Affinity.clamp(value))

    /** 好感度到顶后，正向增量转存稳定度，负数先扣稳定度再扣好感度。 */
    fun withGrowth(delta: Int): RelationProfile {
        if (delta == 0) return this
        return if (delta > 0 && affinity >= Affinity.MAX) {
            copy(stability = (stability + delta).coerceIn(0, Affinity.STABILITY_MAX))
        } else if (delta < 0 && stability > 0) {
            val absorbed = (-delta).coerceAtMost(stability)
            copy(
                stability = stability - absorbed,
                affinity = (affinity + delta + absorbed).coerceIn(Affinity.MIN, Affinity.MAX),
            )
        } else {
            withAffinity(affinity + delta)
        }
    }

    companion object {
        const val KEY_KIND = "relationKind"
        const val KEY_AFFINITY = "affinity"
        const val KEY_STABILITY = "relationStability"
        const val KEY_ROLEPLAY = "roleplay"
        const val KEY_COMPANION_GENDER = "companionGender"
        const val KEY_USER_GENDER = "userGender"

    }
}
