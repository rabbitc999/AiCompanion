package com.rabbitc.aicompanion.ui.chat

import com.rabbitc.aicompanion.R
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 背景选项表的口径：预设档数、相册档的位置、越界值的兜底。
 *
 * 这几条一旦错位，用户存的 `2` 会被刷成别的图，或者点「从相册选」等于选了一个渐变，
 * 但界面不会报错——所以只能靠测试盯住。
 *
 * 背景全局共用一个键，读取不到或脏值一律回落默认。
 */
class ChatBackgroundsTest {

    @Test
    fun `选项名与预设一一对应，末位留给相册`() {
        assertEquals(ChatBackgrounds.presetCount() + 1, ChatBackgrounds.labels().size)
        assertEquals(ChatBackgrounds.presetCount(), ChatBackgrounds.CUSTOM_INDEX)
        assertEquals("从相册选一张…", ChatBackgrounds.labelOf(ChatBackgrounds.CUSTOM_INDEX))
    }

    @Test
    fun `越界下标回落默认而不是崩`() {
        assertEquals(ChatBackgrounds.resourceAt(0), ChatBackgrounds.resourceAt(99))
        assertEquals(ChatBackgrounds.labelOf(0), ChatBackgrounds.labelOf(-1))
    }

    @Test
    fun `启动页配色跟随聊天背景，浅灰和自定义回落蓝色渐变`() {
        val blue = R.style.ThemeOverlay_Companion_Sky
        // 浅灰(0) / 蓝色渐变(1) / 自定义(5) / 异常值都走蓝色渐变兜底。
        assertEquals(blue, ChatBackgrounds.splashOverlay(0))
        assertEquals(blue, ChatBackgrounds.splashOverlay(1))
        assertEquals(R.style.ThemeOverlay_Companion_Sakura, ChatBackgrounds.splashOverlay(2))
        assertEquals(R.style.ThemeOverlay_Companion_Mint, ChatBackgrounds.splashOverlay(3))
        assertEquals(R.style.ThemeOverlay_Companion_Taro, ChatBackgrounds.splashOverlay(4))
        assertEquals(blue, ChatBackgrounds.splashOverlay(ChatBackgrounds.CUSTOM_INDEX))
        assertEquals(blue, ChatBackgrounds.splashOverlay(-1))
        assertEquals(blue, ChatBackgrounds.splashOverlay(99))
    }

    @Test
    fun `读取背景键，缺失或脏值回落默认`() = runTest {
        assertEquals(3, ChatBackgrounds.readIndex { "3" })
        assertEquals(0, ChatBackgrounds.readIndex { null })
        // 脏值（非数字）→ 默认 0
        assertEquals(0, ChatBackgrounds.readIndex { "not-a-number" })
    }
}
