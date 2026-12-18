package com.rabbitc.aicompanion.core.companion

/**
 * 角色的人格类型（MBTI）：16 型预置 +「自定义」+「无」（默认）。
 *
 * 为什么要「无」做默认：人格类型是可选设定，猜错一次，之后每句话都会被它带偏；
 * 默认落在「无」上，不注入 prompt，让模型按对话内容自然表现。
 *
 * 「自定义」存的是 `CUSTOM:文字` 而不是枚举名（和 [Gender] 同一套口径），
 * 这样档案 / 备份 / 分享包只是多带一个字符串，不必加字段或改表。
 * 它支持 `3w5`、`INTP 5w4` 这类进阶写法——九型带翼、混合标注都能填。
 *
 * 本类只负责**存储值与展示**的换算，不依赖 Android，纯 JVM 可单测。
 */
object Mbti {

    /** 「无」的存储值：空串。默认就是它，prompt 里整段跳过。 */
    const val NONE = ""

    /** 自定义值的前缀，用来和标准型区分。 */
    const val CUSTOM_PREFIX = "CUSTOM:"

    /**
     * 自定义最多几个字。
     *
     * 这句话会进稳定 system prompt，按 token 计费：「3w5」是设定，
     * 「我是INTJ所以我总是冷静理性从不激动」就变成让模型念句子了。
     */
    const val CUSTOM_MAX = 24

    /** 16 型，UI 铺芯片和输入校验共用同一份，避免两处列表对不上。 */
    val TYPES: List<String> = listOf(
        "INTJ", "INTP", "ENTJ", "ENTP",
        "INFJ", "INFP", "ENFJ", "ENFP",
        "ISTJ", "ISFJ", "ESTJ", "ESFJ",
        "ISTP", "ISFP", "ESTP", "ESFP",
    )

    /** 是不是「无」：空串、纯空白一律算没设。 */
    fun isNone(raw: String?): Boolean = raw.isNullOrBlank()

    /** 是不是自定义类型。 */
    fun isCustom(raw: String?): Boolean = customText(raw).isNotEmpty()

    /** 自定义类型的正文；不是自定义就是空串。 */
    fun customText(raw: String?): String =
        raw.orEmpty().trim()
            .takeIf { it.startsWith(CUSTOM_PREFIX) }
            ?.removePrefix(CUSTOM_PREFIX)
            ?.trim()
            .orEmpty()

    /** 芯片上显示的字：自定义显示用户填的内容，没填就退回「自定义」，标准型原样，没设显示「无」。 */
    fun labelOf(raw: String?): String = when {
        customText(raw).isNotEmpty() -> customText(raw)
        isNone(raw) -> "无"
        else -> raw!!.trim().uppercase()
    }

    /**
     * 「选项 + 自定义文本」→ 要落库的那串值。
     *
     * 填进来的自由文本先做归一：命中 16 型就存标准大写；写「无」直接清空；
     * 其余（含 3w5 / INTP 5w4）加前缀存自定义，超长按 [CUSTOM_MAX] 截断。
     */
    fun encode(input: String): String {
        val value = input.trim()
        if (value.isEmpty() || value == "无") return NONE
        if (TYPES.any { it.equals(value, true) }) return value.uppercase()
        return CUSTOM_PREFIX + value.take(CUSTOM_MAX)
    }

    /** 从档案里读出来时判断它落在哪一档。未知字符串当自定义处理，不吞掉用户数据。 */
    fun fromKey(raw: String?): Kind = when {
        isNone(raw) -> Kind.NONE
        isCustom(raw) -> Kind.CUSTOM
        else -> Kind.STANDARD
    }

    /** prompt 稳定区的值：无 → 空串（模板据此整行略过）；其余 → 可直接读的标签。 */
    fun promptValue(raw: String?): String = when {
        customText(raw).isNotEmpty() -> customText(raw)
        isNone(raw) -> ""
        else -> raw!!.trim().uppercase()
    }

    enum class Kind { NONE, STANDARD, CUSTOM }
}
