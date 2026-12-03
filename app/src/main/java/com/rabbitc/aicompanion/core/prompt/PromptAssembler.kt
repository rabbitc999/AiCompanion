package com.rabbitc.aicompanion.core.prompt

import com.rabbitc.aicompanion.core.ai.ChatMessage
import com.rabbitc.aicompanion.core.data.db.CompanionEntity
import com.rabbitc.aicompanion.core.relation.RelationCodec
import com.rabbitc.aicompanion.core.relation.RelationPolicy
import com.rabbitc.aicompanion.core.relation.RelationProfile
import com.rabbitc.aicompanion.core.data.db.MemoryEntity
import com.rabbitc.aicompanion.core.data.db.MessageEntity
import com.rabbitc.aicompanion.core.data.db.SoulInsightEntity
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * 本地 Prompt 组装器。
 *
 * 只有被选入上下文的内容才会发送给 AI 服务商：
 * 系统提示（人格设定 + 关系阶段） + 相关长期记忆 + 最近消息 + 当前消息。
 */
object PromptAssembler {

    @Serializable
    data class Personality(
        val styles: List<String> = emptyList(),      // 互动风格
        val dynamics: List<String> = emptyList(),    // 关系动态
        val emotions: List<String> = emptyList(),    // 情绪特征
        val expressions: List<String> = emptyList(), // 对话表达
        /** 滑块 0-100：主动程度 / 黏人程度 / 占有欲 / 毒舌程度 / 支配倾向 / 服从倾向。 */
        val sliders: Map<String, Int> = emptyMap(),
        val customNote: String = "",
        /** 文字扮演资料：用户导入的长文本角色设定（小传 / 世界观 / 说话范例等）。 */
        val longDoc: String = "",
    )

    private val json = Json { ignoreUnknownKeys = true }

    /** 文字扮演资料注入上下文的上限（字符）：整篇塞进去既贵又容易带偏文风。 */
    const val LONG_DOC_CONTEXT_LIMIT = 6000

    fun parsePersonality(raw: String): Personality {
        val p = runCatching { json.decodeFromString(Personality.serializer(), raw) }.getOrDefault(Personality())
        // 兼容旧键名：占有欲 -> 占有强度
        if ("占有欲" in p.sliders && "占有强度" !in p.sliders) {
            return p.copy(sliders = p.sliders.mapKeys { if (it.key == "占有欲") "占有强度" else it.key })
        }
        return p
    }

    fun sliderLabel(value: Int): String = when {
        value <= 20 -> "较低"
        value <= 40 -> "偏低"
        value <= 60 -> "中等"
        value <= 80 -> "较高"
        else -> "很高"
    }

    /**
     * 关系档案的 system 片段。
     *
     * 老数据兼容：升级上来的角色 personalityJson 里还没有关系档案，
     * 这时按旧的 relationshipStage 映射一个合理起点，别让用户一升级就变回「陌生人」。
     * 判断依据看 `relationKind` 这个键在不在——而不是看值等不等于 STRANGER，
     * 因为用户**可能真的选**了陌生人。
     */
    private fun relationBlock(
        companion: CompanionEntity,
        relationLocked: Boolean,
        userGender: String = "",
    ): String {
        val raw = companion.personalityJson
        val hasProfile = ARG_PROFILE_KEYS.any { raw.contains("\"$it\"") }
        val profile = if (hasProfile) {
            RelationCodec.read(raw)
        } else {
            RelationCodec.legacyStageFrom(companion.relationshipStage)
        }
        // 用户性别优先用设置页存的（描述的是「我」，不属于某个角色）
        val withUserGender = if (userGender.isNotBlank()) {
            profile.copy(userGender = userGender)
        } else {
            profile
        }
        return RelationCodec.describeForPrompt(withUserGender) +
            RelationCodec.directiveInstruction(RelationPolicy(locked = relationLocked))
    }

    /** personalityJson 里「有关系档案」的标志键。 */
    private val ARG_PROFILE_KEYS = listOf(RelationProfile.KEY_KIND, RelationProfile.KEY_AFFINITY)

