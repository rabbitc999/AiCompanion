package com.rabbitc.aicompanion.ui.chat

import android.view.Gravity

/**
 * 消息左右对齐的唯一口径。
 *
 * **不要直接用 `Gravity.END` / `Gravity.START`**：`END` 是 `0x800005`，`LinearLayout` 取
 * `gravity and HORIZONTAL_GRAVITY_MASK` 得到 `0x05`（`FILL_HORIZONTAL`，不是 LEFT 也不是 RIGHT），
 * 行宽又是 `match_parent`，结果用户消息一直贴左边——群里「自己的消息总在左边」就是这么来的。
 *
 * 这里用的是普通布局常量 `LEFT` / `RIGHT`（`0x03` / `0x05`），`LinearLayout` 认这个；
 * 全应用是中文竖屏布局，不做镜像，所以 LEFT/RIGHT 就够了。
 */
object MessageAlignment {

    const val GRAVITY_START = Gravity.LEFT
    const val GRAVITY_END = Gravity.RIGHT

    /** 根布局（消息行）的 gravity。系统提示单独居中。 */
    fun rowGravity(isUser: Boolean, system: Boolean): Int = when {
        system -> Gravity.CENTER_HORIZONTAL
        isUser -> Gravity.TOP or GRAVITY_END
        else -> Gravity.TOP or GRAVITY_START
    }

    /** 「正在输入…」的 gravity：和消息行同侧。 */
    fun hintGravity(isUser: Boolean): Int = if (isUser) GRAVITY_END else GRAVITY_START
}
