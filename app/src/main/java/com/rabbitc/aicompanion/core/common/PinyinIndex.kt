package com.rabbitc.aicompanion.core.common

import java.nio.charset.Charset

/**
 * 通讯录字母索引：把角色名归到 A-Z / #，纯 JVM 实现，可单测。
 *
 * 不用 Android 的 `Collator`：JVM 单测里中文排序结果和真机不一致，而且它只能排序、拿不到首字母。
 * 这里用 GB2312 一级汉字的码位——它本身就是按拼音排的，每个字母段的起点是固定边界，
 * 用字符编码落点切段即可。GB2312 覆盖日常用字；生僻字 / 数字 / 符号 / emoji 统一进 `#`。
 *
 * 英文名直接取首字母；中文名里的第一个汉字决定分组（和微信通讯录一致）。
 */
object PinyinIndex {

    /** 非 A-Z 的都进这一组。 */
    const val OTHER = "#"

    /** A-Z 每段在 GB2312 里的起始码（高位 << 8 | 低位）。 */
    private val boundaries: List<Pair<Int, Char>> = listOf(
        0xB0A1 to 'A', // 啊
        0xB0CB to 'B', // 八
        0xB2C1 to 'C', // 擦
        0xB4EE to 'D', // 搭
        0xB6EA to 'E', // 蛾
        0xB7A2 to 'F', // 发
        0xB8C1 to 'G', // 噶
        0xB9FE to 'H', // 哈
        0xBBF7 to 'J', // 击
        0xBFA6 to 'K', // 喀
        0xC0AC to 'L', // 垃
        0xC2E8 to 'M', // 妈
        0xC4C3 to 'N', // 拿
        0xC5B6 to 'O', // 哦
        0xC5BE to 'P', // 啪
        0xC6DA to 'Q', // 期
        0xC8BB to 'R', // 然
        0xC8F6 to 'S', // 撒
        0xCBFA to 'T', // 塌
        0xCDDA to 'W', // 挖
        0xCEF4 to 'X', // 昔
        0xD1B9 to 'Y', // 压
        0xD4D1 to 'Z', // 匝
    )

    private val gb2312: Charset = Charset.forName("GB2312")

    /** 名字归到哪个字母段；返回值一定是 A-Z 单字母或 [OTHER]。 */
    fun section(name: String): String {
        val first = name.trim().firstOrNull() ?: return OTHER
        if (first in 'a'..'z') return first.uppercaseChar().toString()
        if (first in 'A'..'Z') return first.uppercaseChar().toString()
        val code = codeOf(first) ?: return OTHER
        // boundaries 按码位升序，落到哪一段就取那个字母
        var letter: Char? = null
        for ((start, candidate) in boundaries) {
            if (code < start) break
            letter = candidate
        }
        return letter?.toString() ?: OTHER
    }

    /** 字母序：A-Z 在前，# 在最后；同段内按名字的自然序。 */
    fun comparator(): Comparator<String> = compareBy<String> { rank(section(it)) }
        .thenBy { it.lowercase() }

    /** 通讯录右侧索引条：A-Z + #。 */
    val letters: List<String> = ('A'..'Z').map { it.toString() } + OTHER

    /**
     * 排序。
     * @param section 输入参数 section
     */
    private fun rank(section: String): Int =
        if (section == OTHER) 26 else section[0] - 'A'

    /** 汉字 -> GB2312 码位；非 GB2312 一级汉字返回 null。 */
    private fun codeOf(c: Char): Int? = try {
        val bytes = c.toString().toByteArray(gb2312)
        if (bytes.size == 2) {
            val b0 = bytes[0].toInt() and 0xFF
            val b1 = bytes[1].toInt() and 0xFF
            if (b0 in 0xB0..0xD7 && b1 in 0xA1..0xFE) (b0 shl 8) or b1 else null
        } else {
            null
        }
    } catch (t: Throwable) {
        null
    }
}
