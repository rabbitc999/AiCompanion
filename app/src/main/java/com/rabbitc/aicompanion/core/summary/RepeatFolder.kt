package com.rabbitc.aicompanion.core.summary

/**
 * 重复轮折叠。
 *
 * 背景：用户会把同一段聊天记录反复转发、同一件事反复提（「又发一遍」「看这个」「还是这个」），
 * 滚动摘要若原样把 transcript 喂给模型，模型会把每一轮都当成新事件写进摘要，于是摘要里
 * 「 Ta 想去光明区」出现四五次、同一句叮嘱重复堆叠。摘要一旦进了 prompt，角色下一轮又把
 * 这些旧桥段重演一遍——这就是「记忆只增不减、反复重演旧剧本」的直接来源。
 *
 * 这里做**纯本地、确定性**的折叠，不额外调用模型：
 * - [foldTranscript] 在摘要**输入**侧把相邻/近邻的重复轮压成一条，重复次数只作为元信息，
 *   不再逐条占据模型的输入窗口；
 * - [foldSentences] 在摘要**输出**侧把同一句事实的多次复述压成一条，防止模型没听劝、
 *   仍然把折叠前的重复写回摘要。
 *
 * 判定用「字符 bigram 的 Jaccard 相似度」而非全串相等：中文重复句往往有微小差异
 * （「Ta 想去光明区」/「Ta 又提想去光明区」/「还是想去光明区」），逐字比较漏判。
 * 但 bigram 会让**排比句**误判——「催她吃饭、带伞、吃热的」这类并列短句共享大量字，
 * 所以额外要求「短句/长句长度比 ≥ [MIN_LENGTH_RATIO]」且各自达到 [MIN_SENTENCE_CHARS]，
 * 避免把并列的不同事实或一句里的不同分句当成重复。
 */
object RepeatFolder {

    /** 参与折叠的最短句长：短于此不判重复，防止「好」「嗯」这类被并掉。 */
    const val MIN_SENTENCE_CHARS = 6

    /** 短句 / 长句的最小长度比：防止把排比句里的一小截当成整句的重复。 */
    const val MIN_LENGTH_RATIO = 0.60

    /** 默认相似度阈值：Jaccard ≥ 此值才算同一件事。 */
    const val SIMILARITY_THRESHOLD = 0.68

    /** 折叠结果：正文 + 被并掉的条数，便于 UI/日志展示。 */
    data class Result(val text: String, val merged: Int)

    /**
     * 折叠一段摘要文本里的重复句。
     *
     * 按句末标点切句（保留标点），相邻或近邻的相似句只留信息最全的一条（最长那条），
     * 其余并掉。切句保留原顺序；[merged] 为被并掉的句子数。
     */
    fun foldSentences(text: String, threshold: Double = SIMILARITY_THRESHOLD): Result {
        if (text.isBlank()) return Result(text, 0)
        val parts = splitSentences(text)
        if (parts.size < 2) return Result(text, 0)
        val kept = ArrayList<String>()
        var merged = 0
        for (part in parts) {
            val body = stripLabels(part)
            if (body.length < MIN_SENTENCE_CHARS) {
                kept += part
                continue
            }
            var mergedInto = -1
            for (i in kept.indices) {
                val prev = stripLabels(kept[i])
                if (prev.length < MIN_SENTENCE_CHARS) continue
                if (similar(body, prev, threshold)) {
                    mergedInto = i
                    break
                }
            }
            if (mergedInto < 0) {
                kept += part
            } else {
                merged++
                // 留信息更全的一条：新句明显更长时替换，否则保留原有那条
                if (body.length > stripLabels(kept[mergedInto]).length) kept[mergedInto] = part
            }
        }
        return Result(kept.joinToString(""), merged)
    }

    /**
     * 折叠 transcript（「Ta：… / 你：…」逐行文本）里的重复发言。
     *
     * 只折叠**角色相同**且内容相似的行：Ta 说的「想去光明区」不会和你说的「提醒带伞」并掉。
     * 被折叠的行不产出「又说一次」这类元信息——摘要只关心「发生过什么」，不关心次数。
     */
    fun foldTranscript(text: String, threshold: Double = SIMILARITY_THRESHOLD): Result {
        if (text.isBlank()) return Result(text, 0)
        val lines = text.lines().filter { it.isNotBlank() }
        if (lines.size < 2) return Result(text, 0)
        val kept = ArrayList<String>()
        var merged = 0
        for (line in lines) {
            val role = line.substringBefore("：")
            val body = line.substringAfter("：").trim()
            if (body.length < MIN_SENTENCE_CHARS) {
                kept += line
                continue
            }
            var mergedInto = -1
            for (i in kept.indices) {
                if (kept[i].substringBefore("：") != role) continue
                val prev = kept[i].substringAfter("：").trim()
                if (prev.length < MIN_SENTENCE_CHARS) continue
                if (similar(body, prev, threshold)) {
                    mergedInto = i
                    break
                }
            }
            if (mergedInto < 0) {
                kept += line
            } else {
                merged++
                if (body.length > kept[mergedInto].substringAfter("：").trim().length) {
                    kept[mergedInto] = line
                }
            }
        }
        return Result(kept.joinToString("\n"), merged)
    }

    /**
     * 两条文本是否「同一件事」。
     *
     * 用字符 bigram 集合的 Jaccard 交集 / 并集；先做长度比与最短长度保护，
     * 再算相似度，避免排比句和长句里的一小截被误并。
     */
    fun similar(a: String, b: String, threshold: Double = SIMILARITY_THRESHOLD): Boolean {
        val x = normalize(a)
        val y = normalize(b)
        if (x.length < MIN_SENTENCE_CHARS || y.length < MIN_SENTENCE_CHARS) return false
        val short = minOf(x.length, y.length)
        val long = maxOf(x.length, y.length)
        if (short.toDouble() / long < MIN_LENGTH_RATIO) return false
        val xs = bigrams(x)
        val ys = bigrams(y)
        if (xs.isEmpty() || ys.isEmpty()) return false
        val intersection = xs.count { it in ys }
        val union = xs.size + ys.size - intersection
        if (union == 0) return false
        return intersection.toDouble() / union >= threshold
    }

    /** 切句：在句末标点后断开，标点留在前一句；引号内的顿号不切。 */
    private fun splitSentences(text: String): List<String> =
        text.split(Regex("(?<=[。！？；])")).filter { it.isNotBlank() }

    /**
     * 剥掉摘要结构标签再比较正文：「当前仍成立：」「过往：」「核心信息点：」。
     * 不剥的话，任何两句都以「当前仍成立：」开头，会被当成重复。
     */
    private fun stripLabels(text: String): String = text
        .removePrefix("当前仍成立：").removePrefix("过往：")
        .removePrefix(SingleChatSummarizer.CORE_LABEL)
        .trim()

    /** 归一化：去空白、去标点，只留字母数字与 CJK，大小写折叠。 */
    private fun normalize(text: String): String {
        val sb = StringBuilder(text.length)
        text.forEach { c ->
            if (c.isLetterOrDigit() && !c.isWhitespace()) sb.append(c.lowercaseChar())
        }
        return sb.toString()
    }

    /** 字符 bigram 集合；单字符文本退化成单元素集合。 */
    private fun bigrams(s: String): Set<String> {
        if (s.length < 2) return setOf(s)
        val set = HashSet<String>(s.length - 1)
        for (i in 0 until s.length - 1) set += s.substring(i, i + 2)
        return set
    }
}
