package com.rabbitc.aicompanion.core.summary

import java.util.Locale
import kotlin.math.ln

/**
 * 摘要的字符级信息熵。
 *
 * 只看文字 / 数字，忽略空白和标点，避免句号逗号把熵算高。
 * 单位是 bit/字：越高说明用字越分散、信息密度越高；越低说明重复用词越多。
 */
object SummaryEntropy {

    data class Stats(
        val bitsPerChar: Double,
        val unique: Int,
        val total: Int,
    )

    /**
     * 构造实例。
     * @param text 文本
     */
    fun of(text: String): Stats {
        val chars = text.filter { it.isLetterOrDigit() }
        if (chars.isEmpty()) return Stats(0.0, 0, 0)

        val counts = HashMap<Char, Int>(chars.length)
        chars.forEach { counts[it] = (counts[it] ?: 0) + 1 }

        val total = chars.length.toDouble()
        val entropy = counts.values.sumOf { count ->
            val p = count / total
            -p * (ln(p) / ln(2.0))
        }
        return Stats(entropy.coerceAtLeast(0.0), counts.size, chars.length)
    }

    /**
     * 生成标签。
     * @param stats 输入参数 stats
     */
    fun label(stats: Stats): String = String.format(
        Locale.US,
        "信息熵 %.2f bit/字 · 不同字 %d / %d",
        stats.bitsPerChar,
        stats.unique,
        stats.total,
    )
}
