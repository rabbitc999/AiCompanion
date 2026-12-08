package com.rabbitc.aicompanion.core.relation

import com.rabbitc.aicompanion.core.mood.MoodDirective

/**
 * AI 对自己关系的一次「表态」。
 *
 * 模型在回复末尾用哨兵行声明（见 [RelationDirective.SENTINEL]），客户端解析后决定要不要落库。
 * 这和群聊的 `next` 字段是同一套思路：**AI 不许在正文里写「我决定跟你做情侣」**，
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
         * 哨兵格式，和群聊 `<<NEXT:名字>>` 同一风格：
         * ```
         * <<REL:kind=BRO,delta=3,reason=你刚才那句话挺够意思>>
         * ```
         * 用哨兵而不是 `response_format`：中转站不一定支持 JSON 模式，
         * 而正文里的普通文本绝不能因为解析失败就丢掉。
         */
        const val SENTINEL = "<<REL:"
        private val PATTERN = Regex("""<<REL:\s*(.*?)\s*>>""")

        /**
         * 从模型回复里**剥离**哨兵，返回（正文, 指令）。
         *
         * 无论指令是否合法，哨兵都必须从正文里删掉——它会出现在气泡里，用户看到就是事故。
         */
        fun parseAndStrip(reply: String): Pair<String, RelationDirective?> {
            // 顺手剥掉情绪哨兵和连发分隔符：所有历史调用点都走这里，
            // 新协议才不会因为漏改某个页面而出现在气泡里。
            val cleaned = MoodDirective.stripAll(reply)
            val match = PATTERN.find(cleaned) ?: return cleaned to null
            val body = cleaned.replace(match.value, "").trimEnd()
            return body to parse(match.groupValues[1])
        }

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
    ): Pair<RelationProfile, String> {
        if (directive == null) return current to "无指令"
        if (policy.locked) return current to "用户锁定了关系，AI 无权修改"

        var profile = current
        val notes = mutableListOf<String>()

        if (directive.kind != null && directive.kind != current.kind) {
            when {
                !policy.allowKindChange ->
                    notes += "已关闭 AI 改关系类型"
                directive.reason.isBlank() ->
                    notes += "改关系类型没给理由，忽略"
                else -> {
                    val reject = canJumpTo(current.kind, directive.kind, current.affinity)
                    if (reject != null) {
                        notes += reject
                    } else {
                        profile = profile.copy(kind = directive.kind)
                        notes += "关系改为「${directive.kind.label}」（${directive.reason}）"
                    }
                }
            }
        }
        if (directive.delta != 0) {
            profile = profile.withAffinity(profile.affinity + directive.delta)
            notes += "好感度 ${if (directive.delta > 0) "+" else ""}${directive.delta} → ${profile.affinity}"
        }
        return profile to notes.joinToString("；").ifBlank { "无变化" }
    }
}
