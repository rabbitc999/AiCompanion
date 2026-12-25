package com.rabbitc.aicompanion.core.relation

/**
 * 关系类型：你和 Ta 是什么关系——情侣、闺蜜、死党、基友……
 *
 * 这是**称谓**，决定说话的分寸和边界（能开什么玩笑、能不能黏），
 * 不绑定任何数值温度。自定义关系用 `CUSTOM:文字` 存进 [KEY_KIND]。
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
 * 关系档案 = 类型 + 性别设定 + 自定义称谓。
 *
 * 存在 `CompanionEntity.personalityJson` 里（不改表），键见 [KEY_*]。
 * 为什么不加列：personalityJson 本来就是「设定」的集合，关系档案也是设定的一部分，
 * 放一起能让分享 / 备份 / 编辑器复用同一条路径，也省一次 schema 迁移。
 *
 * 不随聊天浮动：关系类型由用户设定，未锁定 [RelationPolicy.locked] 时 AI 可以按理由
 * 提议改称谓；除此之外没有任何数值或曲线。
 */
data class RelationProfile(
    val kind: RelationKind = RelationKind.STRANGER,
    /** 角色性别。只是一条设定——**不影响能选哪些关系类型**。 */
    val companionGender: String = "",
    /** 用户性别。同上；角色叫对方时可以据此选「他/她/TA」。 */
    val userGender: String = "",
    /** 自定义关系的文字（kind=CUSTOM 时才有值），随 kind 一起存进 KEY_KIND。 */
    val customLabel: String = "",
) {
    /** 展示用的关系称谓：自定义显示用户填的字，否则用枚举 label。 */
    val displayKindLabel: String get() =
        if (kind == RelationKind.CUSTOM) customLabel.ifBlank { RelationKind.CUSTOM.label } else kind.label

    companion object {
        const val KEY_KIND = "relationKind"
        const val KEY_COMPANION_GENDER = "companionGender"
        const val KEY_USER_GENDER = "userGender"
    }
}
