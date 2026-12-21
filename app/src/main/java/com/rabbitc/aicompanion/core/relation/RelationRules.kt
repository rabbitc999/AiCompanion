package com.rabbitc.aicompanion.core.relation

import com.rabbitc.aicompanion.core.mood.MoodDirective
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * AI 对自己关系的一次「表态」。
 *
 * 模型在回复末尾用哨兵行声明（见 [RelationDirective.SENTINEL]），客户端解析后决定要不要落库。
 * 核心思路：**AI 不许在正文里写「我决定跟你做情侣」**，
 * 否则会被当成普通台词存进历史，变成自我强化的胡话。
 */
data class RelationDirective(
    /**
     * 目标关系类型；null 表示这次不改类型，只调好感度。
     */
    val kind: RelationKind? = null,
    /** 好感度增量，已被 [RelationCodec.sanitizeDelta] 夹过。 */
    val delta: Int = 0,
    /** 改类型的理由（一句话）。留空说明模型只是想改称谓没说清楚，会被拒绝。 */
    val reason: String = "",
) {
    val isEmpty: Boolean get() = kind == null && delta == 0

    companion object {
        /**
         * 哨兵格式：
         * ```
         * <<REL:kind=BRO,delta=3,reason=你刚才那句话挺够意思>>
         * ```
         * 用哨兵而不是 `response_format`：中转站不一定支持 JSON 模式，
         * 而正文里的普通文本绝不能因为解析失败就丢掉。
         */
        const val SENTINEL = "<<REL:"
        private val PATTERN = Regex("""<<REL:\s*(.*?)\s*>>""")

        /**
         * 模型手滑写进正文的 JSON 形态：`relation:` 或 `relation：` 后跟（可跨行的）JSON 对象，
         * 可能被 ``` 围栏包住，也可能没有。正常协议里 relation 是 JSON 对象的字段、不会出现在
         * 正文，但中转站不支持 JSON Output / 模型没看懂 rules_json 时，会把它塞进 text：
         * ```
         * relation:
         * {"kind":"LOVER","delta":5,"reason":"..."}
         * ```
         * 这类残留在气泡里就是事故，必须连同旧哨兵一起剥掉。
         */
        private val JSON_LEAK = Regex(
            """(?m)^\s*`{0,3}(?:json)?\s*relation\s*[:：]\s*(\{[\s\S]*?\})\s*`{0,3}\s*$""",
            RegexOption.IGNORE_CASE,
        )
        private val json = Json { ignoreUnknownKeys = true; isLenient = true }

        /**
         * 从模型回复里**剥离**哨兵，返回（正文, 指令）。
         *
         * 无论指令是否合法，协议残留都必须从正文里删掉——它出现在气泡里用户看到就是事故。
         */
        fun parseAndStrip(reply: String): Pair<String, RelationDirective?> {
            // 顺手剥掉情绪哨兵和连发分隔符：所有历史调用点都走这里，
            // 新协议才不会因为漏改某个页面而出现在气泡里。
            var cleaned = MoodDirective.stripAll(reply)

            // 先认旧哨兵
            PATTERN.find(cleaned)?.let { match ->
                val body = cleaned.replace(match.value, "").trimEnd()
                return body to parse(match.groupValues[1])
            }

            // 再认正文里手滑写出的 `relation:` + JSON。可能一段里有多处，全剥。
            var leaked: RelationDirective? = null
            JSON_LEAK.findAll(cleaned).toList().asReversed().forEach { match ->
                if (leaked == null) leaked = parseJsonDirective(match.groupValues[1])
                cleaned = cleaned.removeRange(match.range)
            }
            if (leaked != null) return cleaned.trimEnd() to leaked

            return cleaned to null
        }

        /** 解析正文残留 JSON 的 relation 指令；口径与 ChatReply.JsonRelation.toDirective 一致。 */
        private fun parseJsonDirective(raw: String): RelationDirective? {
            val obj = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return null
            val kindRaw = obj["kind"]?.runCatching { jsonPrimitive.content }?.getOrNull()?.trim().orEmpty()
            val kind = if (kindRaw.isBlank()) {
                null
            } else {
                RelationKind.entries.firstOrNull { it.name.equals(kindRaw, true) }
                    ?: RelationKind.entries.firstOrNull { it.label == kindRaw }
            }
            val delta = obj["delta"]?.runCatching { jsonPrimitive.content }?.getOrNull()?.toIntOrNull()
            val reason = obj["reason"]?.runCatching { jsonPrimitive.content }?.getOrNull().orEmpty().take(60)
            val d = RelationDirective(kind, RelationCodec.sanitizeDelta(delta), reason)
            return if (d.isEmpty) null else d
        }

        /**
         * 解析。
         * @param raw 原始输入
         */
        private fun parse(raw: String): RelationDirective? {
            if (raw.isBlank()) return null
            val fields = raw.split(",")
                .mapNotNull { part ->
                    val i = part.indexOf('=')
                    if (i <= 0) null else part.substring(0, i).trim() to part.substring(i + 1).trim()
                }
                .toMap()

            val kindRaw = fields["kind"].orEmpty()
            val kind = if (kindRaw.isBlank()) {
                null
            } else {
                RelationKind.entries.firstOrNull { it.name.equals(kindRaw, true) }
                    ?: RelationKind.entries.firstOrNull { it.label == kindRaw }
            }
            val delta = RelationCodec.sanitizeDelta(fields["delta"]?.toIntOrNull())
            val reason = fields["reason"].orEmpty().take(60)
            val d = RelationDirective(kind, delta, reason)
            return if (d.isEmpty) null else d
        }
    }
}

