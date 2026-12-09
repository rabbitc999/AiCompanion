package com.rabbitc.aicompanion.core.summary

import kotlin.math.ceil

/**
 * 摘要用的轻量 Token 估算器。
 *
 * DeepSeek 官方口径（api-docs.deepseek.com/quick_start/token_usage）：
 * - 1 个中文字符 ≈ 0.6 token
 * - 1 个英文字符 ≈ 0.3 token
 * - 具体以接口返回的 usage 为准，这里只用于「摘要该不该压 / 截到哪里」的本地判断。
 *
 * 为什么不用真实 tokenizer：官方 tokenizer.json 有 6.3MB、12 万条合并规则，
 * 塞进 APK 并在每轮对话里跑 BPE 不现实。摘要是纯文本且只需量级估算，字符加权足够。
 *
 * 权重按字符累加后向上取整；空串 0，非空至少 1。
 */
object TokenEstimator {

    private const val CJK_WEIGHT = 0.6
    private const val OTHER_WEIGHT = 0.3

    /**
     * 估算文本的 token 数。
     *
     * CJK 统一表意汉字（含扩展 A）和全角假名按中文权重，其余（英文 / 数字 / 标点 / 空格）
     * 按英文权重。中文摘要场景下这个估算稳定在真实值的同一量级。
     */
    fun count(text: String): Int {
        if (text.isEmpty()) return 0
        var weight = 0.0
        for (c in text) {
            weight += if (isCjk(c)) CJK_WEIGHT else OTHER_WEIGHT
        }
        // 减一个极小量，避免 0.6*5=3.0000000000000004 被向上取整成 4
        return maxOf(1, ceil(weight - 1e-9).toInt())
    }

    /**
     * 按 token 预算截断文本，返回不超预算的最长前缀。
     *
     * 逐字符累加权重，超过预算就停在前一个字符。预算 <= 0 返回空串。
     */
    fun truncate(text: String, maxTokens: Int): String {
        if (maxTokens <= 0 || text.isEmpty()) return ""
        var weight = 0.0
        val sb = StringBuilder(text.length)
        for (c in text) {
            val w = if (isCjk(c)) CJK_WEIGHT else OTHER_WEIGHT
            if (weight + w > maxTokens + 1e-9) break
            weight += w
            sb.append(c)
        }
        return sb.toString()
    }

    /** 汉字：基本区 + 扩展 A + 兼容表意文字 + 全角假名，按中文权重。 */
    private fun isCjk(c: Char): Boolean {
        val cp = c.code
        return cp in 0x4E00..0x9FFF ||       // CJK 统一表意文字
            cp in 0x3400..0x4DBF ||          // 扩展 A
            cp in 0xF900..0xFAFF ||          // 兼容表意文字
            cp in 0x3040..0x30FF ||          // 日文假名
            cp in 0xAC00..0xD7AF             // 韩文音节
    }
}
