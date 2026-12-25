package com.rabbitc.aicompanion.core.intent

/**
 * 用户意图评价层：把「关键词命中」升级为「指向性 + 优先级」的语义判断。
 *
 * 背景：关系降格（[com.rabbitc.aicompanion.core.relation.RelationEscalation]）与情绪评价
 * （[com.rabbitc.aicompanion.core.mood.Appraisal]）原先各自维护一份关键词表，导致三类误判：
 * 「我和前女友分手了」被当成结束关系、三句「对不起」凑够计数就自动哄好、沉默期连发的主动
 * 靠近被当作空气。这里把两处共用的判定收成一份纯函数，不碰 Android、不落库、不额外调 API，
 * 方便单测钉死边界；桌面端 `cli/src/intent.rs` 对齐同一套规则。
 */
object IntentAppraisal {

    /** 用户意图：结束关系 / 明确伤害 / 强修复 / 主动靠近 / 无明确意图。 */
    enum class Intent { BREAKUP, HURTFUL, REPAIR, APPROACH, NEUTRAL }

    /** 话语指向：当前对话关系 / 第三人称或转述 / 引用。 */
    enum class Target { SELF, THIRD_PARTY, QUOTED }

    /** 强度：强信号可单独触发状态变化，弱信号需要累积与去重。 */
    enum class Strength { STRONG, WEAK }

    /** 主动靠近的内容类别，用于「内容多样性」判定与去重折叠。 */
    enum class Category { APOLOGY, EXPLAIN, CARE, SHARE, NONE }

    /** 单条意图判定结果。[reason] 只进测试与日志，绝不进 prompt。 */
    data class IntentVerdict(
        val intent: Intent,
        val target: Target,
        val strength: Strength,
        val category: Category,
        val reason: String,
    )

    /** 近期表态窗口上限：不超过 10 分钟，避免几小时前一句气话长期放行降格。 */
    const val RECENT_WINDOW_MS = 10L * 60 * 1000

    /** 近期表态最多回看的用户消息条数。 */
    const val RECENT_MAX = 5

    /** 有效主动回合的最小时间间隔：更密的连发折叠为一回合，防止刷屏绕过。 */
    const val MIN_ROUND_GAP_MS = 60L * 1000

    /** 强修复生效所需的最小沉默时长：防止零间隔机械放行。 */
    const val MIN_REPAIR_AFTER_SILENCE_MS = 60L * 1000

    /** 相关评价理由的受控前缀，供 [com.rabbitc.aicompanion.core.mood.MoodDynamics] 从事件流推导修复证据。 */
    const val EVIDENCE_PREFIX = "[INTENT:"

    // ---- 词表 ----

    /** 明确结束当前关系的说法。仅在 Target.SELF 时生效。 */
    private val BREAKUP = listOf(
        Regex("分手|绝交|分开吧|不想做朋友|不当朋友|别联系了|以后当陌生人|当仇人|拉黑你|把你拉黑|删除好友|删了你"),
        Regex("我们算了|就这么算了|到此为止|再也不见|离我远点"),
    )

    /** 纯辱骂/伤害词：即使指向第三人称，也允许判为 HURTFUL。 */
    private val HURTFUL_INSULT = listOf(
        Regex("傻[逼叉]|蠢货|烦死|怎么这么烦|真烦|好烦|滚开|闭嘴|讨厌你|不要你了|不在乎你|随你便"),
        Regex("你根本|你就是个|谁理你|别烦我|关你什么事"),
    )

    /** 道歉词：光秃秃的道歉只算弱靠近，不能单独解锁沉默。 */
    private val APOLOGY = Regex("对不起|抱歉|我错了|原谅我|别生气|别不理我|不要不理我|我哄你|我来哄你|我们和好吧")

    /** 实质道歉标记：说明「错在哪 / 以后怎么办」，与道歉词共现才构成强修复。 */
    private val SUBSTANTIVE = Regex("不该|以后|刚才|因为|我明白|当时|我没想到|下次不会|不是故意")

    /** 解释类主动靠近。 */
    private val EXPLAIN = Regex("因为|当时|其实|不是|我以为|解释|我没想|我不是故意")

    /** 关心类主动靠近。注意「怎么了」不再是强安抚，只算 CARE 弱信号。 */
    private val CARE = Regex("我担心你|我很在意你|我还在乎你|你还好吗|吃饭|休息|注意身体|还生气吗|怎么了")

    /** 第三人称 / 转述 / 既往叙述标记。 */
    private val THIRD_PARTY = Regex(
        "前女友|前男友|前任|我兄弟|我朋友|我闺蜜|我同事|我爸妈|我家人|他|她|他们|别人|听说|当年|以前|上次|有人|某人",
    )

