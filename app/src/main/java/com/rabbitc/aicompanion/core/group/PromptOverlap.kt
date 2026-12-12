package com.rabbitc.aicompanion.core.group

/**
 * 相邻两条内容的重合检测（防互刷闸的一半，AGENTS.md §11.7）。
 *
 * - 字符二元组 Jaccard：整条几乎一样（换了标点、改了一两个字）；
 * - **最长公共片段**：复读机常见的不是整条一样，而是「大部分不同，但同一句长句子反复出现」，
 *   比如每次都以「说白了周末出门就是人挤人，图什么」开头 —— 只看 Jaccard 会漏掉。
 */
fun longestCommonFragment(a: String, b: String): Int {
    fun normalize(s: String): String = s.filterNot { it.isWhitespace() || it in PUNCTUATION }

    val ta = normalize(a)
    val tb = normalize(b)
    if (ta.isEmpty() || tb.isEmpty()) return 0

    // 动态规划求最长公共子串（群里一条回复至多一两百字，O(n*m) 足够）
    var best = 0
    var prev = IntArray(tb.length + 1)
    var cur = IntArray(tb.length + 1)
    for (i in 1..ta.length) {
        for (j in 1..tb.length) {
            cur[j] = if (ta[i - 1] == tb[j - 1]) prev[j - 1] + 1 else 0
            if (cur[j] > best) best = cur[j]
        }
        val tmp = prev
        prev = cur
        cur = tmp
        java.util.Arrays.fill(cur, 0)
    }
    return best
}

/**
 * 互相不重叠的公共片段长度（贪心：先找最长的一段，再从两条里把它挖掉继续找）。
 * 只返回长度 ≥ [minLength] 的片段。
 */
fun commonFragments(a: String, b: String, minLength: Int = 10): List<Int> {
    fun normalize(s: String): String = s.filterNot { it.isWhitespace() || it in PUNCTUATION }

    var ta = normalize(a)
    var tb = normalize(b)
    val found = mutableListOf<Int>()
    repeat(6) {
        if (ta.length < minLength || tb.length < minLength) return found
        // 动态规划求最长公共子串，同时记下它在 tb 里的结束位置
        var best = 0
        var bestJ = 0
        var prev = IntArray(tb.length + 1)
        var cur = IntArray(tb.length + 1)
        for (i in 1..ta.length) {
            for (j in 1..tb.length) {
                cur[j] = if (ta[i - 1] == tb[j - 1]) prev[j - 1] + 1 else 0
                if (cur[j] > best) {
                    best = cur[j]
                    bestJ = j
                }
            }
            val tmp = prev
            prev = cur
            cur = tmp
            java.util.Arrays.fill(cur, 0)
        }
        if (best < minLength) return found
        found += best
        val startB = bestJ - best
        // 公共子串必然整段出现在 ta 里；找不到时只是 slice 没对齐，删错也无害（只影响下一轮查找）
        val fragment = tb.substring(startB, bestJ)
        val startA = ta.indexOf(fragment).coerceAtLeast(0)
        ta = ta.removeRange(startA, startA + best)
        tb = tb.removeRange(startB, bestJ)
    }
    return found
}

/** 两条回复算不算「在复读」。 */
fun isRepeating(previous: String, next: String, jaccardLimit: Double = 0.9): Boolean {
    if (previous.isBlank() || next.isBlank()) return false
    if (jaccardSimilarity(previous, next) >= jaccardLimit) return true
    // 长句共现：两段公共长句都不少于 10 字，加起来覆盖了较短那条的六成以上
    // （「同一句话换个开头」和「一句话里两段都照抄」都会被抓到；只共用一个短句的不会误伤）
    val overlaps = commonFragments(previous, next, minLength = 10)
    if (overlaps.isEmpty()) return false
    val shorter = minOf(previous.length, next.length).coerceAtLeast(1)
    return overlaps.sum().toDouble() / shorter >= 0.6
}

/**
 * A、B 两人是否一直在打乒乓球：最近 [window] 条发言严格在两个 id 之间交替。
 *
 * 这是「一群机器人打架」最可靠的结构信号——内容层面模型会不停换词（账本 / 利息 / 奶茶），
 * 任何文本相似度阈值都抓不住，但「A→B→A→B→…」的交替模式是确定的。用它来强制换第三人，
 * 比语义判据稳得多，也不会误伤围绕一个主题深聊的正常群聊。
 *
 * 返回交替的两个 id（小 id 在前），不构成交替返回 null。
 */
fun alternatingPair(speakers: List<Long>, window: Int): Pair<Long, Long>? {
    if (speakers.size < window || window < 2) return null
    val tail = speakers.takeLast(window)
    val distinct = tail.toSet()
    if (distinct.size != 2) return null
    for (i in 1 until tail.size) {
        if (tail[i] == tail[i - 1]) return null
    }
    val sorted = distinct.sorted()
    return sorted[0] to sorted[1]
}
