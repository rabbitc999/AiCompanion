package com.rabbitc.aicompanion.core.chat

/**
 * 聊天气泡下方「变化提示」的显示偏好。
 *
 * 好感度增减与心情变化照常计算、照常落库，关系页里的曲线和历史也照常更新；
 * 这里只决定要不要在气泡下面把那两行小字画出来。有人只想聊天、不想被数字
 * 打断沉浸感，就关掉对应的一项——关的是「显示」，不是「功能」。
 *
 * 两项分开：只想藏好感度数字、但保留情绪表情，或反过来，都能单独设置。
 */
object ChatDisplayPolicy {
    /** 隐藏气泡下方的好感度 ± 提示。 */
    const val KEY_HIDE_AFFINITY_HINTS = "chat_hide_affinity_hints"
    /** 隐藏气泡下方的心情变化提示。 */
    const val KEY_HIDE_MOOD_HINTS = "chat_hide_mood_hints"
    /** 单聊标题栏是否显示关系类型（称谓）。群聊的「N 人」副标题不受此项影响。 */
    const val KEY_SHOW_RELATION_KIND = "chat_show_relation_kind"

    /** 默认隐藏：不把数值面板摆在明面上，想「开挂」看反馈再自己关掉开关。 */
    const val DEFAULT_HIDE_AFFINITY_HINTS = true
    const val DEFAULT_HIDE_MOOD_HINTS = true
    /** 关系类型默认照旧显示在标题栏。 */
    const val DEFAULT_SHOW_RELATION_KIND = true
}