    /** 强指向当前关系的词：能覆盖同句出现的弱第三人称词。 */
    private val SELF_STRONG = Regex("我们|咱俩|和你|跟你|与你|拉黑你|把你拉黑|别再找我|对你")

    /** 「我 + 第三人称对象」结构：恒定视为第三方事件，即便后半句出现「我们」。 */
    private val MY_THIRD_PARTY = Regex("我(和|跟|与|的)?(前女友|前男友|前任|兄弟|朋友|闺蜜|同事|他|她|他们|别人|家人)")

    /** 引号包裹视为引用，不作为用户表态。 */
    private val QUOTED = Regex("^[\"「『'‘].*[\"」』'’]$")

    /** 引号 + 元叙述（「这句话我说过」）整段视为引用转述。 */
    private val META_QUOTE = Regex("这句话|那句话|说过|原文是|引用")

    /** 纯表情 / 单字敷衍 / 标点：不构成主动靠近。 */
    private val NO_SUBSTANCE = Regex("^[\\s\\p{P}\\p{So}嗯哦啊好呀吧。！？、，…~]+$")

    // ---- 主入口 ----

    /**
     * 评价整段用户输入：按句拆分后取最高优先级意图。
     *
     * 逐句而非整句评价，是为了避免「我和前女友分手了，我们别联系了」被前一句的
     * 第三人称冲淡；同时也保证「对不起，但你怎么这么烦」在同一句内按优先级判伤害。
     *
     * @param text 用户原始输入
     * @return 意图判定；空白输入一律 [Intent.NEUTRAL]
     */
    fun evaluate(text: String): IntentVerdict {
        // 先归一化再剥离引号内片段，避免「「我们分手吧」这句话我说过」被当成表态。
        val unified = normalize(text)
        val normalized = unified.replace(Regex("\"[^\"]*\""), " ").trim()
        if (normalized.isBlank() || (unified.contains('"') && META_QUOTE.containsMatchIn(normalized))) {
            return neutral("引用或空输入")
        }
        // 整段先判强修复与明确伤害：「我错了，刚才不该那样说」跨逗号才构成有内容的道歉。
        val whole = evaluateSentence(normalized)
        if (whole.intent == Intent.REPAIR || whole.intent == Intent.HURTFUL) return whole
        val sentences = normalized.split(Regex("(?<=[。！？；!?;\\n])"))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .flatMap { part ->
                // 逗号连接的并列分句单独判，避免「我和前女友分手了，我们别联系了」被前句带偏。
                if (part.contains(',') || part.contains('，')) part.split(Regex("[,，]")).map { it.trim() }.filter { it.isNotEmpty() } else listOf(part)
            }
        if (sentences.isEmpty()) return neutral("空输入")
        return sentences.map { evaluateSentence(it) }.maxWithOrNull(RANK) ?: neutral("空输入")
    }

    /**
     * 判断近期用户消息中是否有明确结束关系的表态。
     *
     * 同时受条数（[RECENT_MAX]）与时长（[RECENT_WINDOW_MS]）约束，[now] 之后的消息不计入。
     *
     * @param recentUserTexts 近期用户消息（按时间升序，元素为文本与时间戳）
     * @param now 当前时间戳
     * @return 窗口内是否存在 [Intent.BREAKUP]
     */
    fun recentHasBreakup(recentUserTexts: List<Pair<String, Long>>, now: Long): Boolean =
        recentUserTexts.takeLast(RECENT_MAX).any { (text, at) ->
            at in (now - RECENT_WINDOW_MS)..now && evaluate(text).intent == Intent.BREAKUP
        }

    // ---- 确定性种子扰动 ----

    /**
     * 由种子生成稳定的 0..1 扰动值（FNV-1a 64 位取低 48 位）。
     *
     * 用哈希代替真随机：同一段沉默 + 同一角色 + 同一串输入必得同一结果，单测可钉死、
     * 双端可对齐；但用户无法靠「发满 N 条 + 隔 M 分钟」的固定配方稳定解锁。
     * Kotlin `Long` 乘法溢出与 Rust `wrapping_mul` 等价，故与 `cli/src/intent.rs::jitter` 同值。
     *
     * @param seed 种子串，建议由角色 id、沉默开始时间、轮次与输入拼接
     * @return 0.0..1.0 的确定性扰动
     */
    fun jitter(seed: String): Double {
        var hash = 0xcbf29ce484222325UL.toLong()
        for (byte in seed.toByteArray(Charsets.UTF_8)) {
            hash = (hash xor (byte.toLong() and 0xffL)) * 0x100000001b3L
        }
        val low48 = hash and 0x0000_FFFF_FFFF_FFFFL
        return low48.toDouble() / 0x0000_FFFF_FFFF_FFFFL.toDouble()
    }

