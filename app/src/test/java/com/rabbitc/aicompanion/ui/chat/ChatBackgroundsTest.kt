package com.rabbitc.aicompanion.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * 背景选项表的口径：预设档数、相册档的位置、越界值的兜底。
 *
 * 这几条一旦错位，用户存的 `2` 会被刷成别的图，或者点「从相册选」等于选了一个渐变，
 * 但界面不会报错——所以只能靠测试盯住。
 */
class ChatBackgroundsTest {

    @Test
    fun `选项名与预设一一对应，末位留给相册`() {
        assertEquals(ChatBackgrounds.presetCount() + 1, ChatBackgrounds.labels().size)
        assertEquals(ChatBackgrounds.presetCount(), ChatBackgrounds.CUSTOM_INDEX)
        assertEquals("从相册选一张…", ChatBackgrounds.labelOf(ChatBackgrounds.CUSTOM_INDEX))
    }

    @Test
    fun `单聊与群聊各记一份背景`() {
        assertNotEquals(ChatBackgrounds.key(isGroup = false), ChatBackgrounds.key(isGroup = true))
    }

    @Test
    fun `越界下标回落默认而不是崩`() {
        assertEquals(ChatBackgrounds.resourceAt(0), ChatBackgrounds.resourceAt(99))
        assertEquals(ChatBackgrounds.labelOf(0), ChatBackgrounds.labelOf(-1))
    }
}
