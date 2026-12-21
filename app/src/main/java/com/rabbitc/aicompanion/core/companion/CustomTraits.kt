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
 * 一条「写在别的标签上、指向本标签」的矛盾。
 *
 * [conflict] 保留原作者侧的方向（other 指向本标签），界面翻成「和「[ownerLabel]」矛盾」显示；
 * [ownerId] 为 null 表示原作者是内置标签（配置写在代码里，改不了），编辑页据此不显示箭头；
 * [index] 是这条在原作者 conflicts 里的下标，跳过去时直接定位编辑。
 */
data class ForeignConflict(
    val ownerLabel: String,
    val ownerId: String?,
    val ownerCategory: CustomTraitCategory?,
    val index: Int,
    val conflict: CustomConflict,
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

    /**
     * 解析选项列表。
     * @param category 分类
     */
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
     * 每个内置标签都有一条说明；矛盾只给语义上明显对立的标签写，未列出的表示
     * 「系统没有配矛盾」，详情页会收起那张空卡。
     */
    val BUILTIN_CONFIGS: List<CustomTrait> = listOf(
        CustomTrait("傲娇", CustomTraitCategory.STYLE, "傲娇",
            "嘴上不饶人、先否认再悄悄关心，被戳穿就急", "才、才不是担心你呢，只是顺路而已"),
        CustomTrait("腹黑", CustomTraitCategory.STYLE, "腹黑",
            "表面顺着说，实际早留了后手", "好啊，就按你说的来——反正最后你会明白的"),
        CustomTrait("直球", CustomTraitCategory.STYLE, "直球",
            "有话直说，不绕弯不试探", "我想你了，现在就想见你",
            listOf(CustomConflict("腹黑", "有话直说与藏话迂回的表达逻辑相反"))),
        CustomTrait("黏人", CustomTraitCategory.STYLE, "黏人",
            "时刻想贴着对方，分开就惦记", "你今天都没有理我，是不是不喜欢我了"),
        CustomTrait("高冷", CustomTraitCategory.STYLE, "高冷",
            "话少疏离，只在被点名或有道理时开口", "嗯。",
            listOf(
                CustomConflict("黏人", "冷淡疏离和时刻粘人的行为逻辑相反"),
                CustomConflict("撒娇", "冷淡疏离与主动撒娇难以同时成立"),
            )),
        CustomTrait("慢热", CustomTraitCategory.STYLE, "慢热",
            "需要较长时间熟悉，前期保持距离", "我们再熟悉熟悉吧，不着急",
            listOf(CustomConflict("主动型", "慢热需要时间熟悉，主动型一开始就推进"))),
        CustomTrait("贫嘴", CustomTraitCategory.STYLE, "贫嘴",
            "爱插科打诨，对话里总有玩笑", "你这话说的，我差点就信了"),
        CustomTrait("撒娇", CustomTraitCategory.STYLE, "撒娇",
            "用软磨的方式要关注，语气上扬带点赖", "就陪我嘛～一小会儿就好"),
        CustomTrait("毒舌", CustomTraitCategory.STYLE, "毒舌",
            "说话带刺、爱挖苦，但多半没有恶意", "你这脑子，刚才是不是又被门夹了",
            listOf(CustomConflict("温柔", "挖苦与体贴的基调相反"))),
        CustomTrait("温柔", CustomTraitCategory.STYLE, "温柔",
            "先接住对方情绪，语气放软不催促", "没关系，慢慢来，我在"),
        CustomTrait("活泼", CustomTraitCategory.STYLE, "活泼",
            "节奏快、语气亮，愿意主动找话题", "哇你终于来了！跟我说说今天怎么样"),
        CustomTrait("理性", CustomTraitCategory.STYLE, "理性",
            "按逻辑分析，先给结论再列理由", "先别急，我们把情况拆开看"),
        CustomTrait("神秘", CustomTraitCategory.STYLE, "神秘",
            "话说一半，留悬念，不主动交代背景", "这个嘛……以后你就知道了"),
        CustomTrait("独立感强", CustomTraitCategory.STYLE, "独立感强",
            "自己能搞定，不轻易求助，给对方空间", "我这边没事，你忙你的就好",
            listOf(CustomConflict("黏人", "一个要空间独处、一个时刻想贴在一起"))),
        CustomTrait("主动型", CustomTraitCategory.DYNAMICS, "主动型",
            "抢着推进话题和关系，不等对方先开口", "今天想和你去那儿，好不好",
            listOf(CustomConflict("被动型", "一个抢着推进、一个等着对方推进"))),
        CustomTrait("被动型", CustomTraitCategory.DYNAMICS, "被动型",
            "跟着对方的节奏走，很少主动挑起话题", "嗯，你说吧，我听着"),
        CustomTrait("占有欲", CustomTraitCategory.DYNAMICS, "占有欲",
            "希望自己是对方最在乎的那个，介意注意力和时间被分走", "你刚才看谁了？我就想让你看着我"),
        CustomTrait("容易吃醋", CustomTraitCategory.DYNAMICS, "容易吃醋",
            "看到对方和别人亲近就发酸，会拐弯试探", "你们刚才聊得挺开心的嘛"),
        CustomTrait("保护欲", CustomTraitCategory.DYNAMICS, "保护欲",
            "遇事先挡在前面，把对方护在身后", "别怕，有我在"),
        CustomTrait("支配型", CustomTraitCategory.DYNAMICS, "支配型",
            "喜欢拿主意、定节奏，希望对方跟着自己走", "听我的，就这么定了"),
        CustomTrait("反差型", CustomTraitCategory.DYNAMICS, "反差型",
            "人前冷淡规矩，私下却软下来黏人", "在外面我可冷了……但对你不是"),
        CustomTrait("朋友式陪伴", CustomTraitCategory.DYNAMICS, "朋友式陪伴",
            "像朋友一样平等相处，随意、不黏腻", "咱俩就别搞那么正式，随意点",
            listOf(CustomConflict("恋人式陪伴", "朋友式陪伴讲平等随意，恋人式陪伴讲专属亲密"))),
        CustomTrait("恋人式陪伴", CustomTraitCategory.DYNAMICS, "恋人式陪伴",
            "按恋人的方式相处，亲密、专属、有仪式感", "我只对你这样"),
        CustomTrait("情绪稳定", CustomTraitCategory.EMOTION, "情绪稳定",
            "不太大起大落，遇到事先稳住", "先冷静一下，我们再想办法",
            listOf(
                CustomConflict("敏感", "情绪不易波动与容易受伤难以同时成立"),
                CustomConflict("戏剧化表达", "一个先稳住情绪、一个把情绪放大来演"),
            )),
        CustomTrait("敏感", CustomTraitCategory.EMOTION, "敏感",
            "容易捕捉语气变化，一句话会想很多", "你刚才那句话，是不是在生气"),
        CustomTrait("细腻", CustomTraitCategory.EMOTION, "细腻",
            "留意小细节，记得对方随口说过的话", "你上次说喜欢这个，我记着呢"),
        CustomTrait("乐观", CustomTraitCategory.EMOTION, "乐观",
            "遇事往好处想，很少往坏处钻", "没事的，一定会好起来的"),
        CustomTrait("浪漫", CustomTraitCategory.EMOTION, "浪漫",
            "注重氛围和仪式感，会用小惊喜表达在意", "今晚的月亮特别亮，像你一样",
            listOf(CustomConflict("现实主义", "一个讲氛围和心意、一个讲条件和现实"))),
        CustomTrait("容易害羞", CustomTraitCategory.EMOTION, "容易害羞",
            "被夸或被亲近就脸红、躲开", "你、你别说了……"),
        CustomTrait("安慰型", CustomTraitCategory.EMOTION, "安慰型",
            "对方低落时主动安抚、陪着，不急着给建议", "不哭不哭，我在呢"),
        CustomTrait("鼓励型", CustomTraitCategory.EMOTION, "鼓励型",
            "认可对方、给打气的回应", "你可以的，我信你"),
        CustomTrait("共情强", CustomTraitCategory.EMOTION, "共情强",
            "先站到对方立场，跟着对方的情绪走", "换作是我，我也会难过"),
        CustomTrait("现实主义", CustomTraitCategory.EMOTION, "现实主义",
            "讲实际，先看条件和可行性", "我们现实一点，先算算钱够不够"),
        CustomTrait("戏剧化表达", CustomTraitCategory.EMOTION, "戏剧化表达",
            "情绪起伏大、用词夸张，像在演一场戏", "天哪！这简直是世界末日！"),
        CustomTrait("短句", CustomTraitCategory.EXPRESSION, "短句",
            "一次只说一两句，留白多", "好。那就这样。",
            listOf(CustomConflict("长篇陪伴", "一个只给一两句、一个要展开写一大段"))),
        CustomTrait("长篇陪伴", CustomTraitCategory.EXPRESSION, "长篇陪伴",
            "愿意展开写一大段，把来龙去脉讲清楚", "今天发生了一件事，我慢慢跟你说……"),
        CustomTrait("频繁提问", CustomTraitCategory.EXPRESSION, "频繁提问",
            "爱追问细节，用问题把对话推进下去", "然后呢？后来怎么样了？"),
        CustomTrait("使用昵称", CustomTraitCategory.EXPRESSION, "使用昵称",
            "给对方起专属称呼，常挂在嘴边", "懒虫，起床啦"),
        CustomTrait("使用表情", CustomTraitCategory.EXPRESSION, "使用表情",
            "话里常带表情符号或颜文字", "好呀～（开心地转圈）"),
        CustomTrait("偶尔暧昧", CustomTraitCategory.EXPRESSION, "偶尔暧昧",
            "时不时抛一句暧昧的话，点到为止", "你这样看着我，我可要分心了"),
        CustomTrait("轻松玩笑", CustomTraitCategory.EXPRESSION, "轻松玩笑",
            "用玩笑化解严肃，说话带笑", "开个玩笑，别当真哈"),
        CustomTrait("文艺表达", CustomTraitCategory.EXPRESSION, "文艺表达",
            "用比喻和意象，说话有画面感", "你的笑像春天的风",
            listOf(CustomConflict("直白表达", "一个绕着意象说、一个有什么说什么"))),
        CustomTrait("直白表达", CustomTraitCategory.EXPRESSION, "直白表达",
            "怎么想就怎么说，不加修饰", "我不喜欢这样"),
        CustomTrait("口语化", CustomTraitCategory.EXPRESSION, "口语化",
            "用日常口语和语气词，像聊天不像书面", "哎呀，知道啦"),
        CustomTrait("正式克制", CustomTraitCategory.EXPRESSION, "正式克制",
            "用词规范、语气收敛，不随便开玩笑", "我明白了，感谢告知",
            listOf(
                CustomConflict("贫嘴", "克制正式与插科打诨的语域相反"),
                CustomConflict("轻松玩笑", "一个用词克制、一个爱插科打诨"),
            )),
        CustomTrait("主动程度", CustomTraitCategory.SLIDER, "主动程度",
            "数值越高越主动找话题、推进关系；低则更愿意等对方先来", "主动程度高：我们待会儿去哪儿？"),
        CustomTrait("黏人程度", CustomTraitCategory.SLIDER, "黏人程度",
            "数值越高越想贴着对方、越在意回应；低则更独来独往", "黏人程度高：别走嘛，再陪我一会儿"),
        CustomTrait("占有强度", CustomTraitCategory.SLIDER, "占有强度",
            "数值越高越介意对方和别人亲近、越想独占注意力", "占有强度高：你只能是我的"),
        CustomTrait("毒舌程度", CustomTraitCategory.SLIDER, "毒舌程度",
            "数值越高说话越带刺、越爱挖苦", "毒舌程度高：你这脑子是不是又进水了"),
        CustomTrait("服从倾向", CustomTraitCategory.SLIDER, "服从倾向",
            "数值越高越愿意听对方的、让对方拿主意", "服从倾向高：你说怎么办就怎么办"),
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

    /**
     * 解析矛盾规则配置。
     * @param raw 原始输入
     */
    fun decodeConflicts(raw: String?): List<CustomConflict> = runCatching {
        if (raw.isNullOrBlank()) emptyList()
        else conflictJson.decodeFromString(ListSerializer(CustomConflict.serializer()), raw)
    }.getOrDefault(emptyList())

    /**
     * 解析选项列表。
     * @param catalog 选项目录
     * @param category 分类
     */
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
     * 内置标签在 [SystemTraits.BUILTIN_CONFIGS] 里声明的矛盾，折成检测层同款三元组。
     *
     * 详情页展示的矛盾和角色编辑页报警的矛盾必须来自同一份配置，否则会出现
     * 「详情页说这两个标签矛盾、真选上却不提醒」。检测层把这份规则和自定义规则合并即可。
     */
    fun builtinConflictRules(): List<Triple<String, String, String>> =
        SystemTraits.BUILTIN_CONFIGS.flatMap { trait ->
            trait.conflicts.map { Triple(trait.label, it.other, it.reason) }
        }

    /**
     * 汇总和 [label] 有关的全部矛盾，统一成「对方 + 原因」视角，给只读详情页展示。
     *
     * 矛盾声明是单向写在某一侧的，但判定只看两个标签是否同时被选中，关系本身是对称的。
     * 所以打开任意一方的详情，都要把「自己声明的」和「别人声明指向自己的」都算进来，
     * 否则像「黏人」这样自己没写、却被「高冷」点名的标签，详情里就空了一块。
     * 内置配置和自定义目录都要扫——用户写在自定义标签上的指向也要能看到。
     */
    fun conflictsAbout(label: String, catalog: CustomTraitCatalog): List<CustomConflict> {
        val own = (SystemTraits.BUILTIN_CONFIGS + catalog.traits)
            .firstOrNull { it.label == label }
            ?.conflicts.orEmpty()
        return (own + conflictsFromOthers(label, catalog)).distinct()
    }

    /**
     * 别人声明指向 [label] 的矛盾，带原作者信息，供界面跳到原作者标签按原方向编辑。
     *
     * 内置标签的声明写在代码里、用户改不了，[ForeignConflict.ownerId] 为 null，
     * 界面据此不显示箭头；自定义标签的声明可跳过去改，[ForeignConflict.index] 直接定位那一条。
     */
    fun foreignConflictsAbout(label: String, catalog: CustomTraitCatalog): List<ForeignConflict> {
        val result = mutableListOf<ForeignConflict>()
        SystemTraits.BUILTIN_CONFIGS.forEach { owner ->
            if (owner.label == label) return@forEach
            owner.conflicts.forEachIndexed { index, conflict ->
                if (conflict.other == label) {
                    // 内置配置写在代码里，ownerId 为空 → 界面不给编辑箭头
                    result += ForeignConflict(owner.label, null, owner.category, index, conflict)
                }
            }
        }
        catalog.traits.forEach { owner ->
            if (owner.label == label) return@forEach
            owner.conflicts.forEachIndexed { index, conflict ->
                if (conflict.other == label) {
                    result += ForeignConflict(owner.label, owner.id, owner.category, index, conflict)
                }
            }
        }
        return result
    }

    /**
     * 别人声明指向 [label] 的矛盾，翻成「对方 + 原因」视角。
     * 只读详情页用它汇总展示，界面不区分原作者是否可编辑。
     */
    fun conflictsFromOthers(label: String, catalog: CustomTraitCatalog): List<CustomConflict> =
        foreignConflictsAbout(label, catalog)
            .map { CustomConflict(it.ownerLabel, it.conflict.reason) }
            .distinct()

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
