package com.rabbitc.aicompanion.core.companion

import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * 性格标签的五个分类：前四类是多选 Chip，最后一类是强度滑杆。
 *
 * [label] 是给用户看的分组名；[key] 只在代码里比较用，不写进角色档案。
 * 自定义标签和内置标签共用同一套分类，这样编辑页不必为两套标签维护两份 ChipGroup。
 */
@Serializable
enum class CustomTraitCategory(val key: String, val label: String) {
    STYLE("style", "互动风格"),
    DYNAMICS("dynamics", "关系动态"),
    EMOTION("emotion", "情绪特征"),
    EXPRESSION("expression", "对话表达"),
    SLIDER("slider", "性格强度"),
}

/**
 * 一条自定义标签声明的「矛盾性格」：[other] 是对方标签名，[reason] 是为什么矛盾。
 *
 * 只存标签名不存 id：矛盾规则要能指向内置标签（它们没有 id），而且标签改名后
 * 旧规则失效是可接受的——用户本来就要重新确认一次关系。
 */
@Serializable
data class CustomConflict(
    val other: String,
    val reason: String,
)

/**
 * 用户自己添加的一个性格标签或性格滑杆。
 *
 * [label] 才是写进 `personalityJson` 的值，[id] 只用于本页的编辑/删除定位，
 * 因此改名字不会让已选这个标签的角色失效（角色里存的是名字）。
 * [explanation] / [examples] 会在保存角色时折成一段说明一起写进档案，
 * 模型据此理解「这个自定义词到底是什么意思」，否则自定义标签只是一串生僻词。
 */
@Serializable
data class CustomTrait(
    val id: String,
    val category: CustomTraitCategory,
    val label: String,
    val explanation: String = "",
    val examples: String = "",
    val conflicts: List<CustomConflict> = emptyList(),
)

/** 全局自定义标签目录，存在 SharedPreferences 里，所有角色共用。 */
@Serializable
data class CustomTraitCatalog(
    val traits: List<CustomTrait> = emptyList(),
)

/**
 * 内置性格标签 / 滑杆的唯一来源。
 *
 * 原来这些常量散在 `CompanionsViewModel` 里，管理页要列出「系统标签不可管理」
 * 就得再抄一份。挪到这里后编辑页、管理页、冲突检测读的是同一份，改一处即可。
 */
object SystemTraits {

    val STYLES = listOf("傲娇", "腹黑", "直球", "黏人", "高冷", "慢热", "贫嘴", "撒娇", "毒舌", "温柔", "活泼", "理性", "神秘", "独立感强")
    val DYNAMICS = listOf("主动型", "被动型", "占有欲", "容易吃醋", "保护欲", "支配型", "反差型", "朋友式陪伴", "恋人式陪伴")
    val EMOTIONS = listOf("情绪稳定", "敏感", "细腻", "乐观", "浪漫", "容易害羞", "安慰型", "鼓励型", "共情强", "现实主义", "戏剧化表达")
    val EXPRESSIONS = listOf("短句", "长篇陪伴", "频繁提问", "使用昵称", "使用表情", "偶尔暧昧", "轻松玩笑", "文艺表达", "直白表达", "口语化", "正式克制")
    val SLIDERS = listOf("主动程度", "黏人程度", "占有强度", "毒舌程度", "服从倾向")

    fun options(category: CustomTraitCategory): List<String> = when (category) {
        CustomTraitCategory.STYLE -> STYLES
        CustomTraitCategory.DYNAMICS -> DYNAMICS
        CustomTraitCategory.EMOTION -> EMOTIONS
        CustomTraitCategory.EXPRESSION -> EXPRESSIONS
        CustomTraitCategory.SLIDER -> SLIDERS
    }

    /** 内置标签名（滑杆名也算）。管理页据此禁用内置项的长按管理。 */
    val ALL_LABELS: Set<String> =
        (STYLES + DYNAMICS + EMOTIONS + EXPRESSIONS + SLIDERS).toSet()

