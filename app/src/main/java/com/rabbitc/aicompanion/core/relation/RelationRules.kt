package com.rabbitc.aicompanion.core.relation

import com.rabbitc.aicompanion.core.mood.MoodDirective
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * AI 对自己关系类型的一次「表态」。
 *
 * 模型在 JSON 的 `relation` 字段里声明（见 [RelationDirective.SENTINEL] 兼容旧哨兵），
 * 客户端解析后决定要不要落库。**只改称谓，不带任何数值**。
 */
data class RelationDirective(
    /** 目标关系类型；null 表示这次不改类型。 */
    val kind: RelationKind? = null,
    /** 改类型的理由（一句话）。留空说明模型只是想改称谓没说清楚，会被拒绝。 */
    val reason: String = "",
) {
    val isEmpty: Boolean get() = kind == null

    companion object {
        /**
         * 旧哨兵格式（仅用于剥离历史残留，不再作为输出协议）：
         * ```
         * <<REL:kind=BRO,reason=你刚才那句话挺够意思>>
         * ```
         */
        const val SENTINEL = "<<REL:"
        private val PATTERN = Regex("""<<REL:\s*(.*?)\s*>>""")

        /**
         * 模型手滑写进正文的 JSON 形态：`relation:` 或 `relation：` 后跟（可跨行的）JSON 对象，
         * 可能被 ``` 围栏包住，也可能没有。正常协议里 relation 是 JSON 对象的字段、不会出现在
         * 正文，但中转站不支持 JSON Output / 模型没看懂 rules_json 时，会把它塞进 text：
         * ```
         * relation:
         * {"kind":"LOVER","reason":"..."}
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
            // 顺手剥掉情绪哨兵和连发分隔符：所有历史调用点都走这里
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
            val reason = obj["reason"]?.runCatching { jsonPrimitive.content }?.getOrNull().orEmpty().take(60)
            val d = RelationDirective(kind, reason)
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
            val reason = fields["reason"].orEmpty().take(60)
            val d = RelationDirective(kind, reason)
            return if (d.isEmpty) null else d
        }
    }
}

/**
 * 「AI 能不能改自己的关系」这一刀的落点。
 *
 * 用户给了两条互相拉扯的诉求：
 * - 「机器人可以修改自己的关系」——希望关系是活的；
 * - 「用户可以设置不能修改」——担心被 AI 单方面改成情侣。
 *
 * 所以做成一个**用户可控的开关**（[locked] = 用户锁住了关系），而不是一刀砍掉模型的能力：
 * 没锁时 AI 可以表态，锁上后 AI 的指令被直接丢弃，正文里的哨兵照样剥掉。
 *
 * 硬约束只有一条：**改类型必须给理由**。是否「关系成熟、用户真的做了承诺」交给模型按
 * prompt 的软约束判断（见 [RelationCodec.directiveInstruction]），代码只认「给了理由」。
 */
data class RelationPolicy(
    /** 用户锁住关系：AI 改不了类型。 */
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
     * 只拦「类型和当前完全一样」：只要给了理由，任何类型之间都可以直接改。
     * 保留这个函数是为了让 [apply] 的判定集中在一处，方便以后加别的硬约束。
     */
    fun canJumpTo(from: RelationKind, to: RelationKind): String? {
        if (from == to) return "关系没变"
        return null
    }

    /**
     * 应用一次 AI 表态，返回新的档案 + 说明（说明用于调试日志）。
     *
     * `locked` 时**整个指令都不生效**。
     *
     * @param recentUserTexts 本轮及近期用户消息，用于判断升格是否有用户明确表态、降格是否用户主动。
     * **空列表 = 不启用这两道门槛**（老调用点/无上下文场景保持原行为）；
     * 聊天主链路传真实消息，门槛才生效。
     */
    fun apply(
        current: RelationProfile,
        directive: RelationDirective?,
        policy: RelationPolicy,
        recentUserTexts: List<String> = emptyList(),
    ): Pair<RelationProfile, String> {
        if (directive == null) return current to "无指令"
        if (policy.locked) return current to "用户锁定了关系，AI 无权修改"
        val target = directive.kind ?: return current to "无改类型指令"
        if (target == current.kind) return current to "关系没变"

        // 自定义关系是用户亲手写下的称谓：AI 不许把它改成别的，也不许把别的改成它
        // （模型给的 CUSTOM 没有文字，落库就是个空壳）。
        if (current.kind == RelationKind.CUSTOM || target == RelationKind.CUSTOM) {
            return current to "自定义关系只能由用户设定，AI 无权改类型"
        }
        if (!policy.allowKindChange) return current to "已关闭 AI 改关系类型"
        if (directive.reason.isBlank()) return current to "改关系类型没给理由，忽略"

        val reject = canJumpTo(current.kind, target)
        if (reject != null) return current to reject

        val hasContext = recentUserTexts.isNotEmpty()
        val breakup = hasContext && RelationEscalation.recentWantsBreakup(recentUserTexts)
        val note = "关系改为「${target.label}」（${directive.reason}）"
        return when {
            RelationEscalation.isCloseGroupConversion(current.kind, target) ->
                // 情侣/闺蜜/死党/基友是同一种亲近关系的不同形态：有理由就能直接换称谓
                current.copy(kind = target) to note
            RelationEscalation.isEscalation(current.kind, target) &&
                hasContext && !RelationEscalation.recentHasCommitment(recentUserTexts) ->
                // 升格要有用户近期明确表态，AI 不能自己一句话就升到情侣
                current to "升格需要用户明确表态，暂不改类型"
            RelationEscalation.isDowngrade(current.kind, target) &&
                hasContext && !breakup ->
                // 情绪上头降格：用户没明确说分手 / 绝交就不真改
                current to "降格需要用户明确表态，暂不改类型"
            else -> current.copy(kind = target) to note
        }
    }
}
