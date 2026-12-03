package com.rabbitc.aicompanion.ui.chat

import android.view.Gravity
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 消息行左右对齐的口径。
 *
 * 踩过的坑：直接 `Gravity.END`（0x800005）交给 `LinearLayout.setGravity`，按位与之后
 * 低位是 0x05（FILL_HORIZONTAL），既不是 LEFT 也不是 RIGHT，用户消息于是一直贴左边。
 * 所以统一用普通常量 LEFT / RIGHT。下面把这三条钉死，别再改回去。
 */
class MessageAlignmentTest {

    @Test
    fun `END alone never means RIGHT for a LinearLayout`() {
        val horizontal = Gravity.END and Gravity.HORIZONTAL_GRAVITY_MASK
        assertEquals(0x05, horizontal) // FILL_HORIZONTAL，不是 RIGHT(0x05 的高位由 0x8 标记 END)
        assertEquals(Gravity.RIGHT, MessageAlignment.GRAVITY_END)
        assertEquals(Gravity.LEFT, MessageAlignment.GRAVITY_START)
    }

    @Test
    fun `user rows align right and member rows align left`() {
        assertEquals(Gravity.TOP or Gravity.RIGHT, MessageAlignment.rowGravity(isUser = true, system = false))
        assertEquals(Gravity.TOP or Gravity.LEFT, MessageAlignment.rowGravity(isUser = false, system = false))
        assertEquals(Gravity.CENTER_HORIZONTAL, MessageAlignment.rowGravity(isUser = false, system = true))
    }
}
