package com.rabbitc.aicompanion.core.common

/**
 * 轻量文本相似度：字符二元组 + Jaccard。
 *
 * 只用于本地筛选（记忆相关性、画像跨维度去重、改口主题匹配），不调用模型。
 * 中文没有天然分词，二元组足够区分「带伞」「吃饭」这类短事实；
 * 把常见虚词字符从二元组里剔掉，避免「她的/我的/了的」把无关内容凑到一起。
 */
object TextBigrams {

    private val FILLER_CHARS = setOf(
        '的', '了', '是', '在', '我', '你', '他', '她', '它',
        '这', '那', '有', '和', '就', '都', '而', '及', '与', '或', '把', '被',
        '从', '对', '吗', '啊', '吧', '呢', '很', '太', '更', '还', '又', '只',
        '不', '没', '要', '也', '会', '能', '说', '一', '个',
    )

    /** 取字符二元组；ASCII 连续段整体保留（如 13号线 / 6号线 都能抽出「号线」）。 */
    fun of(text: String): Set<String> {
        val out = mutableSetOf<String>()
        val ascii = StringBuilder()
        val cjk = mutableListOf<Char>()
        /** 刷新CJK片段。 */
        fun flushCjk() {
            val filtered = cjk.filterNot { it in FILLER_CHARS }
            for (i in 0 until filtered.size - 1) out += "${filtered[i]}${filtered[i + 1]}"
            if (filtered.size == 1) out += filtered[0].toString()
            cjk.clear()
        }
        for (c in text) {
            when {
                c.isLetterOrDigit() && c.code < 128 -> {
                    flushCjk()
                    ascii.append(c.lowercaseChar())
                }
                c.isLetterOrDigit() || c.code >= 0x4E00 -> {
                    if (ascii.isNotBlank()) {
                        out += ascii.toString()
                        ascii.setLength(0)
                    }
                    cjk += if (c.isLetter()) c.lowercaseChar() else c
                }
                else -> {
                    flushCjk()
                    if (ascii.isNotBlank()) {
                        out += ascii.toString()
                        ascii.setLength(0)
                    }
                }
            }
        }
        flushCjk()
        if (ascii.isNotBlank()) out += ascii.toString()
        return out
    }

    /**
     * 计算 Jaccard 相似度。
     * @param a 输入参数 a
     * @param b 输入参数 b
     */
    fun jaccard(a: String, b: String): Double {
        val sa = of(a)
        val sb = of(b)
        return jaccard(sa, sb)
    }

    /**
     * 计算 Jaccard 相似度。
     * @param a 输入参数 a
     * @param b 输入参数 b
     */
    fun jaccard(a: Set<String>, b: Set<String>): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        val intersection = a.count { it in b }
        val union = a.size + b.size - intersection
        return if (union == 0) 0.0 else intersection.toDouble() / union
    }

    /** 主题重合度：交集大小，用于「改口」时找被推翻的旧记忆（比 Jaccard 更能容忍新句补充细节）。 */
    fun overlap(a: String, b: String): Int = of(a).count { it in of(b) }
}