    // ---- 归一化与拆句 ----

    /** 统一引号与首尾空白；全角句读保留，供后续按句拆分。 */
    private fun normalize(text: String): String = text
        .replace('「', '"').replace('」', '"').replace('『', '"').replace('』', '"')
        .replace('“', '"').replace('”', '"').replace('‘', '\'').replace('’', '\'')
        .trim()

    // ---- 指向性判定 ----

    /** 判断这句话是说给「当前角色」听的，还是在讲第三个人的事。 */
    private fun targetOf(sentence: String): Target {
        if (QUOTED.containsMatchIn(sentence)) return Target.QUOTED
        if (MY_THIRD_PARTY.containsMatchIn(sentence)) return Target.THIRD_PARTY
        val hasSelf = SELF_STRONG.containsMatchIn(sentence) || sentence.contains("你") || sentence.contains("我")
        val hasThird = THIRD_PARTY.containsMatchIn(sentence)
        // 默认视作对当前角色说话；只有明确出现第三人称且无自指时才判第三方。
        return if (hasThird && !hasSelf) Target.THIRD_PARTY else Target.SELF
    }

    // ---- 意图裁决 ----

    /** 单句裁决，固定优先级与出现顺序无关。 */
    private fun evaluateSentence(sentence: String): IntentVerdict {
        val target = targetOf(sentence)
        if (target == Target.QUOTED) return verdict(Intent.NEUTRAL, target, Category.NONE, "引用")
        val insult = HURTFUL_INSULT.any { it.containsMatchIn(sentence) }
        if (insult) return verdict(Intent.HURTFUL, target, Category.NONE, "明确伤害")

        // 第三人称只认纯辱骂，提到「分手 / 绝交 / 拉黑」不牵连当前关系。
        if (target != Target.SELF) return neutral("第三人称或转述")

        if (BREAKUP.any { it.containsMatchIn(sentence) }) {
            return verdict(Intent.BREAKUP, target, Strength.STRONG, Category.NONE, "明确结束当前关系")
        }
        val apologetic = APOLOGY.containsMatchIn(sentence)
        val category = categoryOf(sentence, apologetic)
        val substantive = sentence.length >= 10 || SUBSTANTIVE.containsMatchIn(sentence)
        if (apologetic && substantive) {
            return verdict(Intent.REPAIR, target, Strength.STRONG, Category.APOLOGY, "有内容的道歉")
        }
        if (NO_SUBSTANCE.containsMatchIn(sentence)) return neutral("无实质内容")
        val hasDialogueMark = SELF_STRONG.containsMatchIn(sentence) || sentence.contains("你") ||
            sentence.contains("我") || category != Category.SHARE
        if (!hasDialogueMark) return neutral("无对话指向的普通闲聊")
        return verdict(Intent.APPROACH, target, Strength.WEAK, category, "主动靠近")
    }

    /** 归类主动靠近的内容，用于累积修复的多样性判定。 */
    private fun categoryOf(sentence: String, apologetic: Boolean): Category = when {
        apologetic -> Category.APOLOGY
        EXPLAIN.containsMatchIn(sentence) -> Category.EXPLAIN
        CARE.containsMatchIn(sentence) -> Category.CARE
        else -> Category.SHARE
    }

    private fun verdict(
        intent: Intent,
        target: Target,
        category: Category,
        reason: String,
    ): IntentVerdict = IntentVerdict(intent, target, Strength.WEAK, category, reason)

    private fun verdict(
        intent: Intent,
        target: Target,
        strength: Strength,
        category: Category,
        reason: String,
    ): IntentVerdict = IntentVerdict(intent, target, strength, category, reason)

    private fun neutral(reason: String): IntentVerdict =
        IntentVerdict(Intent.NEUTRAL, Target.THIRD_PARTY, Strength.WEAK, Category.NONE, reason)

    /** 意图优先级：伤害 > 结束关系 > 强修复 > 主动靠近 > 中性。 */
    private val RANK = compareBy<IntentVerdict> {
        when (it.intent) {
            Intent.HURTFUL -> 4
            Intent.BREAKUP -> 3
            Intent.REPAIR -> 2
            Intent.APPROACH -> 1
            Intent.NEUTRAL -> 0
        }
    }
}
