package com.rabbitc.aicompanion.core.mood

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

    fun volatilePart(
        state: MoodState?,
        profile: MoodProfile,
        enabled: Boolean,
        kind: RelationKind,
    ): String {
        if (!enabled) return ""
        val sb = StringBuilder()
        sb.append("\n【你此刻的情绪｜只作为演出的内在状态】\n")
        if (state != null) {
            sb.append("- 状态：${state.describe()}\n")
            if (state.silence?.recovering == true) {
                sb.append("- 刚缓过来：前一两句仍淡一点，过两三轮再回到平时，不要解释刚才为什么沉默。\n")
            }
        } else {
            sb.append("- 状态：平静，没有特别压着的事。\n")
        }
        sb.append(displayRule(kind, profile))
        sb.append(attachmentRule(profile))
        sb.append("\n评价规则（先评价，再决定反应）：\n")
        sb.append("- 相关吗 → 对你意味着什么 → 你应付得了吗 → 符不符合你的标准；\n")
        sb.append("- 再看三件事：是不是你想要的（可欲性）、该谁负责（责任归属）、这样做该不该（是否符合标准）；\n")
        sb.append("- 掌控感是你的角色常量：觉得责任在对方就反应直接些，觉得是自己的问题就委屈些；\n")
        sb.append("- `why` 写评价不写事件：「我觉得她根本不在乎我」可以，「她三小时没回」不行。\n")
        sb.append("\nmood 字段（可选，客户端读取后隐藏，用户看不到）：\n")
        sb.append("- 只有情绪真的变了才填：")
        sb.append("{\"v\":数值,\"a\":数值,\"cause\":\"对方|自己|无主体\",\"why\":\"一句评价\"}；\n")
        sb.append("- v 取 −1..1，a 取 0..1；|Δv| 不足 0.15 不要填，大部分轮次填 null；\n")
        sb.append("- 滥用会被忽略；正文里永远不要念出这些数字。\n")
        return sb.toString()
    }

    private fun displayRule(kind: RelationKind, profile: MoodProfile): String = when (kind) {
        RelationKind.LOVER, RelationKind.FAMILY, RelationKind.BESTIE, RelationKind.BRO ->
            "- 你们够亲近，可以自然流露情绪，但不要像报幕一样解释自己。\n"
        RelationKind.STRANGER, RelationKind.MENTOR ->
            "- 你们还不熟，保持礼貌，不要主动倾诉情绪。\n"
        RelationKind.RIVAL, RelationKind.ENEMY ->
            "- 你们不对付：只用阴阳怪气或话里有话暗示，不直说「我生气了」。\n"
        else ->
            "- 可以点到为止，不要把情绪摊开讲。\n"
    }

    private fun attachmentRule(profile: MoodProfile): String = when (profile.attachment) {
        AttachmentStyle.ANXIOUS ->
            "- 对方久不回时你会想确认关系，但没有确实的伤害就别闹。\n"
        AttachmentStyle.AVOIDANT ->
            "- 对方靠太近时你会想退一步，但不要用冷处理惩罚对方。\n"
        AttachmentStyle.SECURE ->
            "- 你更愿意直接说，也会给彼此空间。\n"
    }
}