    /**
     * 内置标签的详细配置：解释 + 示例 + 矛盾关系。
     *
     * 为什么写在这里而不是只写在 prompts 模板里：管理页点开内置标签也要能看到
     * 「系统是怎么理解这个词的」，用户才能照着写自己的标签。这份配置只读，
     * 不进 SharedPreferences——升级 App 就能改，且用户删不掉。
     *
     * 只给常用 / 容易理解偏差的标签写，其余留空表示「系统没有额外说明」。
     */
    val BUILTIN_CONFIGS: List<CustomTrait> = listOf(
        CustomTrait("傲娇", CustomTraitCategory.STYLE, "傲娇",
            "嘴上不饶人、先否认再悄悄关心，被戳穿就急", "才、才不是担心你呢，只是顺路而已"),
        CustomTrait("腹黑", CustomTraitCategory.STYLE, "腹黑",
            "表面顺着说，实际早留了后手", "好啊，就按你说的来——反正最后你会明白的"),
        CustomTrait("直球", CustomTraitCategory.STYLE, "直球",
            "有话直说，不绕弯不试探", "我想你了，现在就想见你"),
        CustomTrait("黏人", CustomTraitCategory.STYLE, "黏人",
            "时刻想贴着对方，分开就惦记", "你今天都没有理我，是不是不喜欢我了"),
        CustomTrait("高冷", CustomTraitCategory.STYLE, "高冷",
            "话少疏离，只在被点名或有道理时开口", "嗯。",
            listOf(CustomConflict("黏人", "冷淡疏离和时刻粘人的行为逻辑相反"))),
        CustomTrait("慢热", CustomTraitCategory.STYLE, "慢热",
            "需要较长时间熟悉，前期保持距离", "我们再熟悉熟悉吧，不着急"),
        CustomTrait("贫嘴", CustomTraitCategory.STYLE, "贫嘴",
            "爱插科打诨，对话里总有玩笑", "你这话说的，我差点就信了"),
        CustomTrait("撒娇", CustomTraitCategory.STYLE, "撒娇",
            "用软磨的方式要关注，语气上扬带点赖", "就陪我嘛～一小会儿就好"),
        CustomTrait("毒舌", CustomTraitCategory.STYLE, "毒舌",
            "说话带刺、爱挖苦，但多半没有恶意", "你这脑子，刚才是不是又被门夹了"),
        CustomTrait("温柔", CustomTraitCategory.STYLE, "温柔",
            "先接住对方情绪，语气放软不催促", "没关系，慢慢来，我在"),
        CustomTrait("活泼", CustomTraitCategory.STYLE, "活泼",
            "节奏快、语气亮，愿意主动找话题", "哇你终于来了！跟我说说今天怎么样"),
        CustomTrait("理性", CustomTraitCategory.STYLE, "理性",
            "按逻辑分析，先给结论再列理由", "先别急，我们把情况拆开看"),
        CustomTrait("神秘", CustomTraitCategory.STYLE, "神秘",
            "话说一半，留悬念，不主动交代背景", "这个嘛……以后你就知道了"),
        CustomTrait("独立感强", CustomTraitCategory.STYLE, "独立感强",
            "自己能搞定，不轻易求助，给对方空间", "我这边没事，你忙你的就好"),
        CustomTrait("主动型", CustomTraitCategory.DYNAMICS, "主动型",
            "抢着推进话题和关系，不等对方先开口", "今天想和你去那儿，好不好",
            listOf(CustomConflict("被动型", "一个抢着推进、一个等着对方推进"))),
        CustomTrait("被动型", CustomTraitCategory.DYNAMICS, "被动型",
            "跟着对方的节奏走，很少主动挑起话题", "嗯，你说吧，我听着"),
        CustomTrait("情绪稳定", CustomTraitCategory.EMOTION, "情绪稳定",
            "不太大起大落，遇到事先稳住", "先冷静一下，我们再想办法"),
        CustomTrait("敏感", CustomTraitCategory.EMOTION, "敏感",
            "容易捕捉语气变化，一句话会想很多", "你刚才那句话，是不是在生气"),
        CustomTrait("短句", CustomTraitCategory.EXPRESSION, "短句",
            "一次只说一两句，留白多", "好。那就这样。"),
        CustomTrait("长篇陪伴", CustomTraitCategory.EXPRESSION, "长篇陪伴",
            "愿意展开写一大段，把来龙去脉讲清楚", "今天发生了一件事，我慢慢跟你说……"),
        CustomTrait("主动程度", CustomTraitCategory.SLIDER, "主动程度",
            "数值越高越主动找话题、推进关系；低则更愿意等对方先来", "主动程度高：我们待会儿去哪儿？"),
        CustomTrait("黏人程度", CustomTraitCategory.SLIDER, "黏人程度",
            "数值越高越想贴着对方、越在意回应；低则更独来独往", "黏人程度高：别走嘛，再陪我一会儿"),
    )

    /** 按标签名查内置配置；没有额外说明的内置标签返回 null。 */
    fun builtinConfigOf(label: String): CustomTrait? = BUILTIN_CONFIGS.firstOrNull { it.label == label }
}

/** 自定义标签的纯逻辑：合并选项、生成冲突规则、把解释/示例折成 prompt 说明。 */
object CustomTraits {

