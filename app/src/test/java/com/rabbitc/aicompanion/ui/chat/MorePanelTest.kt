package com.rabbitc.aicompanion.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「更多」面板分页口径：每页固定 8 格、超出另起一页、空列表也留一页。
 * 纯函数测试，不构造 View / Activity。
 */
class MorePanelTest {
    @Test
    fun `每页最多八个且顺序不变`() {
        val items = (1..20).toList()
        val pages = MorePanelAdapter.paginate(items)
        assertEquals(3, pages.size)
        assertEquals((1..8).toList(), pages[0])
        assertEquals((9..16).toList(), pages[1])
        assertEquals((17..20).toList(), pages[2])
        assertTrue(pages.all { it.size <= MorePanelAdapter.PAGE_SIZE })
        assertEquals(items, pages.flatten())
    }

    @Test
    fun `空列表保留一页避免展开空白`() {
        val pages = MorePanelAdapter.paginate(emptyList<Int>())
        assertEquals(1, pages.size)
        assertTrue(pages[0].isEmpty())
    }

    @Test
    fun `刚好整页不产生多余空页`() {
        assertEquals(1, MorePanelAdapter.paginate((1..8).toList()).size)
        assertEquals(2, MorePanelAdapter.paginate((1..16).toList()).size)
    }
}
