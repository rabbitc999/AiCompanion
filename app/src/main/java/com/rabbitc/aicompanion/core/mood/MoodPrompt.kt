package com.rabbitc.aicompanion.core.mood

import com.rabbitc.aicompanion.core.prompt.template.PromptTemplates
import com.rabbitc.aicompanion.core.relation.RelationKind

/**
 * 情绪的动态区提示词。
 *
 * 硬约束：只能进 [com.rabbitc.aicompanion.core.prompt.PromptAssembler.buildVolatileContext]，
 * **绝不能进稳定 system**。情绪每轮都可能变，进前缀缓存会让缓存命中率直接归零。
 *
 * 状态描述不写数字（「有点闷」而不是「v=-0.6」），模型读到数字会开始念分数；
 * 只有协议行里需要它写数值。
 */
object MoodPrompt {

    /** 提取可变区片段。 */
    fun volatilePart(
        state: MoodState?,
        profile: MoodProfile,
        enabled: Boolean,
        kind: RelationKind,
    ): String {
        if (!enabled) return ""
        // 文案全在 mood_volatile.tmpl；这里只算「该输出哪几行」的布尔标志。
        // 关系分寸与依恋风格是互斥分支，用平级 if 而非嵌套，模板引擎的 if 只认真值。
        val displayClose = kind in setOf(
            RelationKind.LOVER, RelationKind.FAMILY, RelationKind.BESTIE, RelationKind.BRO,
        )
        val displayUnfamiliar = kind in setOf(RelationKind.STRANGER, RelationKind.MENTOR)
        val displayRival = kind in setOf(RelationKind.RIVAL, RelationKind.ENEMY)
        // 上面三类都没命中时走「点到为止」；注意 FRIEND / BUDDY 等落在这一档
        val displayDefault = !displayClose && !displayUnfamiliar && !displayRival
        return PromptTemplates.render(
            "mood_volatile",
            mapOf(
                "hasState" to (state != null),
                "noState" to (state == null),
                // 档位和聊天设置里的心情卡读同一份；没有状态时也是「平静」，绝不空着让 AI 猜。
                "badge" to MoodBadge.of(state).label,
                "stateText" to (state?.describe().orEmpty()),
                "recovering" to (state?.silence?.recovering == true),
                "displayClose" to displayClose,
                "displayUnfamiliar" to displayUnfamiliar,
                "displayRival" to displayRival,
                "displayDefault" to displayDefault,
                "attachAnxious" to (profile.attachment == AttachmentStyle.ANXIOUS),
                "attachAvoidant" to (profile.attachment == AttachmentStyle.AVOIDANT),
                "attachSecure" to (profile.attachment == AttachmentStyle.SECURE),
            ),
        )
    }
}