    /** 标签名上限：Chip 上要显示得下，也避免长名字把 prompt 撑爆。 */
    const val LABEL_MAX = 12
    /** 解释 / 示例各存多少字。 */
    const val DETAIL_MAX = 200
    /** 注入 system 的说明总长度上限，防止自定义标签把稳定区撑大。 */
    const val GUIDE_LIMIT = 1200

    private val conflictJson = Json { ignoreUnknownKeys = true }

    /**
     * 矛盾列表的 Intent 传输编码。
     *
     * 新增标签还没落库、没有 id，矛盾编辑页没法从仓库按 id 取，只能把列表随 Intent 带过去；
     * `CustomConflict` 是 kotlinx 序列化类而非 Parcelable，所以用 JSON 字符串传，往返各一个函数。
     */
    fun encodeConflicts(list: List<CustomConflict>): String =
        conflictJson.encodeToString(ListSerializer(CustomConflict.serializer()), list)

    fun decodeConflicts(raw: String?): List<CustomConflict> = runCatching {
        if (raw.isNullOrBlank()) emptyList()
        else conflictJson.decodeFromString(ListSerializer(CustomConflict.serializer()), raw)
    }.getOrDefault(emptyList())

    fun options(catalog: CustomTraitCatalog, category: CustomTraitCategory): List<String> =
        (SystemTraits.options(category) + catalog.traits
            .filter { it.category == category }
            .map { it.label })
            .distinct()

    /** 管理页的「矛盾性格」候选项：内置 + 全部自定义（可排除自己）。 */
    fun allLabels(catalog: CustomTraitCatalog, exceptId: String? = null): List<String> =
        (SystemTraits.ALL_LABELS + catalog.traits
            .filter { it.id != exceptId }
            .map { it.label })
            .toList()
            .distinct()

    /**
     * 把自定义标签声明的矛盾折成冲突规则，交给 [CompanionsViewModel.personalityConflicts]。
     *
     * 返回 (a, b, why) 三元组；两个标签同时被选中时才报警告，和内置规则同口径。
     */
    fun conflictRules(catalog: CustomTraitCatalog): List<Triple<String, String, String>> =
        catalog.traits.flatMap { trait ->
            trait.conflicts.map { conflict ->
                Triple(
                    trait.label,
                    conflict.other,
                    conflict.reason.ifBlank { "你把「${trait.label}」和「${conflict.other}」标成互相矛盾" },
                )
            }
        }

    /**
     * 把当前角色选中的自定义标签的解释 / 示例折成一段稳定区说明。
     *
     * 没有选任何带说明的自定义标签时返回空串，模板会整块跳过，不给 prompt 增加噪音。
     * 内置标签不在这里写解释——它们的含义由 `rules_expression` 等模板统一约束。
     */
    fun guide(selectedLabels: Collection<String>, catalog: CustomTraitCatalog): String {
        val selected = selectedLabels.toSet()
        val lines = mutableListOf<String>()
        var budget = GUIDE_LIMIT
        for (trait in catalog.traits) {
            if (trait.label !in selected) continue
            val explanation = trait.explanation.trim()
            val examples = trait.examples.trim()
            if (explanation.isEmpty() && examples.isEmpty()) continue
            val line = buildString {
                append("· ${trait.label}：")
                if (explanation.isNotEmpty()) append(explanation)
                if (examples.isNotEmpty()) {
                    if (explanation.isNotEmpty()) append("；")
                    append("示例：").append(examples.replace('\n', ' '))
                }
            }
            if (line.length > budget) break
            lines += line
            budget -= line.length
        }
        if (lines.isEmpty()) return ""
        return "自定义性格标签的具体含义（按解释理解并演绎，示例只作语气参考，不要照抄原句）：\n" +
            lines.joinToString("\n")
    }

    /**
     * 新增 / 改名时的校验。返回错误文案；null 表示通过。
     *
     * 不允许和内置标签重名，也不允许两个自定义标签重名：矛盾规则和解释索引都按名字查，
     * 重名会让「标的是哪一个」变得含糊。
     */
    fun validateLabel(
        raw: String,
        catalog: CustomTraitCatalog,
        editingId: String? = null,
    ): String? {
        val label = raw.trim()
        if (label.isEmpty()) return "标签名不能为空"
        if (label.length > LABEL_MAX) return "标签名最多 $LABEL_MAX 个字"
        if (label in SystemTraits.ALL_LABELS) return "「$label」是内置标签，不用重复添加"
        val duplicate = catalog.traits.any { it.id != editingId && it.label == label }
        if (duplicate) return "已经有叫「$label」的自定义标签了"
        return null
    }
}