/**
 * 「AI 能不能改自己的关系」这一刀的落点。
 *
 * 用户给了两条互相拉扯的诉求：
 * - 「机器人可以修改自己的关系阶段和关系定义」——希望关系是活的；
 * - 「用户可以设置不能修改」——担心被 AI 单方面改成情侣。
 *
 * 所以做成一个**用户可控的开关**（[locked] = 用户锁住了关系），而不是一刀砍掉模型的能力：
 * 没锁时 AI 可以表态，锁上后 AI 的指令被直接丢弃，正文里的哨兵照样剥掉。
 *
 * 另外无论锁没锁，都有两条硬约束：
 * 1. **好感度增量被夹在 ±[Affinity.AI_MAX_STEP]**，允许突然升温 / 急转直下，但不能一轮到顶；
 * 2. **改类型必须给理由**。
 *
 * 注意：**不再有好感度门槛**。以前闺蜜→情侣要好感度 ≥60，导致用户明说「不想只做闺蜜、
 * 我们在一起吧」时也改不了。现在是否「关系成熟、用户真的做了承诺」交给模型按 prompt
 * 的软约束判断（见 [RelationCodec.directiveInstruction]），代码只认「给了理由」。
 */
data class RelationPolicy(
    /** 用户锁住关系：AI 改不了类型也改不了数值。 */
    val locked: Boolean = false,
    /** 允许 AI 自己改关系类型（用户没锁的前提下）。 */
    val allowKindChange: Boolean = true,
) {
    companion object {
        const val KEY_LOCKED = "relationLocked"
    }
}

object RelationRules {

    /** 情绪上头降格前要连续几轮负向才真的改类型（隐藏冷静期）。 */
    const val COOLDOWN_TURNS = 2

    /**
     * 关系类型之间是否允许一步跳。
     *
     * 现在**只拦「类型和当前完全一样」**：只要给了理由，任何类型之间都可以直接改。
     * 用户说「我不想只和你做闺蜜、我们在一起吧」时，不会因为好感度没到 60 就被卡住。
     * 「够不够成熟、是不是用户真的承诺了」是模型按 prompt 软约束该做的事，
     * 客户端不再用一个数字替用户决定关系走向。
     *
     * 保留这个函数是为了让 [apply] 的判定集中在一处，方便以后加别的硬约束（例如用户黑名单）。
     */
    fun canJumpTo(from: RelationKind, to: RelationKind, affinity: Int): String? {
        if (from == to) return "关系没变"
        return null
    }

