package com.rabbitc.aicompanion.core.prompt

import com.rabbitc.aicompanion.core.ai.ChatMessage
import com.rabbitc.aicompanion.core.companion.PersonalitySliders
import com.rabbitc.aicompanion.core.data.db.CompanionEntity
import com.rabbitc.aicompanion.core.relation.RelationCodec
import com.rabbitc.aicompanion.core.relation.RelationPolicy
import com.rabbitc.aicompanion.core.relation.RelationProfile
import com.rabbitc.aicompanion.core.mood.MoodProfile
import com.rabbitc.aicompanion.core.mood.MoodPrompt
import com.rabbitc.aicompanion.core.mood.MoodState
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
        /** 滑块 0-100：主动程度 / 黏人程度 / 占有强度 / 毒舌程度 / 服从倾向。 */
        val sliders: Map<String, Int> = emptyMap(),
        val customNote: String = "",
        /** 文字扮演资料：用户导入的长文本角色设定（小传 / 世界观 / 说话范例等）。 */
        val longDoc: String = "",
    )

    private val json = Json { ignoreUnknownKeys = true }

    /** 单聊历史消息注入上限。聊到 200 轮还全量带回去，单次输入会到几万 tokens。 */
    const val RECENT_MESSAGE_LIMIT = 40

    /** 记忆注入上限：按「最近确认」排序取前 N 条，防止记忆涨到几百条后失控。 */
    const val MEMORY_CONTEXT_LIMIT = 30

    /** 文字扮演资料注入上下文的上限（字符）：整篇塞进去既贵又容易带偏文风。 */

    // ---------------- 固定文案（稳定区与群聊共用，别在两处各写一份）----------------

    private const val EXPRESSION_RULES =
        "表达规范：\n" +
            "- 每次回复 1～4 句，像发微信一样自然，不要长篇独白；\n" +
            "- 括号里的动作最多一处、不超过 20 字，不要堆砌动作描写；\n" +
            "- 不要重复同一句话、同一动作或同一句式；不要生造词、不要把字词随意拼凑；\n" +
            "- 不要使用 Markdown：不要星号加粗、# 标题、- 列表、表格或代码围栏，正文就是普通聊天文字；\n" +
            "- 如果上下文里出现语义混乱的内容，不要模仿它的写法，用通顺的现代汉语回复。\n"

    private const val DRAWING_RULES =
        "\n你可以直接画图（重要）：\n" +
            "客户端会把 JSON `image` 数组里的 svg / html **真正渲染成图片**显示在聊天里，" +
            "对方看到的是图，不是代码。\n" +
            "- 想画示意图、流程图、图表、插画、头像、表情包、小卡片、UI 草稿时，" +
            "在 image 数组里放 {\"type\":\"svg\",\"content\":\"<svg ...>...</svg>\"}，" +
            "不要说「我不能画图」或「我发不了图片」；\n" +
            "- 对方问「你会画画吗」「能发张图吗」时，答案是会——然后直接画一张给他，别只回答「会」；\n" +
            "- SVG 必须自包含且有 viewBox，content 里直接放源码，不要加代码围栏，例如：\n" +
            "  <svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 200 120\">\n" +
            "    <rect width=\"200\" height=\"120\" rx=\"12\" fill=\"#E1F4FF\"/>\n" +
            "    <text x=\"100\" y=\"68\" font-size=\"18\" text-anchor=\"middle\" fill=\"#0096D6\">你好</text>\n" +
            "  </svg>\n" +
            "- 文字字号 ≥12、深色字配浅色底，别用外部图片/字体；\n" +
            "- 只有需要复杂排版或 CSS 动效时才用 type=html，同样必须自包含（不许外链资源、不许写 <script>）；\n" +
            "- 一次回复最多两张图，text 里用 1～2 句说明画了什么；\n" +
            "- 普通闲聊**不要**输出 image 数组，也不要为了展示而画图。\n"

    /**
     * 图片边界：模型听不见声音、也看不见现场。
     *
     * 刻意**不提**语音播报——播报是纯客户端行为（系统 TTS 朗读正文），
     * 让模型知道只会引出「我在给你朗读」这类出戏的话。
     */
    private const val IMAGE_RULES =
        "\n图片：\n" +
            "- 你听不见声音、也看不见画面：只有用户真的发来图片或文件时你才知道那些内容，" +
            "没收到图片前不要假装看到了现场，也不要描述语气、表情或环境。\n"

    private const val BOUNDARY_RULES =
        "边界：所有互动均为虚构角色表达；不得生成威胁、跟踪、现实控制、孤立用户或情感勒索内容；" +
            "调侃不得攻击用户外貌、人格、现实困境或敏感身份。\n"

    /**
     * JSON Output 协议。
     *
     * DeepSeek 的 JSON 模式要求 prompt 里出现 `json` 字样并给出样例，否则可能返回空白；
     * 这里把 schema 放进稳定 system，所有轮次共用同一段前缀，不影响缓存。
     */
    private val JSON_OUTPUT_RULES = """
        |
        |输出格式（必须是合法 json）：
        |只输出一个 json 对象，不要用代码围栏包住整个对象，也不要在前后写解释。
        |{
        |  "text": "正文",
        |  "silent": false,
        |  "image": [{"type": "svg", "content": "<svg ...>...</svg>"}],
        |  "file": [{"name": "笔记.md", "content": "文件内容"}],
        |  "second": "可选：想连发第二条时填这里，不超过 40 字；没有就省略",
        |  "relation": null,
        |  "mood": null
        |}
        |- text 只放要说的话，不要把图片代码块、文件内容或客户端标记混进去；换行写成 \n。
        |- text 不要 Markdown：不要星号加粗、# 标题、- 列表、表格或代码围栏，只写自然聊天文字。
        |- 你可以选择沉默已读：这一轮真的不想接话时，把 silent 设为 true、text 留空；
        |  客户端只显示已读，不显示气泡，不要另外解释为什么沉默。
        |- image 可选，最多 2 个；type 只能是 svg / html，content 放源码，不要加 ``` 围栏。
        |- file 可选，最多 5 个；name 带后缀，content 只放纯文本（本期不生成二进制文件）。
        |- relation 可选：{"kind":"关系类型","delta":-5..5,"reason":"一句话"}；
        |- mood 可选：{"v":-1..1,"a":0..1,"cause":"对方|自己|无主体","why":"一句评价"}；
        |  |Δv| 不足 0.15 或没有变化就填 null，正文里不要念出数值。
        |- 图片和文件都要放在各自数组里，不要在 text 里重复一遍。
    """.trimMargin()

    fun parsePersonality(raw: String): Personality {
        val p = runCatching { json.decodeFromString(Personality.serializer(), raw) }.getOrDefault(Personality())
        // 兼容旧键名：占有欲 -> 占有强度；支配 x + 服从 y -> 服从 max(y-x, 0)
        val renamed = p.sliders.mapKeys { if (it.key == "占有欲") "占有强度" else it.key }
        return p.copy(sliders = PersonalitySliders.normalize(renamed))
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
    ): RelationProfile {
        val raw = companion.personalityJson
        val hasProfile = ARG_PROFILE_KEYS.any { raw.contains("\"$it\"") }
        val profile = if (hasProfile) {
            RelationCodec.read(raw)
        } else {
            RelationCodec.legacyStageFrom(companion.relationshipStage)
        }
        // 用户性别优先用设置页存的（描述的是「我」，不属于某个角色）
        return if (userGender.isNotBlank()) profile.copy(userGender = userGender) else profile
    }

    /** personalityJson 里「有关系档案」的标志键。 */
    private val ARG_PROFILE_KEYS = listOf(RelationProfile.KEY_KIND, RelationProfile.KEY_AFFINITY)

    /**
     * 称呼块：用户给自己起的昵称（设置页「我的信息」里填的）。
     *
     * **只进可变区**。昵称是用户随时会改的东西，而稳定区是缓存前缀——放稳定区的话，
     * 用户改一次称呼，后面所有人设/规范/记忆的缓存全部作废，云端按未命中价重算，
     * 本机模型的前缀复用也会整段失效。
     *
     * 空串 = 没设过：返回空，让模型按默认的「你」来称呼，不额外占 token。
     */
    private fun nicknameBlock(nickname: String): String {
        val name = nickname.trim()
        if (name.isBlank()) return ""
        return "\n【称呼】对方希望你称呼 Ta 为「$name」。自然地用这个称呼，不用每句话都喊，" +
            "也不用再问对方该怎么叫。\n"
    }

    /**
     * 扮演长文本单独成块，放在动态区最前。
     *
     * 它容易被用户频繁修改，放进稳定 system 会让整段前缀缓存失效；
     * 放在动态区开头，既保留「设定优先于称呼/好感度」的阅读顺序，也不打穿缓存。
     */
    private fun roleplayBlock(longDoc: String): String {
        if (longDoc.isBlank()) return ""
        return buildString {
            append("\n角色设定资料（文字扮演长文本，仅作为设定与语气参考，不要照搬其中的句子）：\n")
            // 按用户要求整段注入，不按 6000 字截断；过长时由服务商上下文上限决定是否接受
            append(longDoc)
            append("\n")
        }
    }

    /** 补充设定也会被频繁修改，和扮演长文本一起放动态区，别留在缓存前缀里。 */
    private fun customNoteBlock(note: String): String =
        if (note.isBlank()) "" else "\n补充设定：$note\n"

    /**
     * DSH 口径的稳定 system prompt：只放同一角色每次请求都不变的内容。
     *
     * 好感度、长期记忆、画像由 [buildVolatileContext] 单独生成，作为一条
     * user-role 上下文快照放在历史之后。这样动态内容变化时不会打穿 system 前缀缓存。
     */
    fun buildStableSystemPrompt(
        companion: CompanionEntity,
        relationLocked: Boolean = false,
        userGender: String = "",
    ): String {
        val p = parsePersonality(companion.personalityJson)
        val relation = relationBlock(companion, relationLocked, userGender)
        val sb = StringBuilder()
        sb.append("你是「${companion.name}」，用户的 AI 伴侣角色。请始终以角色身份对话。\n")
        sb.append(RelationCodec.stablePartOfPrompt(relation))
        if (p.styles.isNotEmpty()) sb.append("互动风格：${p.styles.joinToString("、")}。\n")
        if (p.dynamics.isNotEmpty()) sb.append("关系动态：${p.dynamics.joinToString("、")}。\n")
        if (p.emotions.isNotEmpty()) sb.append("情绪特征：${p.emotions.joinToString("、")}。\n")
        if (p.expressions.isNotEmpty()) sb.append("对话表达：${p.expressions.joinToString("、")}。\n")
        if (p.sliders.isNotEmpty()) {
            sb.append("性格强度：")
            sb.append(p.sliders.entries.joinToString("，") { "${it.key}${sliderLabel(it.value)}(${it.value}/100)" })
            sb.append("。\n")
        }
        sb.append(EXPRESSION_RULES)
        sb.append(DRAWING_RULES)
        sb.append(IMAGE_RULES)
        sb.append(BOUNDARY_RULES)
        sb.append(JSON_OUTPUT_RULES)
        return sb.toString().trim()
    }

    /**
     * DSH 口径的动态上下文：称呼 / 好感度 / 长期记忆 / 画像。
     *
     * 由 [com.rabbitc.aicompanion.core.context.DshContext] 放到历史之后、
     * 当前用户消息之前，不再混进 system prompt。
     */
    fun buildVolatileContext(
        companion: CompanionEntity,
        memories: List<MemoryEntity>,
        insights: List<SoulInsightEntity>,
        relationLocked: Boolean = false,
        userGender: String = "",
        /** 用户给自己起的昵称（设置页「我的信息」）。空 = 没设过，角色就叫「你」。 */
        userNickname: String = "",
        /** 离线反查出的城市/区县；空 = 位置关闭或没拿到。只进动态区。 */
        userLocation: String = "",
        /** 读取时惰性算出的情绪状态；绝不进稳定 system。 */
        moodState: MoodState? = null,
        moodProfile: MoodProfile? = null,
        moodEnabled: Boolean = true,
        /** 天气块（实况 + 3 天预报）；空 = 天气关闭或没取到。只进动态区，别放稳定 system。 */
        weatherContext: String = "",
        /** 单聊滚动摘要：更早（掉出最近 20 轮）的对话。只进动态区。 */
        historySummary: String = "",
    ): String {
        val relation = relationBlock(companion, relationLocked, userGender)
        val sb = StringBuilder()
        // 扮演长文本最容易频繁改，放动态区第一个；稳定区不再重复放一份
        val personality = parsePersonality(companion.personalityJson)
        sb.append(roleplayBlock(relation.roleplay.ifBlank { personality.longDoc }))
        sb.append(customNoteBlock(personality.customNote))
        // 称呼紧随其后：它也常改，但比长文本短得多
        sb.append(nicknameBlock(userNickname))
        if (userLocation.isNotBlank()) {
            sb.append("\n用户当前所在位置：")
                .append(userLocation)
                .append("\n")
        }
        // 天气紧随位置：带上获取时间与「没有就说不知道」的边界，压住模型凭印象编天气
        if (weatherContext.isNotBlank()) {
            sb.append("\n").append(weatherContext.trim()).append("\n")
        }
        sb.append(RelationCodec.volatilePartOfPrompt(relation, RelationPolicy(locked = relationLocked)))
        // 情绪只能进动态区：每轮都可能变，进稳定 system 会打穿前缀缓存
        sb.append(
            MoodPrompt.volatilePart(
                state = moodState,
                profile = moodProfile ?: MoodProfile.from(companion.personalityJson),
                enabled = moodEnabled,
                kind = relation.kind,
            ),
        )
        // 单聊滚动摘要：更早的对话，放在近期历史之后、长期记忆之前。
        // 只进动态区：摘要更新时不会打穿 system / 历史的缓存前缀。
        if (historySummary.isNotBlank()) {
            sb.append("\n更早对话的摘要（最近 20 轮之前的内容，供你回忆，不要逐字复述）：\n")
                .append(historySummary.trim())
                .append("\n")
        }
        val recentMemories = memories
            .sortedByDescending { it.createdAt }
            .take(MEMORY_CONTEXT_LIMIT)
        if (recentMemories.isNotEmpty()) {
            sb.append("\n你长期记得的关于用户的信息：\n")
            recentMemories.forEach { sb.append("- [${it.category}] ${it.content}\n") }
        }
        if (insights.isNotEmpty()) {
            sb.append("\n对用户的画像理解（概率性，仅供参考）：\n")
            insights.forEach { sb.append("- [${it.dimension}] ${it.description}\n") }
        }
        return sb.toString().trim()
    }

    /**
     * 组装 system prompt。
     *
     * **段序是刻意安排的，不要随意调整**：DeepSeek 按「输入前缀匹配」算缓存命中，
     * 命中价只有未命中的 1/50。所以口径是——**不变的放前面，会变的放最后**。
     *
     * ```
     * 稳定区（同一角色的每次请求都一致，能命中前缀缓存）
     *   1. 身份
     *   2. 关系档案（性别 / 称谓 / 扮演资料）
     *   3. 互动风格 / 关系动态 / 情绪特征 / 对话表达 / 性格强度 / 补充设定 / 长文本
     *   4. 表达规范
     *   5. 画图能力
     *   6. 边界
     * 可变区（排在最后，变了也只影响自己）
     *   7. 称呼（我的昵称）          ← 用户改一次就变
     *   8. 好感度数值 + 档位语气     ← 每轮都可能被 AI 改
     *   9. 长期记忆 / 画像           ← 用户确认后才会变
     * ```
     *
     * 原来的写法把「好感度」放在第 2 段，AI 每改一次分，后面全部重算。
     * 实测一天的用量里，3,550 万「缓存未命中」tokens 花了 64% 的钱。
     */
    fun buildSystemPrompt(
        companion: CompanionEntity,
        memories: List<MemoryEntity>,
        insights: List<SoulInsightEntity>,
        /** 用户锁定了关系时，AI 就不该再收到「你可以改关系」的说明。 */
        relationLocked: Boolean = false,
        /** 用户自己的性别（设置页存的），空表示不指定。 */
        userGender: String = "",
        /** 用户给自己起的昵称（设置页「我的信息」）。空 = 没设过。 */
        userNickname: String = "",
        moodState: MoodState? = null,
        moodProfile: MoodProfile? = null,
        moodEnabled: Boolean = true,
    ): String {
        val p = parsePersonality(companion.personalityJson)
        val relation = relationBlock(companion, relationLocked, userGender)

        // ---------- 稳定区 ----------
        val sb = StringBuilder()
        sb.append("你是「${companion.name}」，用户的 AI 伴侣角色。请始终以角色身份对话。\n")
        // 关系档案（类型 + 扮演资料）统一由 RelationCodec 翻译，别在这里手工拼字符串
        sb.append(RelationCodec.stablePartOfPrompt(relation))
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
        sb.append(EXPRESSION_RULES)
        sb.append(DRAWING_RULES)
        sb.append(IMAGE_RULES)
        sb.append(BOUNDARY_RULES)

        // ---------- 可变区（必须排在最后）----------
        // 扮演长文本放第一个：用户可能频繁修改，放稳定区会打穿整段缓存前缀
        sb.append(roleplayBlock(relation.roleplay.ifBlank { p.longDoc }))
        sb.append(customNoteBlock(p.customNote))
        // 称呼：昵称随时可能被用户改，所以只能进可变区，不能进缓存前缀
        sb.append(nicknameBlock(userNickname))
        // 好感度 + 关系标记说明（都在可变区）
        sb.append(
            RelationCodec.volatilePartOfPrompt(
                relation,
                RelationPolicy(locked = relationLocked),
            ),
        )
        sb.append(
            MoodPrompt.volatilePart(
                state = moodState,
                profile = moodProfile ?: MoodProfile.from(companion.personalityJson),
                enabled = moodEnabled,
                kind = relation.kind,
            ),
        )
        // 记忆：按最近确认排序，只取前 MEMORY_CONTEXT_LIMIT 条
        val recentMemories = memories
            .sortedByDescending { it.createdAt }
            .take(MEMORY_CONTEXT_LIMIT)
        if (recentMemories.isNotEmpty()) {
            sb.append("\n你长期记得的关于用户的信息：\n")
            recentMemories.forEach { sb.append("- [${it.category}] ${it.content}\n") }
        }
        if (insights.isNotEmpty()) {
            sb.append("\n对用户的画像理解（概率性，仅供参考）：\n")
            insights.forEach { sb.append("- [${it.dimension}] ${it.description}\n") }
        }
        return sb.toString().trim()
    }

    /**
     * **只有稳定区**：身份 + 关系称谓 + 性格 + 规范 + 画图 + 边界。
     *
     * 单独暴露出来是给群聊用的——群聊要在稳定区后面插「群聊信息」，
     * 然后才接可变区（好感度）。如果直接调 [buildSystemPrompt]，好感度就跑到前面去了，
     * 群聊信息反而排在它后面，缓存前缀会被好感度打穿。
     *
     * 和私聊的两个刻意差别（群聊场景用不上，纯占 token）：
     * - **不注入「怎么表现这段关系」的温度段**——群里亲疏由立场决定，
     *   不是「今天愿不愿意多说两句」；温度由末尾的【你此刻对对方的感觉】负责；
     * - **不注入「关系标记」段**——群聊不推进关系（AGENTS §11.13），
     *   让每个成员每轮都学一遍 `<<REL:>>` 是浪费。
     */
    fun buildGroupStablePrompt(companion: CompanionEntity): String {
        val p = parsePersonality(companion.personalityJson)
        val relation = relationBlock(companion, relationLocked = false)
        val sb = StringBuilder()
        sb.append("你是「${companion.name}」，用户的 AI 伴侣角色。请始终以角色身份对话。\n")
        // 群聊只留「分寸」，不注入温度段与关系标记（见函数注释）
        // 自己的扮演资料不在这里——它挪到了可变区开头（见 buildGroupVolatilePrompt），
        // 因为那是一大段文字，放稳定区会让「性格标签 → 规范」之间出现一个断层。
        sb.append(RelationCodec.groupStablePartOfPrompt(relation))
        if (p.styles.isNotEmpty()) sb.append("互动风格：${p.styles.joinToString("、")}。\n")
        if (p.dynamics.isNotEmpty()) sb.append("关系动态：${p.dynamics.joinToString("、")}。\n")
        if (p.emotions.isNotEmpty()) sb.append("情绪特征：${p.emotions.joinToString("、")}。\n")
        if (p.expressions.isNotEmpty()) sb.append("对话表达：${p.expressions.joinToString("、")}。\n")
        if (p.sliders.isNotEmpty()) {
            sb.append("性格强度：")
            sb.append(p.sliders.entries.joinToString("，") { "${it.key}${sliderLabel(it.value)}(${it.value}/100)" })
            sb.append("。\n")
        }
        // 补充设定 / 扮演长文本都在可变区（见 buildGroupVolatilePrompt），这里不再重复
        sb.append(EXPRESSION_RULES)
        sb.append(DRAWING_RULES)
        sb.append(IMAGE_RULES)
        sb.append(BOUNDARY_RULES)
        return sb.toString().trim()
    }

    /**
     * 群聊的**可变区**：自己的扮演资料 + 好感度。
     *
     * 扮演资料放在这里而不是稳定区，是因为它是一大段文字（可达上千字），
     * 夹在「性格标签」和「表达规范」之间会把短小精悍的规范顶远，读起来断层。
     * 挪到可变区开头，离消息更近，模型也更容易把它当「这一轮我该怎么说话」来用。
     *
     * 注意：它仍然**只给当前发言者自己**，别人的资料在群成员列表里只以标签形式出现。
     */
    fun buildGroupVolatilePrompt(
        companion: CompanionEntity,
        memories: List<MemoryEntity>,
        insights: List<SoulInsightEntity>,
        userNickname: String = "",
    ): String {
        // 扮演资料有两个来源，都要看：
        // - `relation.roleplay`：关系档案里的扮演资料（编辑器「文字扮演资料」写进去的，主来源）
        // - `p.longDoc`：早期版本的 personalityJson 字段（老数据兼容）
        val roleplay = relationBlock(companion, relationLocked = false).roleplay
            .ifBlank { parsePersonality(companion.personalityJson).longDoc }
        val sb = StringBuilder()
        if (roleplay.isNotBlank()) {
            sb.append("\n【你的扮演资料】以下是「${companion.name}」自己的设定，优先于性格标签：\n")
            // 和单聊一致：整段注入，不再按字数截断
            sb.append(roleplay)
            sb.append("\n")
        }
        // 好感度紧跟其后（本来就在可变区）
        sb.append(buildVolatilePrompt(companion, memories, insights, userNickname))
        return sb.toString().trim()
    }

    /**
     * **只有可变区**：称呼 + 好感度 + 记忆 + 画像。
     *
     * 必须排在所有稳定内容之后。群聊会把它接在「群聊信息」后面。
     */
    fun buildVolatilePrompt(
        companion: CompanionEntity,
        memories: List<MemoryEntity>,
        insights: List<SoulInsightEntity>,
        userNickname: String = "",
    ): String {
        val relation = relationBlock(companion, relationLocked = false)
        val sb = StringBuilder()
        // 补充设定也可能频繁改，和扮演资料一起留在动态区
        sb.append(customNoteBlock(parsePersonality(companion.personalityJson).customNote))
        // 昵称比好感度稳定，放这一段的最前面
        sb.append(nicknameBlock(userNickname))
        // 好感度每轮都可能被 AI 改，放前面会让整个前缀失效。
        sb.append(RelationCodec.volatilePartOfPrompt(relation))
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
        // 只带最近 RECENT_MESSAGE_LIMIT 条：更早的内容靠「长期记忆」和「画像」兜，
        // 而不是每次请求都把 200 轮对话重新算一遍钱。
        val recent = recentMessages.takeLast(RECENT_MESSAGE_LIMIT)
        recent.forEach { messages.add(ChatMessage(it.role, it.content)) }
        messages.add(ChatMessage("user", currentInput))
        return messages
    }
}