    fun buildSystemPrompt(
        companion: CompanionEntity,
        memories: List<MemoryEntity>,
        insights: List<SoulInsightEntity>,
        /** 用户锁定了关系时，AI 就不该再收到「你可以改关系」的说明。 */
        relationLocked: Boolean = false,
        /** 用户自己的性别（设置页存的），空表示不指定。 */
        userGender: String = "",
    ): String {
        val p = parsePersonality(companion.personalityJson)
        val sb = StringBuilder()
        sb.append("你是「${companion.name}」，用户的 AI 伴侣角色。请始终以角色身份对话。\n")
        // 关系档案（类型 + 好感度 + 扮演资料）统一由 RelationCodec 翻译，别在这里手工拼字符串——
        // 口径的唯一出口在 core/relation/，改规则只改那一处。
        sb.append(relationBlock(companion, relationLocked, userGender))
        if (p.styles.isNotEmpty()) sb.append("互动风格：${p.styles.joinToString("、")}。\n")
        if (p.dynamics.isNotEmpty()) sb.append("关系动态：${p.dynamics.joinToString("、")}。\n")
        if (p.emotions.isNotEmpty()) sb.append("情绪特征：${p.emotions.joinToString("、")}。\n")
        if (p.expressions.isNotEmpty()) sb.append("对话表达：${p.expressions.joinToString("、")}。\n")
        if (p.sliders.isNotEmpty()) {
            sb.append("性格强度：")
            sb.append(p.sliders.entries.joinToString("，") { "${it.key}${sliderLabel(it.value)}(${it.value}/100)" })
            sb.append("。\n")
        }
        if (p.customNote.isNotBlank()) sb.append("补充设定：${p.customNote}\n")
        if (p.longDoc.isNotBlank()) {
            sb.append("\n角色设定资料（文字扮演长文本，仅作为设定与语气参考，不要照搬其中的句子）：\n")
            sb.append(
                if (p.longDoc.length > LONG_DOC_CONTEXT_LIMIT) {
                    p.longDoc.take(LONG_DOC_CONTEXT_LIMIT) + "\n…（后文省略）"
                } else {
                    p.longDoc
                },
            )
            sb.append("\n")
        }
        sb.append("表达规范：\n")
        sb.append("- 每次回复 1～4 句，像发微信一样自然，不要长篇独白；\n")
        sb.append("- 括号里的动作最多一处、不超过 20 字，不要堆砌动作描写；\n")
        sb.append("- 不要重复同一句话、同一动作或同一句式；不要生造词、不要把字词随意拼凑；\n")
        sb.append("- 如果上下文里出现语义混乱的内容，不要模仿它的写法，用通顺的现代汉语回复。\n")
        // 画图能力单独成段、放在边界条款之前：
        // 用户反馈「模型不知道自己能画图」，说明这段要么没被读到、要么太像免责声明。
        sb.append("\n你可以直接画图（重要）：\n")
        sb.append(
            "客户端会把 ```svg / ```html 代码块**真正渲染成图片**显示在聊天里，" +
                "对方看到的是图，不是代码。\n",
        )
        sb.append("- 想画示意图、流程图、图表、插画、头像、表情包、小卡片、UI 草稿时，")
        sb.append("**直接用 ```svg 代码块输出 SVG 源码**，不要说「我不能画图」或「我发不了图片」；\n")
        sb.append("- 对方问「你会画画吗」「能发张图吗」时，答案是会——然后直接画一张给他，别只回答「会」；\n")
        sb.append(
            "- SVG 必须自包含且有 viewBox，例如：\n" +
                "  ```svg\n" +
                "  <svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 200 120\">\n" +
                "    <rect width=\"200\" height=\"120\" rx=\"12\" fill=\"#E1F4FF\"/>\n" +
                "    <text x=\"100\" y=\"68\" font-size=\"18\" text-anchor=\"middle\" fill=\"#0096D6\">你好</text>\n" +
                "  </svg>\n" +
                "  ```\n",
        )
        sb.append("- 文字字号 ≥12、深色字配浅色底，别用外部图片/字体；\n")
        sb.append(
            "- 只有需要复杂排版或 CSS 动效时才用 ```html 代码块，" +
                "同样必须自包含（不许外链资源、不许写 <script>）；\n",
        )
        sb.append("- 一次回复最多两张图，代码块外用 1～2 句说明画了什么；\n")
        sb.append("- 普通闲聊**不要**输出代码块，也不要为了展示而画图。\n")
        sb.append("边界：所有互动均为虚构角色表达；不得生成威胁、跟踪、现实控制、孤立用户或情感勒索内容；")
        sb.append("调侃不得攻击用户外貌、人格、现实困境或敏感身份。\n")
        if (memories.isNotEmpty()) {
            sb.append("\n你长期记得的关于用户的信息：\n")
            memories.forEach { sb.append("- [${it.category}] ${it.content}\n") }
        }
        if (insights.isNotEmpty()) {
            sb.append("\n对用户的画像理解（概率性，仅供参考）：\n")
            insights.forEach { sb.append("- [${it.dimension}] ${it.description}\n") }
        }
        return sb.toString().trim()
    }

    fun buildMessages(
        companion: CompanionEntity,
        memories: List<MemoryEntity>,
        insights: List<SoulInsightEntity>,
        recentMessages: List<MessageEntity>,
        currentInput: String,
        /** 用户性别（设置页存的）。纯函数不读偏好，由调用方传进来。 */
        userGender: String = "",
        /** 关系是否被用户锁定（锁定后不再告诉模型它可以改关系）。 */
        relationLocked: Boolean = false,
    ): List<ChatMessage> {
        val messages = mutableListOf(
            ChatMessage(
                "system",
                buildSystemPrompt(companion, memories, insights, relationLocked, userGender),
            ),
        )
        recentMessages.forEach { messages.add(ChatMessage(it.role, it.content)) }
        messages.add(ChatMessage("user", currentInput))
        return messages
    }
}