    /**
     * 应用一次 AI 表态，返回新的档案 + 说明（说明用于调试日志）。
     *
     * `locked` 时**整个指令都不生效**，包括数值——用户说「不能修改」就是连数值也别动。
     */
    fun apply(
        current: RelationProfile,
        directive: RelationDirective?,
        policy: RelationPolicy,
        /**
         * 本轮及近期用户消息，用于判断升格是否有用户明确表态、降格是否用户主动。
         * **空列表 = 不启用这两道门槛**（老调用点/无上下文场景保持原行为）；
         * 聊天主链路传真实消息，门槛才生效。
         */
        recentUserTexts: List<String> = emptyList(),
    ): Pair<RelationProfile, String> {
        if (directive == null) return current to "无指令"
        if (policy.locked) return current to "用户锁定了关系，AI 无权修改"

        var profile = current
        val notes = mutableListOf<String>()
        val hasContext = recentUserTexts.isNotEmpty()
        val breakup = hasContext && RelationEscalation.recentWantsBreakup(recentUserTexts)

        if (directive.kind != null && directive.kind != current.kind) {
            when {
                // 自定义关系是用户亲手写下的称谓：AI 不许把它改成别的，也不许把别的改成它
                // （模型给的 CUSTOM 没有文字，落库就是个空壳）。但好感度仍照常浮动——
                // 这区别于 policy.locked，后者连数值都冻结。
                current.kind == RelationKind.CUSTOM || directive.kind == RelationKind.CUSTOM ->
                    notes += "自定义关系只能由用户设定，AI 无权改类型"
                !policy.allowKindChange ->
                    notes += "已关闭 AI 改关系类型"
                directive.reason.isBlank() ->
                    notes += "改关系类型没给理由，忽略"
                else -> {
                    val reject = canJumpTo(current.kind, directive.kind, current.affinity)
                    if (reject != null) {
                        notes += reject
                    } else if (RelationEscalation.isCloseGroupConversion(current.kind, directive.kind)) {
                        // 情侣/闺蜜/死党/基友是同一种亲近关系的不同形态：稳定度够就能互转，
                        // 不按升格要求表态、也不按降格走隐藏冷静期。
                        if (RelationEscalation.hasEnoughStability(current.stability)) {
                            profile = profile.copy(kind = directive.kind, cooldown = CooldownState())
                            notes += "关系够稳，转为「${directive.kind.label}」（${directive.reason}）"
                        } else {
                            notes += "关系还不够稳，暂不转换称谓"
                        }
                    } else if (RelationEscalation.isEscalation(current.kind, directive.kind) &&
                        hasContext && !RelationEscalation.recentHasCommitment(recentUserTexts)
                    ) {
                        // P1：升格要有用户近期明确表态，AI 不能自己一句话就升到情侣
                        notes += "升格需要用户明确表态，暂不改类型"
                    } else if (RelationEscalation.isDowngrade(current.kind, directive.kind) &&
                        hasContext && !breakup
                    ) {
                        // P1：情绪上头降格 → 隐藏冷静期，连续两轮仍负向才真降
                        val pending = current.cooldown
                        val sameTarget = pending.target == directive.kind
                        val turns = if (sameTarget) pending.turns + 1 else 1
                        if (turns >= COOLDOWN_TURNS) {
                            profile = profile.copy(kind = directive.kind, cooldown = CooldownState())
                            notes += "连续负向，关系降为「${directive.kind.label}」（${directive.reason}）"
                        } else {
                            profile = profile.copy(
                                cooldown = CooldownState(target = directive.kind, turns = turns),
                            )
                            notes += "先冷一冷，暂不降格（第 $turns 轮）"
                        }
                    } else {
                        // 用户明确分手/绝交，或非升降的水平切换：立即照办
                        profile = profile.copy(kind = directive.kind, cooldown = CooldownState())
                        notes += "关系改为「${directive.kind.label}」（${directive.reason}）"
                    }
                }
            }
        } else if (current.cooldown.active && (directive.delta >= 0 || breakup)) {
            // 缓和轮次或用户主动了结：冷静期自然解除
            profile = profile.copy(cooldown = CooldownState())
            notes += "冷静期结束"
        }
        if (directive.delta != 0) {
            val before = profile.affinity
            profile = profile.withGrowth(directive.delta)
            notes += if (profile.stability > 0 && (before >= Affinity.MAX || directive.delta < 0)) {
                "稳定度 ${directive.delta} → ${profile.stability}（好感 ${profile.affinity}）"
            } else {
                "好感度 ${if (directive.delta > 0) "+" else ""}${directive.delta} → ${profile.affinity}"
            }
        }
        return profile to notes.joinToString("；").ifBlank { "无变化" }
    }
}
