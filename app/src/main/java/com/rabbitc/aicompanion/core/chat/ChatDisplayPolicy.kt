package com.rabbitc.aicompanion.core.chat

/**
 * 聊天「显示层」偏好：只改变气泡看到的样子，不碰消息原文、上下文与数据库。
 *
 * 好感度增减与心情变化照常计算、照常落库，关系页里的曲线和历史也照常更新；
 * 这里只决定要不要在气泡下面把那两行小字画出来。有人只想聊天、不想被数字
 * 打断沉浸感，就关掉对应的一项——关的是「显示」，不是「功能」。
 *
 * 句末标点同理：原文照常存、照常进 prompt，开关打开后只在渲染气泡时抹掉末尾标点。
 */
object ChatDisplayPolicy {
    /** 隐藏气泡下方的好感度 ± 提示。 */
    const val KEY_HIDE_AFFINITY_HINTS = "chat_hide_affinity_hints"
    /** 隐藏气泡下方的心情变化提示。 */
    const val KEY_HIDE_MOOD_HINTS = "chat_hide_mood_hints"
    /** 单聊标题栏是否显示关系类型（称谓）。群聊的「N 人」副标题不受此项影响。 */
    const val KEY_SHOW_RELATION_KIND = "chat_show_relation_kind"
    /** 显示气泡时抹掉正文末尾的句读标点；消息原文不变。 */
    const val KEY_STRIP_TRAILING_PUNCTUATION = "chat_strip_trailing_punctuation"

    /** 默认隐藏：不把数值面板摆在明面上，想「开挂」看反馈再自己关掉开关。 */
    const val DEFAULT_HIDE_AFFINITY_HINTS = true
    const val DEFAULT_HIDE_MOOD_HINTS = true
    /** 关系类型默认照旧显示在标题栏。 */
    const val DEFAULT_SHOW_RELATION_KIND = true
    /** 默认打开：气泡里不显示句末标点；想看原文标点的人去设置里关掉。 */
    const val DEFAULT_STRIP_TRAILING_PUNCTUATION = true

    /** 会抹掉的句末标点：中英文句号 / 感叹号 / 问号 / 省略号 / 逗号 / 顿号 / 分号 / 冒号。 */
    private val TRAILING_MARKS = charArrayOf(
        '。', '．', '.', '！', '!', '？', '?', '…', '～', '~',
        '，', ',', '、', '；', ';', '：', ':',
    )

    /**
     * 只处理气泡正文的尾巴，不改数据库里的消息内容。
     *
     * 末尾空白和连续标点一起去掉：「好的。！ 」会变成「好的」，但正文中间的标点、
     * 代码块里的标点都不碰。流式消息每帧都会走这里，所以最后那个句号也不会突然冒出来。
     */
    fun stripTrailingPunctuation(text: String): String {
        var end = text.length
        while (end > 0) {
            val c = text[end - 1]
            if (c.isWhitespace() || c in TRAILING_MARKS) end-- else break
        }
        return text.substring(0, end)
    }
}
