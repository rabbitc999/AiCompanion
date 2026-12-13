package com.rabbitc.aicompanion.core.summary

/**
 * 单聊记忆的三段视图：当前仍成立 / 过往 / 核心信息点。
 *
 * 落库格式不变——[SingleChatSummarizer.sanitize] 仍把摘要收成一行，模型 prompt 也按一行读；
 * 拆段只发生在「聊天记忆」页展示和用户手动改写时。[compose] 拼回时同样保持一行，
 * 免得手动改写把动态区的注入格式改掉、或让下一次自动滚动压不回来。
 *
 * 旧摘要（没有结构标签）走 [legacy]：页面按整段显示 / 单框编辑，不硬给它套标签——
 * 尤其不能把来历不明的内容塞进「当前仍成立」，那段在 prompt 里被当作现在的状态。
 */
data class SummarySections(
    val current: String = "",
    val past: String = "",
    val core: String = "",
    /** 没有结构标签的旧摘要原文；非空时界面按整段处理。 */
    val legacy: String = "",
) {

    /** 是否按三段处理：至少有一个已知标签，且不是整段旧格式。 */
    val isSegmented: Boolean
        get() = legacy.isBlank() && (current.isNotBlank() || past.isNotBlank() || core.isNotBlank())

    companion object {
        const val CURRENT_LABEL = "当前仍成立："
        const val PAST_LABEL = "过往："
        const val CORE_LABEL = SingleChatSummarizer.CORE_LABEL

        /** 三个结构标签，切片时按它们在文本里的实际位置排序，容忍乱序与缺段。 */
        private val LABELS = listOf(CURRENT_LABEL, PAST_LABEL, CORE_LABEL)

        /** 把模型输出的一行摘要拆成三段；没有标签就整段放进 [legacy]。 */
        fun parse(raw: String): SummarySections {
            val text = raw.trim()
            if (text.isBlank()) return SummarySections()

            val positions = LABELS.associateWith { text.indexOf(it) }.filterValues { it >= 0 }
            if (positions.isEmpty()) return SummarySections(legacy = flatten(text))

            // 标签前若有「摘要：」之类的残留，并进第一段，别把内容弄丢
            val prefix = flatten(text.substring(0, positions.values.minOrNull() ?: 0))
            val bodies = LABELS.associate { label ->
                val start = positions[label] ?: return@associate label to ""
                val from = start + label.length
                val next = positions.values.filter { it >= from }.minOrNull() ?: text.length
                label to flatten(text.substring(from, next))
            }
            val current = listOf(prefix, bodies[CURRENT_LABEL].orEmpty())
                .filter { it.isNotBlank() }.joinToString(" ")
            return SummarySections(
                current = current,
                past = bodies[PAST_LABEL].orEmpty(),
                core = bodies[CORE_LABEL].orEmpty(),
            )
        }

        /**
         * 把三段拼回单行摘要：空段连标签一起省掉，段内换行收成空格。
         *
         * 顺序固定为「当前 → 过往 → 核心」——模型也是按这个顺序输出，
         * 用户分别改三段后不能把顺序改乱，否则「只有当前仍成立之后的才算现状」的口径会错位。
         */
        fun compose(current: String, past: String, core: String): String {
            val parts = mutableListOf<String>()
            if (current.isNotBlank()) parts += CURRENT_LABEL + flatten(current)
            if (past.isNotBlank()) parts += PAST_LABEL + flatten(past)
            if (core.isNotBlank()) parts += CORE_LABEL + flatten(core)
            return parts.joinToString(" ")
        }

        /** 段内换行 / 制表收成普通空格，保持落库是一行。 */
        private fun flatten(text: String): String = text
            .replace(Regex("[\\r\\n\\t]+"), " ")
            .replace(Regex("[ ]{2,}"), " ")
            .trim()
    }
}
